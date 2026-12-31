# Patch 108 — জয়স্টিক সরানো + শহরের লোকেশন পিকার (2026-12-10)

**একটাই combined zip** — এই zip-এ Patch 108-এর সবকিছু আছে (৬ ফাইল: ৪টা কোড/রিসোর্স + ২টা ডক); আলাদা fix-only zip নয় (ইউজারের নিয়ম: একটার মধ্যে সব থাকবে)। Patch 107-এর ওপর cumulative — Patch 107 আগে install থাকতে হবে।

## ইউজারের কথা (2026-12-10 21:11)
- "শুধু জয়স্টিক রিমুভ করতে" — Mako-র Message ট্যাবের উপরে-ডানে ভাসা ধূসর গোল জয়স্টিকটা (CloneLab-এর ফেক-লোকেশন rocker) সরাতে হবে।
- "লোকেশন অনেক স্মুথ করতে — ধরো বাংলাদেশের বিভিন্ন জায়গায় ও জেনো লোকেশন দিতে পারি বা অন্য কোনো দেশের ক্ষেত্রে ও — এখন তো শুধু দেশ সিলেক্ট হয়" — এখন প্রোফাইলে দেশ সিলেক্ট করলে শুধু রাজধানীর লোকেশন বসে (BD → ঢাকা); শহরের নামে বেছে নেওয়ার উপায় নেই।

## Part 1 — জয়স্টিক সরানো (RockerManager.kt)
- `RockerManager.init()` এখন শুরুতেই `return` করে — float view তৈরি হয় না, activity callback রেজিস্টার হয় না। `BlackBoxLoader.kt:125`-এর কল এখন harmless no-op।
- **ফেক লোকেশন অপরিবর্তিত** — `BLocationManager` ছোঁয়া হয়নি; ফেক লোকেশন এখন প্রোফাইল স্ক্রিন থেকেই সেট হয়। `RockerView.java`, `EnFloatView.kt`, `view_float_rocker.xml` মোছা হয়নি (অব্যবহৃত পড়ে আছে — ফিচার ফেরাতে চাইলে আবার চালু করা যাবে)। `changeLocation()` ও `initFloatView()` ফাইলেই আছে (initFloatView এখন unused — শুধু warning)।
- `Activity` ও `Log` import সরানো হয়েছে (আর ব্যবহৃত হয় না)।

## Part 2 — শহরের লোকেশন পিকার (UserProfileActivity.kt + layout + strings)
- প্রোফাইল স্ক্রিনের Default location সেকশনে নতুন দুটো জিনিস:
  - **City স্পিনার** — "No city picked" (কিছু করে না) + বাংলাদেশের ৯ শহর (ঢাকা, চট্টগ্রাম, সিলেট, খুলনা, রাজশাহী, বরিশাল, রংপুর, ময়মনসিংহ, কক্সবাজার) + বিশ্বের ১২ শহর (নিউ ইয়র্ক, লস অ্যাঞ্জেলেস, লন্ডন, প্যারিস, দুবাই, সিঙ্গাপুর, টোকিও, সিডনি, টরন্টো, মুম্বাই, দিল্লি, করাচি)। শহর পিক করলে শুধু লোকেশন (lat/lng) বদলায় — দেশ বা টাইমজোন ছোঁয়া হয় না।
  - **Custom lat/lng ইনপুট** — দুটো নম্বর ফিল্ড + Apply বাটন। যেকোনো জায়গার coordinates টাইপ করে Apply করলেই লোকেশন বসে। ভুল ইনপুট (খালি, অ-সংখ্যা, NaN/Infinity, lat ±90-এর বাইরে, lng ±180-এর বাইরে) হলে toast দেখিয়ে কিছুই বদলায় না।
- **গার্ড:** স্পিনারের `citySpinnerReady` গার্ড (country স্পিনারের মতোই) — স্ক্রিন লোডের সময় stored location কখনো ওভাররাইট হয় না। stored location কোনো প্রিসেট শহরের সঙ্গে হুবহু মিললে সেই শহর সিলেক্ট দেখায়, নইলে "No city picked"।
- **সিঙ্ক:** শহর পিক / কাস্টম Apply / ম্যাপ পিকার / দেশ পিক / Clear — সব পথেই location text, city স্পিনার, custom ফিল্ড তিনটে সিঙ্ক থাকে। Clear করলে স্পিনার "No city picked"-এ ফেরে, ফিল্ড খালি হয়।
- **সেভ অপরিবর্তিত:** `pendingLatitude`/`pendingLongitude` আগের মতোই সেভ হয়, আর বিদ্যমান `applyDefaultLocationToUser` কল নতুন default সব অ্যাপে পৌঁছে দেয়। দেশ পিকের `if (pendingLatitude == null || pendingLongitude == null)` শর্ত অপরিবর্তিত — হাতে বাছা শহর/custom লোকেশন দেশ পিক দিয়ে ওভাররাইট হয় না।
- ৮টি নতুন ইংরেজি স্ট্রিং (`user_profile_city` ইত্যাদি) — অ্যাপের UI ইংরেজি বলেই ইংরেজি; কোনো পুরনো স্ট্রিং বদলানো হয়নি।

## এই zip-এ কী আছে (৬ ফাইল)
1. `app/src/main/java/com/clonelab/app/app/rocker/RockerManager.kt`
2. `app/src/main/java/com/clonelab/app/view/profile/UserProfileActivity.kt`
3. `app/src/main/res/layout/activity_user_profile.xml`
4. `app/src/main/res/values/strings.xml`
5. `CHANGES_BN.md` (এই ফাইল)
6. `NOT_DONE.md`

## যাচাই (স্ক্যান + স্বাধীন audit)
- স্বাধীন audit **PASS, ০ blocker** (৮টা nit — সবই warning/কসমেটিক স্তরের, NOT_DONE.md দেখুন)।
- `diff -rq` p107 বনাম p108: ঠিক ৪টা কোড/রিসোর্স ফাইলই আলাদা (ডক ২টা আলাদা)।
- Unescaped apostrophe: ৩টি strings.xml-এ ০টি। নতুন স্ট্রিংয়ে apostrophe নেই। ("Cox's Bazar" Kotlin সোর্সে — Kotlin স্ট্রিংয়ে apostrophe বৈধ।)
- Kotlin post-1.4 API: নতুন কোডে ০টি। Java 9+ API: `Process.pid()` ০টি।
- ২১টি শহরের coordinates brief-এর সঙ্গে প্রোগ্রাম দিয়ে মিলিয়ে যাচাই — ভুল/বাদ/বাড়তি নেই।
- লেআউটের ৭৮টি `@string/` রেফারেন্সের সবই strings.xml-এ আছে — ০ missing। ViewBinding id (citySpinner, latitudeEdit, longitudeEdit, applyLocationButton) লেআউটের id-র সঙ্গে মিলেছে।
- **কম্পাইল VM-এ হয়নি** (java/gradle/Android SDK নেই) — কম্পাইল পাস হয়েছে বলে দাবি করা হচ্ছে না। প্রমাণ একমাত্র GitHub Actions বিল্ড সবুজ হওয়া।

## ফোন-টেস্ট (যা করতে হবে)
1. zip আপলোড → GitHub Actions green হওয়া পর্যন্ত অপেক্ষা → install।
2. Mako খোলো — Message ট্যাবে উপরে-ডানের ধূসর গোল জয়স্টিক **আর দেখা যাবে না**।
3. CloneLab-এ প্রোফাইল স্ক্রিন খোলো → Default location সেকশনে City স্পিনার থেকে **Chittagong** বেছে → Save করো।
4. Mako খোলো — Mako-র লোকেশন এখন **চট্টগ্রাম** (22.3569, 91.7832) দেখাবে, Washington DC নয়।
5. আবার প্রোফাইল স্ক্রিনে গিয়ে custom lat/lng-এ **23.8103 / 90.4125** (ঢাকা) টাইপ করে Apply → Save → Mako-তে ঢাকা দেখাবে।
6. (ঐচ্ছিক) ভুল মান টাইপ করে Apply (যেমন lat 100) — invalid toast আসবে, লোকেশন বদলাবে না।

# Patch 107-fix1 — GitHub Actions build failure: `process.pid()` Unresolved reference (2026-12-10)

**একটাই combined zip** — এই zip-এ পুরো Patch 107 (১৬ ফাইল) + এই ফিক্স আছে; আলাদা fix-only zip নয় (ইউজারের নিয়ম: একটার মধ্যে সব থাকবে)।

## বিল্ড ব্যর্থতা (প্রমাণিত, ইউজারের আপলোড করা লগ)

- ইউজারের বিল্ড লগ `logs_131241047503.zip` (`build/7_Build 64-bit debug APK.txt` লাইন 19513): `BUILD FAILED in 3m 25s`, exit 1, task `:app:compileCloneLab64DebugKotlin FAILED`।
- **ঠিক একটাই error:** `e: .../app/src/main/java/com/clonelab/app/util/LogcatTee.kt: (842, 31): Unresolved reference: pid` — `logcatChildPid()`-এর `val pid = process.pid()` কল। লগে আর কোনো compile error নেই (দ্বিতীয় `##[error]` শুধু "Process completed with exit code 1" — ফেলের সারাংশ)।
- **Root cause:** `java.lang.Process.pid()` Java 9+ API — Android compile stubs-এর বিরুদ্ধে resolve হয় না (compileSdk 29, AGP 4.0.1, Kotlin 1.4.31; `app/build.gradle:14`-এ `compileSdkVersion 29`)। কোডের কমেন্টের "compileSdk 29, so it compiles" দাবিটা **ভুল** ছিল — Patch 106-এর বিল্ডও একই boundary overreach-এ ভেঙেছিল। p106 tree-তেও একই কল ছিল (LogcatTee.kt:527) — কখনো ঠিক করে tree-তে ফেরানো হয়নি (p106 fix1/fix2 zip-এ merge হয়নি)।
- **৪টা Patch 107 audit-ই PASS দিয়েছিল, তবুও এটা ধরতে পারেনি** — Kotlin ≤1.4 / apostrophe / balance স্ক্যান unresolved reference ধরতে পারে না; শুধু compilation ধরে। এই ফাঁকটা আর চুপচাপ রাখা হবে না (NOT_DONE.md দেখুন)।

## ফিক্স (LogcatTee.kt, `logcatChildPid()`)

- **Direct `process.pid()` try-block পুরো মুছে দেওয়া হয়েছে।** এখন শুধু reflection fallback আছে (`process.javaClass.getDeclaredField("pid")`, `field.isAccessible = true`, `Number` হলে `toInt()`, না হলে -1)। Reflection String-based lookup ব্যবহার করে — compile-time-এ resolve করার কোনো symbol-ই নেই — তাই **compile-safe by construction**। Function-টা কখনো throw করে না (`catch (ignored: Throwable)` + `return -1`)।
- ভুল কমেন্ট ঠিক করা হয়েছে — এখন লেখা আছে direct `pid()` Android stubs-এর বিরুদ্ধে compile হয় না, reflection-ই একমাত্র পথ।
- Call site-দুটো (line 866, 890) `logcatChildPid(process)` ডাকে — ওগুলো ছোঁয়া হয়নি, signature একই, তাই `lowerLogcatChildOomScore` আর state লাইনের আচরণ বদলায়নি।

## অন্য Java-9+ / API-26+ কল খোঁজা হয়েছে — আর কিছু নেই

- p107-র **৭টা changed code ফাইল** (LogcatTee, MemorySampler, BlackWatchdog, CloneSessionWatchdog, App, SettingFragment, MainKeepAliveService) + পুরো tree-তে খোঁজা হয়েছে: `ProcessHandle` ০, `List.of`/`Map.of`/`Set.of` ০, `String.strip`/`repeat`/`lines`/`formatted` ০, `readNBytes`/`transferTo` ০, `orElseThrow`/`toUnmodifiable`/`copyOf` ০, `Process.info`/`onExit`/`children`/`descendants` ০, `java.time` ০। `.isBlank()` আছে (MemorySampler.kt:255, UserProfileActivity.kt) — কিন্তু ওটা Kotlin stdlib (`kotlin.text.isBlank`, Kotlin 1.0), Java 11 API নয় — compile হয়। **একমাত্র unresolvable কল ছিল `process.pid()` — এটাই ঠিক করা হয়েছে।**

## p106 tree-তেও একই ফিক্স করা হয়েছে (rebuild নয়)

- p106 tree-র LogcatTee.kt:527-এ একই `process.pid()` কল ছিল — একই reflection-only ফিক্স p106 tree-র ফাইলেও করা হয়েছে (source-only, p106 zip rebuild করা হয়নি)। পরের প্যাচ p106 tree থেকে শুরু করলেও bug-টা আর ফিরবে না (ইউজারের নিয়ম: "তোমার এখানে আপডেট করে রেখো কারন তা না হলে পরের প্যাঁচে ভূল রয়ে যাবে")।

## এই zip-এ কী বদলেছে (failed zip-এর তুলনায়)

- **শুধু `LogcatTee.kt` + ৩টা ডক** (CHANGES_BN.md, NOT_DONE.md, REGRESSION.md)। বাকি ১২টা ফাইল failed zip-এর (SHA 73b92d72...) সঙ্গে byte-identical — স্বাধীন audit-এ যাচাই করা হয়েছে।

# Patch 107 — vivo PEM ১৫০-সেকেন্ড force-stop-এর বিরুদ্ধে Quiet Host + mediaPlayback + সেকেন্ডারি watchdog (2026-12-10)

গবেষণা রিপোর্ট `research-vivo-pem-crash-2026-12-10.md`-এর Fix 16 প্রস্তাব — Rank 1 + Rank 2 + Rank 3, একটাই combined zip, Patch 106-combined-এর ওপর cumulative।

## সমস্যা (প্রমাণিত, mylog #27-র ৪-ফাইল audit)

vivo PEM (`com.vivo.pem`) CloneLab-কে **ঠিক ~১৫০ সেকেন্ড পরপর force-stop** করে — ৫টা কিল (17:23:15, 17:25:45, 17:28:15, 17:30:45, 17:33:15; ব্যবধান 149.8–150.2 s), ২৫টা প্রসেস, `am_kill ... stop com.clonelab.app due to stop by com.vivo.pem`। ফোরগ্রাউন্ড `:p0`-ও মরেছে (oom_adj 0) — এটা package-level force-stop, LMK/pruner নয়। Patch 106-এর foreground keep-alive চলছিল, তবুও মেরেছে। ইউজার **সব vivo সেটিংস করে ফেলেছেন** (battery optimization allowed, Background power consumption management, Autostart, Recents lock) — তবু একই ক্রাশ। আর একই ফোনে **MochiCloner কখনো ক্রাশ করেনি — কোনো সেটিংস ছাড়াই**।

PEM-এর trigger (vivo-র নিজের ডক): অ্যাপ **ব্যাকগ্রাউন্ডে ঘন ঘন সক্রিয় + নির্দিষ্ট সীমার বেশি পাওয়ার খরচ** করলে restricted হয়। CloneLab-এর host ঠিক সেই প্রোফাইল: LogcatTee continuous stream + প্রতি লাইনে disk flush, MemorySampler ৫ সেকেন্ডে, BlackWatchdog ৩০ সেকেন্ডে, ২টা persistent foreground service — সবই ব্যাকগ্রাউন্ডে, Mako ফোরগ্রাউন্ডে থাকলেও। MochiCloner বাঁচে কারণ তার host চুপচাপ (FlyTrap v1.0.4-এ তার কোনো FOREGROUND_SERVICE-ই নেই)। **তাই এই প্যাচের কৌশল: host-কে চুপ করানো + mediaPlayback শ্রেণিতে ফেলা + LMK/pruner-এর জন্য সেকেন্ডারি watchdog। কোনো কোড-কৌশলই PEM force-stop থামাবে — এমন গ্যারান্টি নেই (force-stop ডিজাইন অনুযায়ীই app-code দিয়ে ঠেকানো যায় না); এটা mechanism-ভিত্তিক সেরা বাজি, ফোন-পরীক্ষাই প্রমাণ দেবে।**

## mylog বনাম Diagnostics — tee বন্ধ করার সিদ্ধান্ত (ইউজারের প্রশ্ন, 2026-12-10 18:05)

ইউজার জিজ্ঞেস করেছেন: mylog-এ কি Diagnostics-এর সবকিছু আছে, diagnostics বন্ধ করে কি mylog-এর ওপর ভরসা করা যায়? উত্তর: **লগ লাইনের জন্য — হ্যাঁ।** mylog (full system logcat) diary-র সব লাইন ধারণ করে, **আরো বেশি** — system লাইন (am_kill/PEM, am_proc_start, F/libc SIGSEGV) যা diary দেখতেই পারে না (diary শুধু CloneLab-এর নিজের UID, READ_LOGS system-only)। তাই clone চলাকালে LogcatTee বন্ধ করলে কোনো লগ লাইন হারায় না — **শর্ত: mylog CloneLab খোলার আগে চালু করে চালু রাখতে হবে।** কিন্তু Diagnostics-এর **internal-state সেকশন** (HOOK HEALTH, gate, NativeLib .so size, WebView resolver, MEMORY) mylog-এ নেই — ওগুলোর জন্য Diagnostics export এখনো লাগবে (ওগুলো export-এর সময় live হিসাব হয়, tee-র ওপর নির্ভর করে না)। vcam লগ আলাদা (মডিউলের নিজের লগ), এতে কিছু বদলায়নি। **তাই Rank 1-এর tee toggle ডিফল্ট ON করা হয়েছে** — clone চলাকালে diary pause হবে, আর mylog-ই হবে লগের রেকর্ড।

## 107-1 — Rank 1: Quiet Host (host process চুপ করানো)

- **LogcatTee.kt (744 → 1137 লাইন):**
  - **Batched flush:** প্রতি লাইনে `flush()`-এর বদলে এখন **সর্বোচ্চ ১ সেকেন্ডে একবার** flush হয় (`FLUSH_INTERVAL_MS = 1000L`)। একগাদা kept লাইন এখন একটা write; hard kill-এ সর্বোচ্চ ~১ সেকেন্ডের kept লাইন হারাতে পারে (rotation আর attempt-শেষে writer close-এও flush হয়)। Tee **মোছা হয়নি** — diary-র ওপর ইউজারের পুরো diagnostic workflow নির্ভর করে।
  - **Settings toggle `tee_disable_during_clone` (ডিফল্ট ON):** ON থাকলে আর clone ফোরগ্রাউন্ডে গেলে watchdog tee-কে **pause** করে — logcat child destroy করে, attempt `"paused"` reason-এ শেষ হয় (MAX_TEE_RESTARTS বাজেট খরচ হয় না), আর clone ফোরগ্রাউন্ড ছাড়লে (বা toggle OFF করলে) tee নিজে আবার চালু হয়। Pause-এ watchdog heartbeat দেয় না, stuck-destroy করে না; pause/resume-এ AppLogger INFO লাইন আসে (FAILURE নয় — pause ব্যর্থতা নয়)। Export header-এ `(PAUSED by Settings: ...)` লেখা থাকে, যাতে "diary খালি" export-টা setting বলে বোঝা যায়, মৃত tee বলে নয়। Toggle বদলালে ১০ সেকেন্ডের মধ্যে কার্যকর হয়, restart লাগে না।
  - **নতুন সেটিংস UI:** `setting.xml`-এ "other" ক্যাটাগরিতে SwitchPreferenceCompat (`tee_disable_during_clone`, `app:defaultValue="true"`) + `strings.xml`-এ ২টা নতুন স্ট্রিং (title/summary — summary-তে mylog-শর্ত আর Diagnostics export-এর কথা লেখা)। Switch নিজে persist করে (default SharedPreferences); LogcatTee ১০ সেকেন্ডে একবার পড়ে — SettingFragment-এ কোনো bind কোড লাগেনি।
- **MemorySampler.kt (222 → 262 লাইন):** interval **৫ সেকেন্ড → ৬০ সেকেন্ড** (`SAMPLE_INTERVAL_MS = 60000L`); আর **clone ফোরগ্রাউন্ডে থাকলে sample বন্ধ** (`IMPORTANCE_FOREGROUND` চেক — `:pN` ফোরগ্রাউন্ডে থাকলে লাইন লেখে না)। Clone ব্যাকগ্রাউন্ডে চললে (ইউজার CloneLab-এর UI-তে) ৬০ সেকেন্ডে sample ফেরে। মানগুলো diagnostic-only, আর Patch 96 অনুযায়ী frozen/buggy — তাই এই ক্ষতি কম। Ring buffer এখন ~৬ ঘণ্টার sample ধরে।
- **BlackWatchdog.kt (308 → 323 লাইন):** interval **৩০ সেকেন্ড → ১২০ সেকেন্ড** (`WATCHDOG_INTERVAL_MS = 120000L`)। DeathRecipient fast path অপরিবর্তিত — `:black` মৃত্যু এখনো মিলিসেকেন্ডে ধরা পড়ে, শুধু failed restart-এর retry backstop ধীর হয়েছে। Tick-এ clone চললে `CloneSessionWatchdog.arm()` ডাকে (Rank 3 chain re-arm)।

## 107-2 — Rank 2: mediaPlayback-টাইপ FGS + নিঃশব্দ অডিও লুপ

- **MainKeepAliveService.java (102 → 216 লাইন):** `onStartCommand`-এ notification-এর পর **১-সেকেন্ডের নিঃশব্দ অডিও লুপ** চালু হয় (`res/raw/silence_loop.wav` — 8000 Hz, 16-bit mono, সব sample শূন্য, 16,044 বাইট; volume 0.1; `setLooping(true)`; AudioAttributes USAGE_MEDIA / CONTENT_TYPE_MUSIC)। **Audio focus চাওয়া হয় না** — focus নিলে clone-এর নিজের অডিও (Mako ভিডিও-কল অ্যাপ) duck/pause হতো। লুপ best-effort: player বানানো না গেলে শুধু লগ হয়, সার্ভিস mediaPlayback FGS হিসেবে চলতেই থাকে। `onDestroy`-এ player stop + release হয়। START_STICKY restart-এ দ্বিতীয় player বানানো হয় না (idempotent)।
- **Manifest — ২ জায়গায়, কারণসহ:** `Bcore/.../AndroidManifest.xml` (2207 → 2215 লাইন)-এ `FOREGROUND_SERVICE_MEDIA_PLAYBACK` permission যোগ হয়েছে। কিন্তু service-র `android:foregroundServiceType="mediaPlayback"` attribute Bcore manifest-এ দেওয়া **যায়নি** — Bcore compileSdk 28, attribute-টা API 29-এর; aapt ওই ফাইলে reject করত। তাই attribute-টা `app/.../AndroidManifest.xml` (52 → 75 লাইন)-এ দেওয়া হয়েছে — app মডিউল compileSdk 29, আর manifest merger ওটা Bcore-র declaration-এর ওপর merge করে। ২-arg `startForeground()` তখন manifest-এর type ব্যবহার করে। (MediaSession যোগ করা হয়নি — androidx.media dependency লাগত; classification-এর জন্য FGS type + আসল playback-ই যথেষ্ট, media-controls UI দরকার নেই।)

## 107-3 — Rank 3: সেকেন্ডারি watchdog — LMK/pruner-এর জন্য, PEM-এর জন্য নয়

- **নতুন `CloneSessionWatchdog.kt` (296 লাইন) + `app/build.gradle` (193 → 200 লাইন) + `App.kt` (92 → 101 লাইন):**
  - **AlarmManager chain:** `setExactAndAllowWhileIdle`, ১৫ মিনিট। Receiver (`CloneSessionCheckReceiver`, app manifest-এ `exported=false`) চেক করে আর **শুধু clone চললেই** আবার arm করে; clone না চললে chain নিজে শেষ হয় (App.onCreate বা BlackWatchdog tick-এ আবার arm হয়)।
  - **WorkManager periodic:** ১৫ মিনিট (minimum interval), `enqueueUniquePeriodicWork` + `KEEP` policy। Worker clone না চললে no-op করে।
  - **চেকটা কী:** clone চলাকালে `:black` binder মৃত হলে DaemonService restart (BlackWatchdog-এর একই চেক/restart)। **স্পষ্ট সীমা (কোডে, changelog-এ, NOT_DONE-তে): PEM force-stop থেকে ফেরায় না** — force-stop alarm + WorkManager job বাতিল করে, ইউজার আবার না খুললে কিছুই চলে না। এটা শুধু main frozen থাকা অবস্থায় একটা `:black` pruner/LMK কিল থেকে ফেরায়।
  - **নতুন dependency:** `androidx.work:work-runtime-ktx:2.4.0` — এই toolchain-এর সমসাময়িক ভার্সন (compileSdk 29, core-ktx 1.3.2, Kotlin 1.4.31); নতুন WorkManager-এ compileSdk 31+ লাগে। Default initializer (WorkManagerInitializer provider) — আলাদা কোড লাগে না।

## 107-4 — Diagnostics master toggle (ইউজারের সিদ্ধান্ত, 2026-12-10 18:13)

ইউজার: "clone lab diagnostic on off-এর ব্যবস্থা করো — যদি কখনো প্রয়োজন হয় তখন অন করবো।" তাই Diagnostics-এর **ON/OFF সুইচ** এখন Patch 107-রই অংশ:

- **Settings-এ নতুন "Diagnostics" ক্যাটাগরি + সুইচ** (`setting.xml`, `strings.xml`): লেবেল **"Diagnostics (logcat diary + memory sampler)"**, **ডিফল্ট OFF**। Summary-তে লেখা: সাধারণত বন্ধ রাখুন, ডিবাগিংয়ের সময়ই অন করুন; mylog-এ সব লগ লাইন আছে; OFF থাকলে diary + sampler চলে না, তবু Diagnostics export-এ hook health / gate / WebView state দেখা যায়; restart ছাড়াই কার্যকর হয়।
- **OFF থাকলে:** `LogcatTee.start()` আর `MemorySampler.start()` কিছুই শুরু করে না — continuous logcat stream নেই, per-line flush নেই, sampler tick নেই। Host-এর background diagnostic কাজ পুরোপুরি বন্ধ। (mylog লগ লাইনের রেকর্ড — ইউজারের আগের নিশ্চিতকরণ অনুযায়ী।)
- **ON থাকলে:** tee ১-সেকেন্ড batched flush-সহ চলে, sampler ৬০ সেকেন্ডে (Rank 1 interval)। Tee-pause সুইচ (`tee_disable_during_clone`, ডিফল্ট ON) তখনো প্রযোজ্য — clone ফোরগ্রাউন্ডে গেলে diary pause হয়; clone-session ডিবাগ করতে চাইলে ওই সুইচটাও OFF করতে হবে, বা mylog-এর ওপর ভরসা করতে হবে (mylog-ই প্রধান রেকর্ড)।
- **Restart লাগে না:** SettingFragment-এ সুইচ বদলালে `LogcatTee.start()/stop()` + `MemorySampler.start()/stop()` সরাসরি ডাকা হয়। নতুন `LogcatTee.stop()` — `started=false` + logcat child destroy; `runTee` `started` চেক করে ফেরে, watchdog loop (`while (started)`) পরের poll-এ শেষ হয়। `stop()`-এর পর আবার `start()` চলে (`started` আবার false)। একটাই key — `LogcatTee.DIAGNOSTICS_ENABLED_KEY = "diagnostics_enabled"` — MemorySampler একই key পড়ে (single source of truth, drift নেই)।
- **Export এখনো কাজ করে (OFF থাকলেও):** on-demand internal-state সেকশন (HOOK HEALTH, gate, NativeLib, WebView resolver) export-এর সময় live হিসাব হয় — tee-র ওপর নির্ভর করে না (LogsActivity.kt যাচাই করা হয়েছে)। শুধু diary আর MEMORY সেকশন খালি/stale থাকবে, আর সেগুলো **লেবেল করা থাকে**: diary-তে "Diagnostics OFF (Settings toggle) — the logcat diary is not running", MEMORY-তে "Diagnostics OFF ... samples below, if any, are stale"।
- **BlackWatchdog গেট করা হয়নি:** ওটা keep-alive, diagnostic নয় — ১২০ সেকেন্ডে চলতেই থাকে, toggle যাই হোক। (Rank 3 chain-ও গেট করা হয়নি — একই কারণে।)
- **দ্বিতীয় audit-এর blocker B1 ঠিক করা হয়েছে (tee generation/epoch):** `stop()`-এর পর ঘুমন্ত `runTee` thread (pause-wait ৫ সেকেন্ড বা restart backoff ৩০ সেকেন্ড পর্যন্ত) OFF→ON ফ্লিপে আবার `started=true` দেখে নতুন tee-র পাশে চলতে পারত — দুইটা concurrent logcat child একই diary লিখত, আর পুরনো thread পরে `started=false` করে নতুন tee-কে মারত। এখন প্রতিটা `start()`/`stop()` generation (`teeGeneration`) বাড়ায়; `runTee` নিজের generation ধরে রাখে আর stale হলে loop-top / pause-wait / attempt-শেষে ফিরে যায়; `runTeeAttempt`-এর finally শুধু current generation হলেই `running`/`currentLogcatProcess` ছোঁয় (stale attempt নতুন attempt-এর `running` মুছত না, নতুন child-ও unpublish করত না — `stop()` নিজেই ওই দুইটা clear করে); give-up আর sleep-interrupt পথে `started=false` শুধু current generation-ই করে।
- **তৃতীয় audit-এর residual blocker B1 + nit N1 ঠিক করা হয়েছে:** দ্বিতীয় audit-এর generation ফিক্সে একটা ফাঁক ছিল — attempt-entry window। `runTee` loop-top চেক পেরিয়ে যাওয়ার পর `stop()` চললে (generation বেড়ে গেছে) পুরনো thread তবু `runTeeAttempt`-এ ঢুকে নতুন logcat child exec করত — zombie tee (Diagnostics OFF-এর পরেও চিরকাল চলত, diary লিখত), আর পরের ON ফ্লিপে দ্বিতীয় tee জন্মাত। এখন `runTeeAttempt`-এ `running = true`-র পরেই staleness চেক: stale হলে এইমাত্র exec করা child destroy করে `"stopped"` ফেরে, `started` না ছুঁয়ে; shared state (`running`/`currentLogcatProcess`) শুধু তখনই clear করে যখন সেটা এখনো নিজের child (`=== process` — নতুন attempt-এর state কখনো ছোঁয় না)। Read loop-ও এখন `while (running && generation == teeGeneration)` — belt-and-braces। সঙ্গে `start()`-এ generation bump এখন `started = true`-র আগে (মাঝের microsecond window-ও বন্ধ)। Nit N1: surviving watchdog thread-এর stale heartbeat timestamp (`lastHeartbeatSeenMs`/`firstHeartbeatSentMs`/`lastStuckDestroyMs`) OFF→ON ফ্লিপের পর প্রথম poll-এ নতুন attempt-এর child-কে ভুল করে stuck-destroy করত — `start()`-এ এখন চারটা timestamp `now` দিয়ে stamp করা হয় (৩০ সেকেন্ড grace, fresh start-এর মতো; ০ দিয়ে নয় — ০ হলে stuck চেক সঙ্গে সঙ্গে fire করত)।

## যা বানানো হয়নি (গবেষণা §9.6)

AccessibilityService, DeviceAdmin, 1-pixel activity — PEM force-stop-এর বিরুদ্ধে কাজ করবে না (ফোরগ্রাউন্ড `:p0`-ও মরেছে, এটাই প্রমাণ)। প্যাকেজের নাম বদলে পরিচিত অ্যাপ সাজা — করা হয়নি (spoofing)। Shizuku দিয়ে PEM disable — কোড-ফিক্স নয়, ইউজার-পক্ষের পরের ধাপ (ফোন-টেস্ট ফেল করলে)।

## যাচাই (এই VM-এ যা করা হয়েছে — কম্পাইল নয়)

- Pristine P106 tree-র সঙ্গে `diff -rq`: **ঠিক ১৩টা কোড/রিসোর্স ফাইলই বদলেছে, আর কিছু নয়** — ২টা নতুন (CloneSessionWatchdog.kt, silence_loop.wav) + ১১টা edited (LogcatTee.kt, MemorySampler.kt, BlackWatchdog.kt, MainKeepAliveService.java, Bcore manifest, app manifest, App.kt, app/build.gradle, setting.xml, strings.xml, SettingFragment.kt) + ৩টা ডক (এই ফাইল, NOT_DONE.md, REGRESSION.md)।
- Brace/paren/bracket ব্যালান্স (string/comment বাদ দিয়ে গোনা) — ৭/৭ কোড ফাইল ঠিক। Manifest XML parse OK (Bcore + app), setting.xml parse OK, strings.xml parse OK।
- Kotlin ≤1.4 স্ক্যান: নতুন/বদলানো Kotlin কোডে post-1.4 API ০টা (`.lowercase()` ০টা)। সব strings.xml-এ apostrophe স্ক্যান (backslash গুনে) — নতুন ২টা স্ট্রিং-সহ unescaped ০টা।
- Import/call-site হাতে যাচাই: `PreferenceManager.getDefaultSharedPreferences` (androidx.preference, preference-ktx 1.1.1 আগেই আছে), `IMPORTANCE_FOREGROUND` (API 1), `setExactAndAllowWhileIdle` (API 23, SDK_INT গার্ড আছে), `PendingIntent.FLAG_IMMUTABLE` (API 23, compile-time constant — API 21 রানটাইমেও নিরাপদ), WorkManager 2.4.0 API (`enqueueUniquePeriodicWork`, `PeriodicWorkRequestBuilder<Worker>(15, MINUTES)` — 2.4.0-র top-level inline reified function form; explicit-Class form 2.4.0-এ নেই — স্বাধীন audit-এর B1 এটা ধরেছে, ঠিক করা হয়েছে, `ExistingPeriodicWorkPolicy.KEEP`, `Worker(Context, WorkerParameters)`), `MediaPlayer`/`AudioAttributes` (API 21, minSdk 21), `R.raw.silence_loop` (WAV ফাইল জিপে আছে, wave-parse যাচাই: 1 চ্যানেল, 8000 Hz, 8000 ফ্রেম, সব sample শূন্য), `SwitchPreferenceCompat` + `findPreference` (SettingFragment-এ আগেই ব্যবহৃত), `LogcatTee.stop()` / `isDiagnosticsEnabled()` (একই ফাইলের public member)।
- **তৃতীয় স্বাধীন audit-এ ১টা residual blocker ধরা পড়েছিল (B1: attempt-entry window — loop-top চেক আর `stop()`-এর মাঝে stale thread নতুন child exec করে zombie tee হতো)** — `runTeeAttempt`-এ pre-read-loop staleness চেক + loop-condition-এ generation চেক + `start()`-এ generation bump-এর reorder দিয়ে ঠিক করা হয়েছে (উপরে 107-4-এ); nit N1 (watchdog-এর stale heartbeat timestamp) `start()`-এ now-stamp দিয়ে ঠিক করা হয়েছে। চতুর্থ audit PASS (০ blocker, ২টা nit — NOT_DONE.md-র P107 সেকশনে)।
- **Parse/balance যাচাই compile যাচাই নয়** — এই VM-এ JDK/SDK/NDK নেই, তাই কম্পাইল করা হয়নি। আসল প্রমাণ GitHub Actions-এর সবুজ বিল্ড + ফোনের instrumented run।

## ফোন-টেস্ট (সবচেয়ে গুরুত্বপূর্ণ — এই প্যাচের সাফল্য এখানেই মাপা হবে)

mylog CloneLab খোলার **আগে** চালু করে, Mako clone খুলে **৫+ মিনিট** ব্যবহার করুন, মাঝে CloneLab আবার খুলবেন না। সফল হলে: (1) mylog-এ **`"stop by com.vivo.pem"` লাইন শূন্য**; (2) **একই main pid ৫ মিনিটের বেশি** বেঁচে থাকে; (3) AppLogger-এ `Patch107 mediaPlayback audio loop started` লাইন (main process-এ); (4) `Patch107 secondary watchdog: ... enqueued/armed` লাইন; (5) Diagnostics export-এ tee header-এ `(PAUSED by Settings: ...)` (clone চলাকালে) আর HOOK HEALTH / gate / WebView সেকশন আগের মতোই আছে। ব্যর্থ হলে (কিল আবার ~১৫০ সেকেন্ডে আসে) — Rank 1 + Rank 2 ব্যর্থ ধরা হবে, পরের ধাপ Shizuku দিয়ে PEM disable-এর পরীক্ষা (কোড নয়)।

## ফাইল তালিকা (Patch 107, cumulative — Patch 106-combined tree-র ওপর)

- `app/src/main/java/com/clonelab/app/util/LogcatTee.kt` (744 → 1137 লাইন, 107-1: batched flush + toggle default ON; 107-4: master toggle gate + stop() + দ্বিতীয় audit-এর B1 generation/epoch ফিক্স + তৃতীয় audit-এর residual B1 attempt-entry চেক ও N1 timestamp stamp)
- `app/src/main/java/com/clonelab/app/util/MemorySampler.kt` (222 → 262 লাইন, 107-1: 60 s + clone ফোরগ্রাউন্ডে বন্ধ; 107-4: master toggle gate + off label)
- `app/src/main/java/com/clonelab/app/util/BlackWatchdog.kt` (308 → 323 লাইন, 107-1: 120 s + Rank 3 arm)
- `Bcore/src/main/java/top/niunaijun/blackbox/core/system/MainKeepAliveService.java` (102 → 216 লাইন, 107-2: নিঃশব্দ অডিও লুপ)
- `Bcore/src/main/res/raw/silence_loop.wav` (নতুন, 16,044 বাইট, 1 s digital silence)
- `Bcore/src/main/AndroidManifest.xml` (2207 → 2215 লাইন, 107-2: mediaPlayback permission)
- `app/src/main/AndroidManifest.xml` (52 → 75 লাইন, 107-2: service foregroundServiceType + Rank 3 receiver)
- `app/src/main/java/com/clonelab/app/util/CloneSessionWatchdog.kt` (নতুন, 296 লাইন, 107-3)
- `app/src/main/java/com/clonelab/app/app/App.kt` (92 → 101 লাইন, 107-3: arm call)
- `app/build.gradle` (193 → 200 লাইন, 107-3: work-runtime-ktx 2.4.0)
- `app/src/main/res/xml/setting.xml` (50 → 81 লাইন, 107-1: tee toggle; 107-4: Diagnostics category + master switch)
- `app/src/main/res/values/strings.xml` (219 → 224 লাইন, 107-1: ২টা নতুন স্ট্রিং; 107-4: ৩টা নতুন স্ট্রিং + tee summary আপডেট)
- `app/src/main/java/com/clonelab/app/view/setting/SettingFragment.kt` (134 → 167 লাইন, 107-4: master switch binding — start/stop main looper-এ post করা হয়, কারণ listener persist-এর আগে fire করে)
- `CHANGES_BN.md`, `NOT_DONE.md`, `REGRESSION.md` (এই ডকগুলো)
- ০ .apk, ০ vcam ফাইল।

# Patch 106 — main process keep-alive + tee hardening (2026-12-10)

Diagnostics #31-তে main process ৩ বার মারা গেছে ("previous session ended WITHOUT clean shutdown", main 8369 → 12272 → 14621, ~২.৫ মিনিট পরপর) — কোনো Java crash ছাড়া (FATAL real = 0)। সিস্টেম kill, কোড crash নয়। কারণের শ্রেণি প্রমাণিত: ভয়াবহ memory pressure (CloneLab TOTAL 903.6 MB; ৭টার বেশি অন্য অ্যাপ LMK-kill; :black pruner-এ ৬ বার, oom_adj 200-তেও) + guest (Mako) foreground থাকলে main background/cached হয় (mylog L5100 `am_app_frozen [0,10843,com.clonelab.app,from fast_freezer]`) — freeze → kill → অ্যাপ উধাও → ইউজার আবার খোলে → নতুন session। খুনির নাম (pruner না LMK না PEM) এই লগে নেই — কিন্তু ফিক্সটা নামের ওপর নির্ভর করে না: তিনজনই cached/background process আগে মারে।

## Verify-first gate — build-এর আগে যাচাই (পাস করেছে)

কোড বানানোর আগে tree থেকে যাচাই করা হয়েছে — main-এর সত্যিই কোনো foreground সুরক্ষা ছিল না, তাই mechanism refuted হয়নি:
- **DaemonService চলে :black-এ:** `Bcore/src/main/AndroidManifest.xml:361-363` (`android:process="@string/black_box_service_name"`, strings.xml:3 `":black"`) — আর `BlackBoxCore.java:146-156`-এ শুধু `isServerProcess()` হলে start হয়। ওর foreground service শুধু :black-কে বাঁচায়।
- **Main process-এ কোনো foreground service চলে না:** সব `startForeground()` কল — DaemonService.java:72 (:black) আর ProxyService.java:96 (:pN stub); সব `startForegroundService()` কল — BlackBoxCore.java:151 (DaemonService) আর BlackWatchdog.kt:206 (DaemonService restart)। App manifest-এ service declaration ০টা। একমাত্র main-process service ProxyVpnService (কোনো android:process নেই) — কিন্তু ওটা শুধু per-clone proxy VPN চালু হলে চলে; #31-তে Proxy: (none), তাই চলছিল না।

## 106-1 — main-process keep-alive (core)

- **নতুন সার্ভিস `MainKeepAliveService.java`** (Bcore, DaemonService-এর আয়না): একই `.blackbox_core` চ্যানেল (BlackBoxCore.initNotificationManager আগেই বানায়), একই launcher icon, title + text, ongoing, START_STICKY। Notification id **0xDAE002** — DaemonService-র 0xDAE001 আর ProxyService-র host-pkg hashCode থেকে ইচ্ছাকৃতভাবে আলাদা, যাতে কেউ কারো notification cancel/replace করতে না পারে। Text-এ "(main process)" লেখা, যাতে ইউজার দুটো notification আলাদা করতে পারে।
- **Manifest-এ declare** (Bcore AndroidManifest.xml, DaemonService-র পাশে) — ইচ্ছাকৃতভাবে **কোনো `android:process` নেই**: default process-ই main process, সেটাই পুরো point।
- **Start `MainKeepAlive.start(this)`** — App.onCreate-এ, MemorySampler/LogcatTee/BlackWatchdog-র পাশে। Helper `MainKeepAlive.kt` (app util): main-process-only gate (প্রথমে `BlackBoxCore.get().isMainProcess()` — doAttachBaseContext-এ /proc দিয়ে হিসাব করা, ActivityManager race নেই; fallback LogcatTee-র ActivityManager চেক), idempotent, কখনো throw করে না। সফল start-এ একটা AppLogger INFO লাইন (`KEEP_ALIVE`, "Patch106 main-process keep-alive service started via ...")। ব্যর্থ start-এ (vivo Android 16-এ ForegroundServiceStartNotAllowedException আসতে পারে — নামটা এখানে লেখা যায় না, compileSdk 29, ক্লাসটা API 31) একটা জোরালো AppLogger FAILURE লাইন, startup ভাঙে না — অ্যাপ চলে, শুধু main আগের মতোই killable থাকে।
- **ফল:** main perceptible adj (~200)-এ থাকে, cached (~900)-এ নয় — pruner/LMK cached process আগে মারে। **সৎ সীমা:** foreground service গ্যারান্টি নয়, সম্ভাবনা বাড়ায় — :black-কে pruner adj 200-তেও #31-তে ৬ বার মেরেছে। PEM force-stop বা user swipe-away-এর বিরুদ্ধে কিছু করে না।
- **UX খরচ (জেনে রাখা):** এখন CloneLab-র দুটো persistent notification থাকবে (daemon + main keep-alive) — text আলাদা বলে চেনা যায়।

## 106-2 — tee hardening (LogcatTee.kt, একই root-cause family)

- **(a) logcat child-এর oom_score_adj "0" লেখা হয়** exec-এর পরপরই (best-effort, কখনো throw করে না): child component-less process, system ওকে cached adj-এ ঠেলে দেয়; #31-তে tee প্রতিটা start-এর কয়েক সেকেন্ডের মধ্যেই stall করেছে, অথচ main heartbeat লিখেই যাচ্ছিল। "0" হলো unprivileged process-এর লেখা সর্বনিম্ন (negative-এ CAP_SYS_RESOURCE লাগে)। প্রতি attempt-এ একটা Log.d লাইন (সফল/ব্যর্থ — mylog/system logcat-এ দেখা যাবে; diary-তে নয়, কারণ KEEP substring মেলে না — tee নিজের লাইন নিজে খেতে পারে না)।
- **(b) stuck threshold 120 s → 30 s** (heartbeat ১০ সেকেন্ডই আছে — ৩টা missed heartbeat): P105-3 watchdog এখন ৩০ সেকেন্ডে fire করবে। STUCK_DESTROY_QUIET_MS ৬০ সেকেন্ড অপরিবর্তিত (destroy spam ঠেকায়)। P105 NOT_DONE-র judgment-call আইটেম বদলে গেছে: ৩০ সেকেন্ডে buffer-dump backlog-এ spurious restart বেশি হতে পারে — harmless (নতুন attempt আবার buffer dump করে, কিছু হারায় না)।
- **(c) watchdog destroy-এর আগে child-এর /proc state লগ হয়:** `Patch106 logcat child state at destroy: pid=... state=T oom_score=...` (AppLogger WARNING, diary-তে) — state char `/proc/<pid>/stat` field 3 থেকে (শেষ `)`-এর পর — comm-এ space/paren থাকতে পারে), oom_score `/proc/<pid>/oom_score` থেকে। T = stopped/frozen (vivo fast_freezer SIGSTOP ব্যবহার করে), R/S = running/sleeping, Z = zombie। পরের audit-এ এই লাইন freeze hypothesis প্রমাণ বা refute করবে।

## যাচাই (এই VM-এ যা করা হয়েছে — কম্পাইল নয়)
- Pristine fix1 tree নতুন করে বানানো হয়েছে (base + patch 96–105-fix1) আর P106 tree-র সঙ্গে `diff -rq` করা হয়েছে: **ঠিক ৫টা ফাইলই বদলেছে, আর কিছু নয়** — ২টা নতুন (MainKeepAliveService.java, MainKeepAlive.kt) + ৩টা edited (AndroidManifest.xml, App.kt, LogcatTee.kt)। ০ .apk, ০ vcam ফাইল।
- Gate যাচাই: উপরে (manifest process + সব startForeground/startForegroundService call site)।
- Brace/paren/bracket ব্যালান্স (string/comment বাদ দিয়ে গোনা) — ৪/৪ কোড ফাইল ঠিক। Manifest XML parse OK।
- Kotlin ≤1.4 স্ক্যান: নতুন/বদলানো Kotlin কোডে post-1.4 API ০টা (`.lowercase()` ০টা)। কোনো strings.xml ছোঁয়া হয়নি (apostrophe স্ক্যান লাগেনি)।
- Import/call-site হাতে যাচাই: নতুন Java ফাইলের ৭টা import-ই ব্যবহৃত (DaemonService-র মতোই); Kotlin helper-এর ৭টা import-ই ব্যবহৃত; `startForegroundService`/`startService` (Context, 1-arg Intent), `AppLogger.info/failure`, `BlackBoxCore.get().isMainProcess()` (public, 0-arg), `java.lang.Process.pid()` (API 26+, compileSdk 29), `File.writeText/readText` (kotlin.io, default import) — সব signature মিলেছে। `R.drawable.ic_launcher` Bcore res-এ আছে (drawable/ic_launcher.png)। `FOREGROUND_SERVICE` permission আগেই declared (Bcore manifest:314)।
- **Parse/balance যাচাই compile যাচাই নয়** — এই VM-এ JDK/SDK/NDK নেই, তাই কম্পাইল করা হয়নি। আসল প্রমাণ GitHub Actions-এর সবুজ বিল্ড + ফোনের instrumented run।

## ফাইল তালিকা (Patch 106, cumulative — Patch 105-fix1 tree-র ওপর)
- `Bcore/src/main/java/top/niunaijun/blackbox/core/system/MainKeepAliveService.java` (নতুন, ১০২ লাইন, 106-1)
- `Bcore/src/main/AndroidManifest.xml` (2197 → 2207 লাইন, service declare)
- `app/src/main/java/com/clonelab/app/util/MainKeepAlive.kt` (নতুন, ১০৩ লাইন, 106-1 starter)
- `app/src/main/java/com/clonelab/app/app/App.kt` (79 → 92 লাইন, start call)
- `app/src/main/java/com/clonelab/app/util/LogcatTee.kt` (643 → 744 লাইন, 106-2a/b/c)
- `CHANGES_BN.md` (4440 → 4481 লাইন), `NOT_DONE.md` (1102 → 1114 লাইন), `REGRESSION.md` (199 → 210 লাইন) (এই ডকগুলো)
- ০ .apk, ০ vcam ফাইল।

# Patch 105-fix1 — P105-র ৭টা minor/nit ঠিক করা (2026-12-09)

P105 audit-এ ৭টা minor/nit ইচ্ছাকৃতভাবে ঠিক করা হয়নি; ইউজার "কেন ঠিক করোনি" জিজ্ঞেস করে সবগুলো ঠিক করতে বলেছেন। এই fix1 শুধু ওই ৭টাই ঠিক করে — P105-1/2/3-র আচরণ (nit 5–6 ছাড়া) ছোঁয়া হয়নি।

## কী ঠিক করা হয়েছে — ৭টা nit

1. **"via WebView" ব্যাখ্যা ভুল ছিল — ৩ জায়গায় ঠিক করা হয়েছে:** সত্যিটা #29-র ফাইল থেকে যাচাই করা — `CloneLab-diagnostics__29-9421903e.txt` L2570: `12-09 22:19:05.525 16952 16952 E BActivityThread: Unable to instantiate service org.chromium.content.app.SandboxedProcessService12: java.lang.ClassNotFoundException: ... DexPathList[[zip file "/data/app/.../com.google.android.webview-.../base.apk"]...` — লাইনটা E-level, আর DexPathList পাথে শুধু ছোট হাতের `com.google.android.webview` (package নাম), বড় হাতের "WebView" কোথাও নেই। তাই case-sensitive "WebView" substring মেলেনি; লাইনটা System Logcat সেকশনে বেঁচেছিল LogcatReader-এর E-level fallback (`\s[EF]\s`, LogcatReader.kt:173) দিয়ে — "WebView দিয়ে" নয়। ঠিক করা হয়েছে: CHANGES_BN.md-র P105-2 সেকশন, LogcatTee.kt-র KEEP-লিস্ট কমেন্ট, LogcatReader.kt-র interesting-লিস্ট কমেন্ট।
2. **Marker সংখ্যা ভুল ছিল — আবার মেপে ঠিক করা হয়েছে:** P105-তে লেখা ছিল dispatcher 20→23, BActivityThread 4→7, LogcatTee 8→30। P104 tree নতুন করে বানিয়ে (`grep -c "Patch 10"`, লাইন-গণনা) আর P105 tree-র সঙ্গে মিলিয়ে মাপা হয়েছে: dispatcher **14→16**, BActivityThread **4→6**, LogcatTee **8→27**, LogcatReader 2→3 (এটা ঠিকই ছিল)। বাড়তি সব "Patch 105" mention — P100–P104 marker অক্ষত। LogcatTee-তে occurrence ২৮টা (লাইন ২৭টা) — P105 tree-র L560-র export-header স্ট্রিং-এ এক লাইনে "Patch 100" আর "Patch 105" দুটোই আছে।
3. **"৩টা Java + ১টা Kotlin" ভুল ছিল:** আসলে ২টা Java + ২টা Kotlin (AppServiceDispatcher.java, BActivityThread.java, LogcatTee.kt, LogcatReader.kt) — NOT_DONE.md-র P105 সেকশনে ঠিক করা হয়েছে।
4. **`started = true` move-এর benefit theoretical — সৎ করে লেখা হয়েছে:** একমাত্র caller `App.kt:73` (App.onCreate, process-প্রতি একবার) — দ্বিতীয় `start()` কল বাস্তবে নেই, তাই transient-false হলে retry-র সুযোগ আসে না। Move-টা রাখা হয়েছে (আগের চেয়ে খারাপ নয়), কিন্তু "race ঠিক হয়েছে" দাবি সরিয়ে CHANGES_BN.md-র P105-3 বুলেট আর LogcatTee.kt-র কমেন্টে সৎ নোট লেখা হয়েছে।
5. **(কোড) `watchdogStarted` কখনো reset হতো না — ঠিক করা হয়েছে:** `start()`-এ `watchdogThread.start()` এখন try/catch-এ — throw করলে (practically unreachable) flag reset হয়, আর rethrow করা হয় না (tee thread ততক্ষণে start হয়ে গেছে — outer catch `started=false` করে tee-কেও মেরে ফেলত)। আর `runWatchdog()`-র তিনটে exit পথেই (sleep interrupt, stop-এর পর return, loop শেষ) `watchdogStarted = false` — পরের `start()`-এ নতুন watchdog চলতে পারবে। ১০ সেকেন্ড heartbeat / ১২০ সেকেন্ড destroy আচরণ অপরিবর্তিত। সূক্ষ্ম সীমা: reset আর নতুন start()-এর মধ্যে lock নেই — কিন্তু দ্বিতীয় start() caller-ই নেই (App.kt:73 একবার), তাই বাস্তবে ঘটে না।
6. **(কোড) stop-এর পর একটা heartbeat আসত — ঠিক করা হয়েছে:** `runWatchdog()`-এ sleep থেকে ওঠার পর `if (!started) return` গার্ড — heartbeat emission-এর আগে `started` আবার চেক করা হয়। ১০ সেকেন্ড/১২০ সেকেন্ড আচরণ অপরিবর্তিত।
7. **REGRESSION (b) LOGINED attribution file-by-file যাচাই করা হয়েছে:** REGRESSION.md-র P105 (b) বুলেটে যাচাই-নোট যোগ করা হয়েছে — `mylog-92988e79.txt` L4553 (duplicate কপি L4584): `12-09 21:57:52.381 I/LoginService(31462): :onLoginStatus: V2NIM_LOGIN_STATUS_LOGINED`; session 3 = #28-র ৩য় session (pid 12582 → 21289 → 31370); main pid 31370 প্রমাণিত (`am_proc_start [0,31370,10841,com.clonelab.app,...]` 21:57:38.936, mylog L706; `SESSION: === new session pid=31370 ===` 21:57:39.504, mylog L766)। `CloneLab-diagnostics__28-0ceb17c9.txt`-এ LOGINED ০ বার — ওই export blind ছিল (tee stalled), প্রমাণ mylog-only। "টানা ১০ export-এ প্রথম" #28 audit record অনুযায়ী — fix1-এ ১০টা export আবার মেলানো হয়নি।

## যাচাই (এই VM-এ যা করা হয়েছে — কম্পাইল নয়)
- Pristine P105 tree নতুন করে বানানো হয়েছে (base `Clonelab-main__10-03e0ab45.zip` + patch 96, 97, 98, 99, 99-fix1, 100, 101, 102, 103, 104, 105 — repo root-এ unzip; stale `clonelab-patch-work/base` tree ব্যবহার করা হয়নি) আর fix1 tree-র সঙ্গে `diff -rq` করা হয়েছে: **ঠিক ৫টা ফাইলই বদলেছে, আর কিছু নয়** — `LogcatTee.kt`, `LogcatReader.kt`, `CHANGES_BN.md`, `NOT_DONE.md`, `REGRESSION.md`। `AppServiceDispatcher.java` আর `BActivityThread.java` ছোঁয়া হয়নি।
- Nit 5–6-র Kotlin বদল লাইন ধরে হাতে যাচাই করা হয়েছে: নতুন import ০টা; নতুন local ০টা (`e` শুধু catch-প্যারামিটার, একবারই bind হয়); `watchdogStarted` @Volatile var — তিনটে exit পথেই reset; `Thread.start()`-র catch `Throwable` ধরে, rethrow করে না (কারণ কমেন্টে লেখা); heartbeat গার্ড sleep-এর পর, emission-এর আগে; WATCHDOG_POLL_MS (10000L) আর HEARTBEAT_STUCK_AFTER_MS (120000L) অপরিবর্তিত। Brace/paren/bracket ব্যালান্স (string/comment বাদ দিয়ে গোনা) — ২/২ Kotlin ফাইল ঠিক।
- Kotlin ≤1.4 স্ক্যান: নতুন কোডে শুধু `if`/assignment/`return`/try-catch — post-1.4 API ০টা (`.lowercase()` ০টা)। কোনো strings.xml ছোঁয়া হয়নি (apostrophe স্ক্যান লাগেনি — ছোঁয়া ফাইলে strings.xml নেই)।
- **Parse/balance যাচাই compile যাচাই নয়** — এই VM-এ JDK/SDK/NDK নেই, তাই কম্পাইল করা হয়নি। আসল প্রমাণ GitHub Actions-এর সবুজ বিল্ড + ফোনের instrumented run।

## ফাইল তালিকা (Patch 105-fix1, cumulative — Patch 105 tree-র ওপর)
- `app/src/main/java/com/clonelab/app/util/LogcatTee.kt` (611 → 643 লাইন, nit 1/4/5/6)
- `app/src/main/java/com/clonelab/app/util/LogcatReader.kt` (176 → 180 লাইন, nit 1)
- `CHANGES_BN.md` (4414 → 4440 লাইন), `NOT_DONE.md` (1095 → 1102 লাইন), `REGRESSION.md` (193 → 199 লাইন) (এই ডকগুলো)
- ০ .apk, ০ vcam ফাইল।

# Patch 105 — renderer bind Service0-এ force + CNFE diary লাইন + আসল tee watchdog (2026-12-09)

## সৎ সীমা — প্রথমেই পড়ুন
- **এই VM-এ কম্পাইল করা হয়নি** — JDK/SDK/NDK নেই। আসল প্রমাণ ফোনের সবুজ extract-triggered বিল্ড + লগ।
- **তিনটে আইটেমের কোনোটারই ফোন প্রমাণ নেই** — এই প্যাচের ফিক্সগুলো কোডে লেখা, কিন্তু Task/Credit পেজ কনটেন্টসহ রেন্ডার না হওয়া পর্যন্ত "ঠিক হয়েছে" বলা যাবে না (REGRESSION.md দেখুন)।
- **এই ডক-সেকশনটা কোড লেখার ওয়ার্কারই লিখেছে** — প্যাচে কোড বদল আছে (নিচে "কী বদলানো হয়েছে" দেখুন); কোড-সাইড যাচাই (ব্রেস ব্যালান্স, কল-সাইট সিগনেচার, স্ক্যান) নিচে "যাচাই" সেকশনে।

## কেন — প্রমাণিত তথ্য (Diagnostics #28 + #29, 2026-12-09 — নতুন করে তদন্ত করা হয়নি, export ফাইলগুলো পড়ে যাচাই করা হয়েছে)
- **CNFE-ই আসল কারণ — #29-তে প্রমাণিত:** Service12 CNFE 22:19:05.500 আর Service13 CNFE 22:19:14.723, দুটোতেই DexPathList-এ শুধু WebView base.apk — Service12/13 ওই dex-এ নেই। Service0 base.apk-তে আছে — #28 phase (a)-তে created=true প্রমাণিত, Task/Credit Service0 দিয়ে খুলেছিল। Chromium CNFE-র পর Service0-তে fallback করে না — চিরকাল ঘোরে। Mako `:p3`-তে চলে → slot 3 → service 12–15, তাই Service0 কখনো attempt-ই হয় না।
- **#28-র "CNFE = 0" ভুল ছিল — সংশোধন:** ওটা Diary-blindness artifact ছিল — AppLogger diary-তে printStackTrace লাইন কখনো আসেই না (BActivityThread শুধু logcat-এ লেখে), আর #28-র System Logcat window blind ছিল। CNFE তখনো হচ্ছিল; diary পড়ে "০" বলা ভুল ছিল। এই প্যাচের P105-2 সেই অন্ধত্বটা ঠিক করে (নিচে)।
- **P103-র premise এই ফোনে ভুল — সংশোধন:** Trichrome library APK host-এ নেই (monolithic WebView, splits=<none>), `Patch103: no Trichrome library APK found` ×২ — dex injection-এর কোনো source নেই। P103-র কোড ছোঁয়া হয়নি (harmless fail-open), P105-1 তার ওপর নির্ভর করে না।
- **Diary tee ৪র্থ বার stall করেছে:** #28-তে শেষ event 21:53:25, #29-তে শেষ event 22:10:02 — #29-র পুরো session (22:19:00–22:19:24, Task tap + CNFE) diary-তে নেই — অথচ export-এ "Tee running now: yes"। P104-4 watchdog-এর কোনো restart লাইন নেই। কারণটা কোড থেকে প্রমাণিত (নিচে P105-3): P104-4 শুধু exit দেখে, stuck read দেখে না।

## কী বদলানো হয়েছে — ১: সব renderer bind Service0-এ force (P105-1, CORE)
- `Bcore/.../app/dispatcher/AppServiceDispatcher.java` (593 → 657 লাইন): `getOrCreateService()` এখন `createService()` ডাকার আগে `rewriteRendererServiceForInstantiation(serviceInfo)` ডাকে। নাম `org.chromium.content.app.SandboxedProcessServiceN` (N=1..39) হলে instantiation target `...Service0` হয় — original ServiceInfo কখনো mutate হয় না, copy ctor-এ নাম বদলে দেওয়া হয়।
  - Intent / record key অপরিবর্তিত — outcome লগ এখনো requested নামেই আসে (`renderer bind ...Service12 created=...`)। `serviceInfo.processName` ছোঁয়া হয় না — stub-process placement আগের মতোই থাকে (শুধু ক্লাস বদলায়)। Service0 নিজে আর non-renderer service pass-through (কোনো rewrite লাইন নেই) — #28(a)-র working পথ অপরিবর্তিত।
  - Rationale (কোড কমেন্টেও লেখা): ৪০টা SandboxedProcessServiceN ক্লাস identical entry point — একই ChildProcessService, একই binder protocol; শুধু manifest-এর process আলাদা, আর সেটা processName থেকে আসে, class name থেকে নয়।
  - প্রমাণের লাইন (Log + diary দুই জায়গায়): `Patch105 renderer bind org.chromium.content.app.SandboxedProcessService12 -> org.chromium.content.app.SandboxedProcessService0`।
  - P103-র injection কোড ছোঁয়া হয়নি — rewrite তার ওপর নির্ভর করে না; P104-3 test-slot flag-ও আগের মতোই কাজ করে (flag এখনো কোন stub process-এ bind হবে সেটা বদলায় — শুধু instantiation সব slot-এ Service0)।

## কী বদলানো হয়েছে — ২: CNFE diary-তে আনা (P105-2)
- `Bcore/.../app/BActivityThread.java` (5390 → 5439 লাইন): `createService()`-র catch-এ Slog.e লাইনের পাশাপাশি এক লাইনের diary entry — `Patch105 Unable to instantiate service <name>: <exception>` — নতুন `appendDiaryLine()` helper (P104-2-র `AppServiceDispatcher.appendDiaryLine`-এরই pattern, Bcore AppLogger import করতে পারে না বলে direct FileOutputStream append; কখনো throw করে না)। Failure path শুধু — প্রতি bind-এ নয়, প্রতি failed instantiation-এ এক লাইন। `createJobService()` ছোঁয়া হয়নি — renderer service ওই পথে যায় না (NOT_DONE.md দেখুন)।
- `app/.../util/LogcatTee.kt` KEEP list + `app/.../util/LogcatReader.kt` interesting list (দুটোই sync-এ রাখার convention): নতুন চারটে substring — `BActivityThread`, `Unable to instantiate service`, `ClassNotFoundException`, `SandboxedProcessService`। সৎ নোট: tee-র filter-এ `System.err` আগেই ছিল — System.err CNFE stack লাইনগুলো filter-এ আটকায়নি; #28-র "CNFE = 0" tee-র দোষ নয়, tee stuck (P105-3) + diary coverage gap-এর দোষ। নতুন substring-গুলো ধরবে Slog.e লাইনটা, যেটা আগে কোনো substring-ই ধরত না (#29-তে System Logcat সেকশনে ওটা বেঁচেছিল LogcatReader-এর E-level fallback (`\s[EF]\s`) দিয়ে — লাইনটা E-level (`E BActivityThread`); DexPathList পাথে শুধু ছোট হাতের `com.google.android.webview` আছে, বড় হাতের "WebView" নেই, তাই case-sensitive "WebView" substring মেলেনি — আগের "WebView দিয়ে বেঁচেছিল" ব্যাখ্যাটা ভুল ছিল, fix1-এ ঠিক করা হয়েছে)।

## কী বদলানো হয়েছে — ৩: আসল tee watchdog — liveness watchdog (P105-3)
- `app/.../util/LogcatTee.kt` (397 → 611 লাইন): **P104-4 কেন ফেল করেছে, কোড থেকে নির্ণয়** — P104-4 একটা EXIT watchdog: `runTee()` লুপ `runTeeAttempt()` ফেরার পরেই চলে। `BufferedReader.readLine()`-এ চিরকাল আটকে থাকা thread কখনো ফেরে না — তাই কোনো exit লাইন নেই, কোনো restart নেই, আর `running` true-ই থাকে (শুধু finally-তে false হয়) — export "Tee running now: yes" বলে, diary-তে কিছু আসে না। #28/#29-র প্রমাণ এর সঙ্গে মেলে: tee instance 2 (pid 21289, 21:53:27 থেকে) আর instance 4 (pid 16121, ~22:18 থেকে) শূন্য লাইন capture করেছে — নিজের "tee started" লাইনটাও না — watchdog লাইন শূন্য; instance 1 আর 3 মিনিটখানেক কাজ করেছে; instance 3 মাঝ-session-এ 22:10:02-এ থেমেছে, exit লাইন ছাড়া।
- **ফিক্স — progress দেখে, thread life দেখে নয়:** আলাদা daemon thread (`logcat-tee-watchdog`) প্রতি ১০ সেকেন্ডে একটা heartbeat লগ লাইন পাঠায় (tag `LogcatTeeHeartbeat`, KEEP list-এ আছে — diary-তেও পড়ে) আর `running` true থাকা অবস্থায় ১২০ সেকেন্ড (১২টা missed heartbeat) কোনো heartbeat ফিরে না দেখলে বর্তমান logcat child-কে `destroy()` করে — তাতে আটকে থাকা readLine() EOF/throw পায়, P104-4 লুপ attempt restart করে আর লগ করে (reason তখন `"stuck"`, "eof" নয়)। Idle অ্যাপে legitimately কোনো kept লাইন নাও আসতে পারে — তাই "kept লাইন নেই" কখনো death-এর প্রমাণ নয়; heartbeat নিজে লগ করা হয় বলেই stream-এর প্রমাণ মেলে।
- **stderr drain:** `runTeeAttempt()` এখন child-এর stderr আলাদা daemon thread-এ drain করে (discard) — `Runtime.exec` stderr drain করে না; ভর্তি stderr pipe-এ আটকে থাকা child stdout-ও আটকে দেয় — silent-but-live child-এর দ্বিতীয় candidate কারণ।
- **`started` flag race — fix1-এ সৎ সংশোধন:** `start()`-এ `started = true` এখন main-process চেকের পরে বসে (আগে চেকের আগে বসত)। কিন্তু benefit-টা theoretical: একমাত্র caller `App.kt:73` (App.onCreate, process-প্রতি একবার) — দ্বিতীয় `start()` কল বাস্তবে নেই, তাই transient-false হলে retry-র সুযোগ আসে না। Move-টা আগের চেয়ে খারাপ নয় (harmless), শুধু "race ঠিক হয়েছে" দাবি করা যায় না — LogcatTee.kt-র কমেন্টেও একই সৎ নোট যোগ করা হয়েছে।
- **Export header এখন সত্যি বলে:** `Tee running now: yes (last logcat line read Xs ago) (heartbeat seen Ys ago)` — "running: yes" একা #28/#29-তে মিথ্যে বলেছিল; পরের audit export থেকেই stuck বনাম live আলাদা করতে পারবে।
- **নতুন লাইন:** `Patch105 Diary tee restarted (stuck: no heartbeat seen for Xs; destroying logcat child to force a restart)` (AppLogger WARNING — APP LOG সেকশনেও আসে) + P104-4-র `Logcat tee exited (stuck); restarting in ... ms` লাইন।

## ছোঁয়া হয়নি — no-change (ইচ্ছাকৃত)
- `WebViewTrichromeDex.java` (P103 injection) — এক লাইনও বদলানো হয়নি; premise ভুল হলেও fail-open harmless, আর P105-1 তার ওপর নির্ভর করে না। কোনো vcam ফাইল নেই, কোনো `.apk` নেই।
- Non-renderer bind আর Service0 পথ — rewrite শুধু N=1..39 renderer নামে চলে; বাকি সব pass-through।
- `WebViewRendererSlots.java` (P104-3 test-slot flag) — অপরিবর্তিত; flag এখনো stub placement বদলায়, instantiation Service0-তে collapse হয়।

## যাচাই (এই VM-এ যা করা হয়েছে — কম্পাইল নয়)
- Pristine Patch 104 tree নতুন করে বানানো হয়েছে (base `Clonelab-main__10-03e0ab45.zip` + patch 96, 97, 98, 99, 99-fix1, 100, 101, 102, 103, 104 — patch zip-গুলো repo root-এ unzip; stale `clonelab-patch-work/base` tree ব্যবহার করা হয়নি, `Clonelab-main__13.zip` ব্যবহার করা হয়নি) আর P105 tree-র সঙ্গে `diff -rq` করা হয়েছে: **ঠিক ৪টা কোড ফাইলই বদলেছে, আর কিছু নয়** — `AppServiceDispatcher.java`, `BActivityThread.java`, `LogcatTee.kt`, `LogcatReader.kt`। P103/P104 marker অক্ষত (কোনো patch-এর marker সংখ্যা কমেনি — `Patch 10x` grep-এ যাচাই, fix1-এ আবার মাপা: dispatcher 14→16, BActivityThread 4→6, LogcatTee 8→27, LogcatReader 2→3 — বাড়তি সব "Patch 105" mention; P102 outcome লাইন byte-identical)। P105-তে লেখা 20→23 / 4→7 / 8→30 ভুল ছিল — সঠিক সংখ্যা এগুলো (`grep -c "Patch 10"`, লাইন-গণনা; LogcatTee-তে occurrence ২৮টা — P105 tree-র L560-র export-header স্ট্রিং-এ এক লাইনে "Patch 100" আর "Patch 105" দুটোই আছে)।
- প্রতিটা বদলানো ফাইল হাতে পড়া হয়েছে: প্রতিটা নতুন import-এর symbol ব্যবহৃত (`FileOutputStream` — `appendDiaryLine`-এ; `android.util.Log` — `runWatchdog`-এর `Log.d`-তে); প্রতিটা নতুন/বদলানো কল-সাইটের আর্গুমেন্ট সংখ্যা callee সিগনেচারের সঙ্গে মেলা — `new ServiceInfo(ServiceInfo)` copy ctor ১ আর্গুমেন্ট (P102-তেই এই codebase-এ ব্যবহৃত, প্রমাণিত); `Integer.parseInt(String)` ১; `String.startsWith/substring` ১; `Log.d(TAG, String)` ২; `appendDiaryLine(String)` ১ (দুটো ফাইলেই local static); `BlackBoxCore.getContext()` ০ আর্গুমেন্ট (BActivityThread-এ আগেই ব্যবহৃত); `process.errorStream.bufferedReader(Charsets.UTF_8)` — `InputStream.bufferedReader` Kotlin 1.0+ stdlib; `Thread(Runnable, String)` — আগের কোডেরই pattern; `AppLogger.warning/info/failure` আগের মতোই; `StringBuilder.append(Long)` — export header-এর age গণনায়।
- **একটা compile-level ভুল ধরা পড়েছে (verifier-এর fix, কোড লেখার সময়েই):** `LogcatTee.kt`-এ `currentLogcatProcess: Process?` লেখা হয়েছিল — কিন্তু ফাইলে `android.os.Process` import আছে, `java.lang.Process` নয় — type mismatch হতো। `java.lang.Process?` (fully qualified) করে দেওয়া হয়েছে; আর কোনো `Process` নামের সংঘাত নেই (`Process.myPid()` — `isMainProcess`-এ — `android.os.Process`-ই চায়, অপরিবর্তিত)।
- Brace/paren/bracket ব্যালান্স (string/comment বাদ দিয়ে গোনা) — ৪/৪ ফাইল ঠিক।
- **Mandatory স্ক্যান:** পুরো tree-র ৪টা `strings.xml` (৯টা apostrophe) — unescaped apostrophe **০টা** (consecutive backslash গুনে; কোনো strings.xml ছোঁয়া হয়নি); সব Kotlin ফাইল — post-1.4 API **নেই** (`.lowercase()`/`.uppercase()` ০টা); নতুন Kotlin কোডে শুধু ১.৪ API (`System.currentTimeMillis()`, `Thread.sleep`, `Log.d`, `bufferedReader`, `.use`, `contains`)।
- **Parse/balance যাচাই compile যাচাই নয়** — এই VM-এ JDK/SDK/NDK নেই, তাই কম্পাইল করা হয়নি। আসল প্রমাণ GitHub Actions-এর সবুজ বিল্ড + ফোনের instrumented run।

## ফাইল তালিকা (Patch 105, cumulative — Patch 104 tree-র ওপর)
- `Bcore/src/main/java/top/niunaijun/blackbox/app/dispatcher/AppServiceDispatcher.java` (593 → 657 লাইন, P105-1)
- `Bcore/src/main/java/top/niunaijun/blackbox/app/BActivityThread.java` (5390 → 5439 লাইন, P105-2 diary লাইন)
- `app/src/main/java/com/clonelab/app/util/LogcatTee.kt` (397 → 611 লাইন, P105-2 KEEP + P105-3 watchdog)
- `app/src/main/java/com/clonelab/app/util/LogcatReader.kt` (164 → 176 লাইন, P105-2 interesting list)
- `CHANGES_BN.md`, `NOT_DONE.md`, `REGRESSION.md` (এই ডকগুলো)
- ০ .apk, ০ vcam ফাইল।

## ফোন-টেস্ট চেকলিস্ট (Patch 105-র প্রমাণ — কী খুঁজতে হবে)
- Fresh start, Mako খোলা, Task একবার tap, ১০ সেকেন্ড অপেক্ষা, খোলা অবস্থায় export (mylog CloneLab খোলার আগে চালু): `Patch105 renderer bind org.chromium.content.app.SandboxedProcessService12 -> org.chromium.content.app.SandboxedProcessService0` (logcat + diary); তারপর `renderer bind ...Service12 created=true binder=non-null` (requested নামেই outcome লাইন); তারপর Task পেজ কনটেন্টসহ রেন্ডার।
- CNFE এলে (rewrite কাজ না করলে): APP LOG সেকশনে `Patch105 Unable to instantiate service ...Service12: java.lang.ClassNotFoundException...` এক লাইন; LOGCAT DIARY-তে System.err CNFE stack লাইন; System Logcat-এ `E BActivityThread: Unable to instantiate service...`।
- Tee প্রমাণ: LOGCAT DIARY-তে `LogcatTeeHeartbeat` লাইন প্রতি ১০ সেকেন্ডে; export header-এ `Tee running now: yes (last logcat line read Xs ago) (heartbeat seen Ys ago)` — heartbeat age ১২০ সেকেন্ডের নিচে থাকতে হবে; stuck হলে `Patch105 Diary tee restarted (stuck: ...)` + `Logcat tee exited (stuck); restarting in ...` লাইন।
- Regression: Gmail লগইন, email লগইন, Credit, ৩০ সেকেন্ড খোলা, gate — REGRESSION.md (a)–(f) দেখুন।

# Patch 104 — HTTP-failure diagnostic hook + diary লাইন + test-slot flag + tee watchdog + Pine throttle (2026-12-09)

## সৎ সীমা — প্রথমেই পড়ুন
- **এই VM-এ কম্পাইল করা হয়নি** — JDK/SDK/NDK নেই। আসল প্রমাণ ফোনের সবুজ extract-triggered বিল্ড + লগ।
- **HTTP-র কারণ এখনো অজানা (#27 প্রমাণ থেকে নির্ধারণ করা যায়নি)** — এই প্যাচে কোনো HTTP ফিক্স বানানো হয়নি, শুধু কারণটা ধরার diagnostic হুক যোগ হয়েছে। পরের instrumented run-এ নতুন হুকের লাইনেই আসল status/error code দেখা যাবে (NOT_DONE.md দেখুন)।
- **Task/Credit এই প্যাচেও ফোনে প্রমাণ হয়নি** — #27-তে renderer এখন কাজ করে (Chromium error পেজ রেন্ডার হয়, স্ক্রিনশট প্রমাণ), কিন্তু পেজটা HTTP-তে ফেল করে (`net::ERR_HTTP_RESPONSE_CODE_FAILURE`)। এই প্যাচের আইটেমগুলো কোডে লেখা, কিন্তু Task/Credit পেজ কনটেন্টসহ রেন্ডার না হওয়া পর্যন্ত "ঠিক হয়েছে" বলা যাবে না।
- **এই ডক-সেকশনটা ডক লেখার ওয়ার্কার লিখেছে** — প্যাচে কোড বদল আছে (নিচে "কী বদলানো হয়েছে" দেখুন); এই লাইনটা শুধু বলছে ডক-লেখক নিজে কোড ছোঁয়নি, আর কোড-সাইড যাচাই (ব্রেস ব্যালান্স, কল-সাইট সিগনেচার) কোড-ওয়ার্কার/অডিটর করেছে। যাচাইয়ের সারাংশ নিচে "যাচাই (ডক-ওয়ার্কার)" সেকশনে।
- **vivo PEM কোডে ঠিক করা যায় না** — এই প্যাচের কোনো ফিক্স PEM force-stop থামায় না (NOT_DONE.md দেখুন)।
- **CNFE ফিক্স এখনো অপ্রমাণিত** — Trichrome dex injection (P103) non-`:p0` রানে এখনো টেস্ট হয়নি; এই প্যাচ সেই টেস্টটা সম্ভব করার flag যোগ করেছে, নিজে CNFE ঠিক করেনি।

## কেন — প্রমাণিত তথ্য (Diagnostics #27 + ২টা mylog, 2026-12-09 — নতুন করে তদন্ত করা হয়নি)
- **Renderer এখন কাজ করে, ব্যর্থতা HTTP স্তরে সরে গেছে:** ইউজারের ২টা স্ক্রিনশট (20:50:21 Task, 20:50:29 Credit) — Task আর Credit এখন চিরকাল ঘোরার বদলে Chromium error পেজ দেখায়: `Web page not available — net::ERR_HTTP_RESPONSE_CODE_FAILURE`। অর্থাৎ bind → instantiate → load → Chromium রেন্ডার — সব হয়; পেজের request-টা failing HTTP response পেয়েছে। Task URL: `https://web.matchu.app/new/index.html#/task?link_from=app&version=0&lang=en`; Credit URL: `https://web.matchu.app/new/index.html#/user-income-diamond?link_from=app&version=735&lang=en`। দুটোই একইভাবে ফেল করেছে — version-এর পার্থক্য (0 বনাম 735) একা কারণ নয়।
- **আসল status অজানা:** Chromium-এর network error logcat-এ আসে না, কোনো channel-এও ধরা পড়েনি — তাই `ERR_HTTP_RESPONSE_CODE_FAILURE`-এর পেছনের exact HTTP status #27-র প্রমাণ থেকে জানা যায়নি। এটাই P104-1-এর কারণ।
- **P103 আংশিক প্রমাণিত:** P103-3 প্রমাণিত (`=== WEBVIEW RENDERER STATE ===` সেকশন + Diary লাইন, resolver 40/40, pkg.services=53 — `:black`-সাইড repair ৩য় বার প্রমাণিত)। P103-1 অপ্রমাণিত (Trichrome dex injected লাইন ০ বার — bind blind gap-এ হয়েছে)। P103-2 অপ্রমাণিত (`BindService 40/40` ০ বার, টানা ৪র্থ; renderer bind outcome লাইন ০ বার)।
- **CNFE ফিক্স অপরীক্ষিত:** Service8/9 কখনো attempt-ই হয়নি — Mako `:p0`-তে চলেছে (slot 0 → Service0..3, পুরনো working পথ)। এটাই P104-3-এর কারণ।
- **Diary tee 20:49:08-এ মারা গেছে** (প্রথম loadUrl-এর ৬৭ সেকেন্ড আগে) — আর mylog-এর effective window মাত্র ~১২ সেকেন্ড (Pine `File.exists()` storm ~২,৫০০ লাইন/সেকেন্ডে ৪ MB বাফার ভরে যায়)। এটাই P104-2 (diary লাইন) আর P104-5 (Pine throttle)-এর কারণ।
- **`:black` ~৪০ সেকেন্ডে ৪ বার মারা গেছে** (DeathRecipient restart কাজ করেছে; কারণ অপ্রমাণিত)। P104-6-এ এর কোনো কোড ফিক্স নেই — capture requirement NOT_DONE.md-তে।
- **লগইন এখন INSTANT (ইউজারের রিপোর্ট, 2026-12-09 21:03 +06):** পাসওয়ার্ড দেওয়ার পর আর loading নেই — আগের মিনিটখানেকের লোডিং (18:30 +06-এ রিপোর্ট করা, আর 2026-12-07-এর ৩–৭ মিনিটের first-login slowness) থেকে বদলে গেছে। **এটা USER-REPORTED, লগ-প্রমাণ বাকি — লগইন গতি "ঠিক হয়েছে" বলে দাবি করা হয়নি** (REGRESSION.md (b) দেখুন)।

## কী বদলানো হয়েছে — ১: HTTP-failure diagnostic হুক (P104-1, CORE diagnostic)
- `Bcore/.../fake/hook/WebViewClientWrapper.java` (243 → 423 লাইন): `onReceivedError` (দুটো overload-ই) আর `onReceivedHttpError` এখন প্রথমে লগ করে (Slog + diary, কখনো throw করে না, host+path শুধু), তারপর original-কে unwrapped forward করে — original-এর exception আগের মতোই propagate হয়।
  - লগ হয়: `onReceivedError` — errorCode / description / failingUrl / isForMainFrame; `onReceivedHttpError` — statusCode / request URL / isForMainFrame। প্রতিটা ফিল্ড আলাদা try/catch-এ নেওয়া, fallback-সহ — একটা ফিল্ড ফেল করলেও লাইনটা আসে।
  - URL host+path শুধু — query/fragment কখনো লগ হয় না (Patch 93 loadUrl হুকের privacy নিয়ম)।
  - তিনটে callback-ই লগ করা হয় — কোনটায় এই failure আসে, সেটা প্রতিষ্ঠিত নয় বলে।
- `Bcore/.../app/BActivityThread.java` — Patch 93 loadUrl region শুধু (L3986–4057): লগ করা value host-only থেকে host+path হয়েছে (`Uri.getPath()`, কখনো query/fragment নয়) — যাতে একই host-এর Task/Credit পেজ (`/new/index.html`) অন্য পেজ থেকে আলাদা করা যায়।
- প্রমাণের লাইন: `Patch104 WebView onReceivedError: code=... desc=... url=<host+path> mainFrame=...`, `Patch104 WebView onReceivedHttpError: status=... url=<host+path> mainFrame=...` (logcat + diary দুই জায়গায়)।

## কী বদলানো হয়েছে — ২: diary লাইন (P104-2)
- `WebViewTrichromeDex.java` (214 → 252 লাইন): `injectOneApk()`-এর success লাইন এখন একবার `injectedMsg` হিসেবে বানিয়ে Slog-এ লগ করা হয়, তারপর একই content diary-তে append করা হয়। `appendDiaryLine()` নতুন (FileOutputStream append, UTF-8, Throwable ধরে, কখনো throw করে না)।
- `AppServiceDispatcher.java` (549 → 593 লাইন): `logRendererResolverStateOnce()` আর `logRendererBindOutcome()` এখন logcat লাইনের একই content diary-তেও append করে। `appendDiaryLine()` নতুন। Outcome-লাইনের "প্রতি bind-এ ঠিক একটা লাইন" গ্যারান্টি অক্ষত — `appendDiaryLine` কখনো throw করে না।
- Diary পথ (কোড থেকে যাচাই করা): সব process host app-এর filesDir share করে, তাই Bcore-সাইড FileOutputStream append `filesDir/diagnostics/clonelab-diagnostics.log`-এ গিয়ে পড়ে — Diagnostics export যে ফাইল পড়ে — P103-3a-র `BPackageManagerService.writeWebViewRendererStateFile()`-এরই precedent। `AppLogger.kt` ছোঁয়া হয়নি, নতুন dependency নেই।

## কী বদলানো হয়েছে — ৩: test-slot flag (P104-3)
- `Bcore/.../utils/WebViewRendererSlots.java` (125 → 237 লাইন): test-only renderer-slot override, default-এ OFF। `slotForCurrentProcess()` প্রথমে override দেখে, তারপর আগের bpid slotting।
  - Opt-in: clone launch করার **আগে** `filesDir/diagnostics/webview-renderer-test-slot` ফাইলটা বানাতে হয়। খালি ফাইল → slot 1 (Service4..7); ১–৯ সংখ্যা → সেই slot (২ → Service8..11, অপরীক্ষিত range)। ফাইল process-প্রতি একবার পড়া হয় (প্রথম renderer bind) আর cache করা হয়; পড়া না গেলে / সংখ্যা না হলে / range-এর বাইরে হলে ignore করা হয় (warning-সহ) আর normal bpid slotting চলে। ফাইল মুছলে আবার normal।
  - **এই flag ফাইলের কোনো UI নেই** — run-as/adb দিয়ে হাতে বানাতে হয় (নিচে test procedure দেখুন)।
  - **bpid steering ইচ্ছাকৃতভাবে বাতিল:** bpid guest process-এর identity — `:pN` stub process নাম, proc dir, আর `:black` process map / restart path-এর key ঠিক করে — জোর করে বদলালে Mako-র সব process সরে যেত, শুধু renderer bind নয়। Override remap call site-এ বসানো হয়েছে, তাই শুধু WebView renderer bind-কেই ছোঁয়, আর কিছু নয়। `BProcessManagerService.java` আর `IActivityManagerProxy.java` ইচ্ছাকৃতভাবে ছোঁয়া হয়নি।
- **Test procedure (পরের instrumented run):**
  1. Clone launch করার আগে flag ফাইল বানান (Debug build, run-as কাজ করার কথা):
     `adb shell run-as com.clonelab.app sh -c 'mkdir -p files/diagnostics && echo 2 > files/diagnostics/webview-renderer-test-slot'`
  2. Mako launch করে Task চাপুন।
  3. Pass = mylog-এ `remap webview renderer service 0 -> 8` লাইন + CNFE ছাড়া Service8 bind।
  4. ফাইলটা মুছে ফেললে আবার normal slotting।
- **No-code alternative:** আগে অন্য কোনো cloned app launch করুন, যাতে সেটা `:p0` দখল করে — তারপর Mako launch করলে (bpid 1 → slot 1 → Service4) Service4..7 range-এ bind হবে।

## কী বদলানো হয়েছে — ৪: logcat tee watchdog (P104-4)
- `app/.../util/LogcatTee.kt` (319 → 397 লাইন): tee এখন watchdog-এর ভেতরে চলে — একটা attempt শেষ হলে (EOF / read failure / exec failure / unexpected exception) growing backoff-এ restart হয়, সর্বোচ্চ `MAX_TEE_RESTARTS = 5` বার (backoff 2s / 5s / 10s / 20s / 30s)। Bounded — কখনো spin-loop নয়। ৬টা attempt-এর পর একটা FAILURE লাইন লিখে থেমে যায় আর `started` clear করে, যাতে পরের `start()` আবার চেষ্টা করতে পারে।
- আগে silent ছিল এমন দুটো failure পথ এখন লগ করে: `readLine()` null (EOF) → FAILURE লাইন; `openWriter()` null → একটা FAILURE লাইন + writer আবার খুললে dropped-line count-সহ INFO recovery লাইন।
- **মৃত্যুর কোনো TIME assert করা হয় না:** লগে শুধু কী ঘটেছে লেখা থাকে (EOF / read failed / writer null / restart attempt N) — কারণ tee-যোগ্য লাইন না আসা gap দেখতে ঠিক মরা tee-র মতোই। 20:49:42-এর "second tee started but captured nothing" কেস পুরোপুরি ব্যাখ্যা হয়নি (NOT_DONE.md) — watchdog + failure লাইন পরের occurrence-টা diagnosable করে।

## কী বদলানো হয়েছে — ৫: Pine log throttle (P104-5)
- `Bcore/pine-core/.../top/canyie/pine/Pine.java` (1126 → 1217 লাইন): `handleCall`-এর per-call `Log.d` এখন throttled — প্রতি method-এর প্রথম call লগ হয়, তারপর প্রতি ১০০০তম call-এ একটা summary লাইন (`call #1000`, `#2000`, …), keyed by `Member` (`ConcurrentHashMap`, fail-open try/catch)। `Pine.log()`-ও একইভাবে throttled — constant format string-এ key করা (formatted text-এ নয়: bridge message-এ per-call address থাকে, সেটায় key করলে throttle হতোই না)। Hook নিজে ছোঁয়া হয়নি — শুধু তার logging কাটা হয়েছে। `PineConfig.java` আর `BlackBoxCore.java` ইচ্ছাকৃতভাবে ছোঁয়া হয়নি।
- কেন: PineConfig.debug on থাকলে Patch 72 DataPath হুকগুলো ~২,৫০০ লাইন/সেকেন্ড লিখত — ৪ MB mylog বাফার ~১২ সেকেন্ডে ভরে যেত।

## কী বদলানো হয়নি — ৬: `:black` churn (P104-6)
- **কোনো কোড বানানো হয়নি:** `:black` ~৪০ সেকেন্ডে ৪ বার মরার কোনো কোড-ফিক্স নির্দেশিত হয়নি — কারণ অপ্রমাণিত (LMK সন্দেহ করা হচ্ছে, কোনো kill লাইন নেই)। Watchdog ইতিমধ্যে `:black`-কে ১ সেকেন্ডের কমে restart করে। পরের run-এর capture requirement NOT_DONE.md-তে।

## যাচাই (ডক-ওয়ার্কার)
- Pristine Patch 103 tree নতুন করে বানানো হয়েছে (base `Clonelab-main__10-03e0ab45.zip` + patch 96, 97, 98, 99, 99-fix1, 100, 101, 102, 103 — patch zip-গুলো repo root-এ unzip) আর P104 tree-র সঙ্গে `diff -rq` করা হয়েছে: **ঠিক ৭টা কোড ফাইলই বদলেছে, আর কিছু নয়** — কোনো stray ফাইল নেই, দুই implementer-এর মধ্যে কোনো overlap নেই, ৩টা ডক implementer-রা ছোঁয়নি (size/mtime P103-র মতোই)। অপরিবর্তিত থাকা নিশ্চিত (SHA-256 মিলেছে): `BProcessManagerService.java`, `IActivityManagerProxy.java`, `PineConfig.java`, `BlackBoxCore.java`, `AppLogger.kt`।
- প্রতিটা বদলানো ফাইল হাতে পড়া হয়েছে: প্রতিটা নতুন import-এর symbol ব্যবহৃত (যেমন `BlackBoxCore.getContext()` — `public static Context getContext()`, ০ আর্গুমেন্ট; `Slog.d/w` ২- আর ৩-আর্গুমেন্ট overload; `AppLogger.warning/failure/info` আছে); প্রতিটা নতুন/বদলানো কল-সাইটের আর্গুমেন্ট সংখ্যা callee সিগনেচারের সঙ্গে মেলা; প্রতিটা local-এর scope; brace/paren/bracket ব্যালান্স (string/comment বাদ দিয়ে গোনা) — ৬/৬ ফাইল ঠিক; `BActivityThread.java`-তে একই naive গোনায় pristine P103-ও একই imbalance দেখায় (stripper artifact — string-এর ভেতরের `//` URL), P104-র delta নিজে balanced (+২/+২ paren)।
- **একটা মন্তব্য ঠিক করা হয়েছে (verifier-এর fix):** `WebViewRendererSlots.java`-তে class-level কমেন্টে `empty-of-digits` লেখা ছিল — কিন্তু খালি/whitespace-only ফাইল ignore হয় না, slot 1 force করে (`readTestSlotFile`) — কমেন্ট কোডের সঙ্গে মিলছিল না। `non-numeric` করে দেওয়া হয়েছে। এছাড়া কোনো কোড ফাইল বদলানো হয়নি।
- **Mandatory স্ক্যান:** পুরো tree-র ৪টা `strings.xml` (৫৫২টা string entry) — unescaped apostrophe **০টা** (consecutive backslash গুনে); সব Kotlin ফাইল — post-1.4 API **নেই** (`.lowercase()`/`.uppercase()` ০টা; শুধু সঠিক ১.৪ API `.toLowerCase()` ৭ বার, `UserProfileActivity.kt`-তে, আগের কোড)।
- **Parse/balance যাচাই compile যাচাই নয়** — এই VM-এ JDK/SDK/NDK নেই, তাই কম্পাইল করা হয়নি। আসল প্রমাণ GitHub Actions-এর সবুজ বিল্ড + ফোনের instrumented run।

## ফাইল তালিকা (Patch 104, cumulative — Patch 103 tree-র ওপর)
- `Bcore/src/main/java/top/niunaijun/blackbox/fake/hook/WebViewClientWrapper.java` (P104-1)
- `Bcore/src/main/java/top/niunaijun/blackbox/app/BActivityThread.java` (P104-1, loadUrl region শুধু)
- `Bcore/src/main/java/top/niunaijun/blackbox/utils/WebViewTrichromeDex.java` (P104-2)
- `Bcore/src/main/java/top/niunaijun/blackbox/app/dispatcher/AppServiceDispatcher.java` (P104-2)
- `Bcore/src/main/java/top/niunaijun/blackbox/utils/WebViewRendererSlots.java` (P104-3)
- `app/src/main/java/com/clonelab/app/util/LogcatTee.kt` (P104-4)
- `Bcore/pine-core/src/main/java/top/canyie/pine/Pine.java` (P104-5)
- `CHANGES_BN.md`, `NOT_DONE.md`, `REGRESSION.md` (এই ডকগুলো)
- ০ .apk, ০ vcam ফাইল।

# Patch 103 — Trichrome dex injection + আসল bind পথে probe + state ফাইলের diary/export (2026-12-09)

## সৎ সীমা — প্রথমেই পড়ুন
- **এই VM-এ কম্পাইল করা হয়নি** — JDK/SDK/NDK নেই। আসল প্রমাণ ফোনের সবুজ extract-triggered বিল্ড + লগ।
- **Task/Credit এই প্যাচেও ফোনে প্রমাণ হয়নি** — Diagnostics #26-তে Task দুবার চাপা হয়েছে, loadUrl ৫ বার এসেছে, DNS একবার resolve হয়েছে, কিন্তু রেন্ডারের প্রমাণ ০ (REGRESSION.md (c))। এই প্যাচের তিনটে আইটেমই কোডে লেখা, কিন্তু `:p1`/`:p3`/`:p5`-তে Task পেজ কনটেন্টসহ রেন্ডার না হওয়া পর্যন্ত "ঠিক হয়েছে" বলা যাবে না।
- **এই ডক-সেকশনটা ডক লেখার ওয়ার্কার লিখেছে** — প্যাচে কোড বদল আছে (নিচে "কী বদলানো হয়েছে" দেখুন); এই লাইনটা শুধু বলছে ডক-লেখক নিজে কোড ছোঁয়নি, আর কোড-সাইড যাচাই (ব্রেস ব্যালান্স, কল-সাইট সিগনেচার) কোড-ওয়ার্কার/অডিটর করেছে।
- **vivo PEM কোডে ঠিক করা যায় না** — এই প্যাচের কোনো ফিক্স PEM force-stop থামায় না (NOT_DONE.md দেখুন)।
- **Service0-বনাম-Service8/9 প্রশ্নের উত্তর এখনো অপ্রমাণিত** — ফিক্সটা ওই উত্তরের ওপর নির্ভর করে না (নিচে দেখুন), কিন্তু উত্তরটা নিজে এখনো খোলা (NOT_DONE.md)।

## কেন — প্রমাণিত তথ্য (Diagnostics #26, 2026-12-09 — নতুন করে তদন্ত করা হয়নি)
- **একই রানে দুই বিপরীত ফল:** Service0-র ক্লাস renderer stub-এ (`:p1`, ChildProcessService created) লোড হয়েছে, আর Service8/9 একই রানে CNFE করেছে — `DexPathList = WebView base.apk only`। অর্থাৎ base.apk-শুধু পথে Service0 লোড হয়, Service8/9 হয় না।
- **parsed-vs-synthetic পার্থক্য খণ্ডন-প্রমাণিত:** `createService` আসল parsed আর synthetic entry-র জন্য একই classloader ব্যবহার করে — তাই parsed-vs-synthetic পার্থক্য দিয়ে CNFE ব্যাখ্যা করা যায় না, আর parsed entry-র structure কপি করলেও ফিক্স হবে না।
- **Chromium ক্লাসগুলো Trichrome library APK-তে থাকে** — আলাদা প্যাকেজ (`com.google.android.trichrome_library` + beta/dev/canary)। Framework ওই APK-কে renderer-এর classloader পথে তোলে না — #26-র CNFE-ই তার প্রমাণ।
- **Patch 102 guest diagnostic কখনো ফায়ার করেনি:** `Patch102 BindService: renderer resolver state: X/40` লাইন #24/#25/#26-তে ০ বার — যদিও bind stub পর্যন্ত পৌঁছেছে। অর্থাৎ bind পথ IActivityManagerProxy হুকটাকে bypass করে।
- **State ফাইল export-এ দেখা যেত না:** `webview-renderer-state.txt` লেখা হতো, কিন্তু export-এ তার কোনো সেকশন ছিল না, আর diary-তেও লাইন আসত না — তাই `:black` start না ধরলে repair-এর অবস্থা দেখা যেত না।

## কী বদলানো হয়েছে — ১: Trichrome dex injection (CORE)
- `Bcore/.../utils/WebViewTrichromeDex.java` (NEW) + `Bcore/.../app/BActivityThread.java` (call site, `handleBindApplication`-এ):
  - `handleBindApplication`-এ, package context তৈরি হওয়ার পর আর কোনো app code চলার আগে, **শুধু WebView প্যাকেজের জন্য**, Trichrome APK-র dex element-গুলো package classloader-এর `dexElements`-এর সামনে prepend করা হয় (HotfixManager প্যাটার্ন) — ৪০টা renderer service-ই তখন একই classloader দিয়ে লোড হতে পারে, Service0 কেন একা লোড হয়েছিল তার উত্তরের ওপর নির্ভর না করে।
  - **Fail-open:** যেকোনো ব্যর্থতায় লগ লিখে bind আগের মতোই চলে — injection ফেল করলে আচরণ একদম আগের মতো থাকে।
  - **Native lib পথ ছোঁয়া হয়নি** — native load `:p1` success case-এ আগেই প্রমাণিতভাবে কাজ করে।
  - প্রমাণের লাইন: `Patch103 trichrome dex injected: <apk path>` (logcat)।

## কী বদলানো হয়েছে — ২: আসল bind পথে resolver probe
- `Bcore/.../app/dispatcher/AppServiceDispatcher.java` — `onBind`-এ এখন renderer bind-এর সময় `:black` resolver-কে একবার per stub process probe করা হয় — আগের IActivityManagerProxy হুকের ৪০টা `getServiceInfo` কল (আগের AIDL দিয়েই), service তৈরি হওয়ার **আগে**, একই prefix/format (`Patch102 BindService: renderer resolver state: X/40 (missing=...)`)।
  - আর প্রতি renderer bind-এ একটা outcome লাইন, প্রতিটা `onBind` exit-এ: `renderer bind <name> created=<true/false> binder=<null/non-null>`।
  - পুরনো proxy-hook লাইন অক্ষত থাকে (অন্য পথে ফায়ার করতে পারে)।
  - Probe diagnostic-only — সম্পূর্ণ exception-guarded; ফেল করলে bind-এর আচরণ আগের মতোই।

## কী বদলানো হয়েছে — ৩: state ফাইলের diary লাইন + export সেকশন
- `Bcore/.../core/system/pm/BPackageManagerService.java` — `writeWebViewRendererStateFile()` এখন ফাইল লেখার সঙ্গে সঙ্গে AppLogger diary-তেও (`diagnostics/clonelab-diagnostics.log`, একই filesDir) এক লাইন append করে (`Patch102 webview renderer state:` লাইন)।
- `LogsActivity.kt` (`exportLogs`) — Diagnostics export-এ নতুন `=== WEBVIEW RENDERER STATE ===` সেকশন, `webview-renderer-state.txt` পড়ে; ফাইল না থাকলে "not written yet..." লেখে, কখনো crash করে না।

## ছোঁয়া হয়নি — no-change (ইচ্ছাকৃত)
- `fixJar()`-এ sharedLibraryFiles overwrite — তদন্ত করে ইচ্ছাকৃতভাবে বদলানো হয়নি: renderer loader আসল host record থেকে IPackageManagerProxy WebView exemption দিয়ে বানানো হয়, আর framework তবু Trichrome-কে পথে তোলে না (#26 CNFE-ই প্রমাণ)। Trichrome injection কখনো অপ্রয়োজনীয় প্রমাণিত হলে fixJar-ই আবার দেখার জায়গা (NOT_DONE.md)।
- P100–P102-র NON-STUB গার্ড, bind/unbind লজিক, synthetic registration, RockerView/JobService গার্ড — ছোঁয়া হয়নি; এই প্যাচে শুধু additive onBind লগিং আর WebView-প্যাকেজ-শুধু dex injection যোগ হয়েছে।
- Layer 2 (`resetLibraryProcessType`) — ছোঁয়া হয়নি; প্রমাণ আসতে হবে resolver repair-এর পর আসল Task-page load থেকে।
- vcam ফাইল — ছোঁয়া হয়নি; আলাদা অ্যাপ।

## যাচাই (এই VM-এ যা করা হয়েছে — কম্পাইল নয়, ডক-ওয়ার্কার)
- এই ওয়ার্কার শুধু ৩টা ডক ফাইল বদলেছে (CHANGES_BN.md, NOT_DONE.md, REGRESSION.md) — কোনো কোড ফাইল ছোঁয়া হয়নি, কোনো zip বানানো হয়নি।
- আগের সব সেকশন (Patch 102, 101, 100, …) verbatim সংরক্ষিত — কোনো পুরনো লাইন rewrite/condense/delete করা হয়নি।
- কোড-সাইড যাচাই (নতুন ফাইলের ব্রেস/প্যারেন ব্যালান্স, `WebViewTrichromeDex` কল-সাইট সিগনেচার, `onBind` probe-র AIDL কল, `writeWebViewRendererStateFile`-এর diary append, export সেকশনের null-সেফটি) — কোড-ওয়ার্কার/অডিটরের দায়িত্ব; এই ডকে দাবি করা হয়নি।

## ফোন-টেস্ট চেকলিস্ট (Patch 103-র প্রমাণ — কী খুঁজতে হবে)
- বিল্ড: **extract-triggered** Actions run সবুজ হতে হবে (upload-triggered run কখনো নয়); reinstall-এর পর "Photos and videos" permission আবার দিতে হবে; mylog CloneLab খোলার **আগে** চালু করতে হবে।
- **Trichrome injection কাজ করেছে — এই লাইনগুলোই প্রমাণ:**
  - logcat-এ `Patch103 trichrome dex injected: <apk path>`;
  - `:p3`/`:p4`-তে Service8/9 CNFE ছাড়া লোড হওয়া (0 `Didn't find class "org.chromium.content.app.SandboxedProcessService8/9"`)।
- **আসল bind পথের probe:**
  - প্রথম renderer bind-এ stub process-এ `Patch102 BindService: renderer resolver state: 40/40 (missing=none)`;
  - প্রতি bind-এ একটা `renderer bind <name> created=... binder=...` outcome লাইন।
- **Diary + export:**
  - Export-এর App Log সেকশনে `Patch102 webview renderer state:` লাইন;
  - Export-এ `=== WEBVIEW RENDERER STATE ===` সেকশন (`resolver=40/40` সহ)।
- **Task/Credit সাফল্যের প্রমাণ (REGRESSION.md (c)/(d)):** `:p1`/`:p3`/`:p5` যেকোনো slot-এ Task চাপ → AMS non-0 + loadUrl `#/task` + getaddrinfo → `web.matchu.app` ফেচ + পেজ JS চলা + 0 `Failed to establish the service connection`। এটাই Patch 103-র আসল প্রমাণ — injection/probe লাইন একা "ঠিক হয়েছে" নয়।

# Patch 102 — synthetic renderer registration: parser-level gap-এর আসল ফিক্স (2026-12-09)

## সৎ সীমা — প্রথমেই পড়ুন
- **এই VM-এ কম্পাইল করা হয়নি** — JDK/SDK/NDK নেই। আসল প্রমাণ ফোনের সবুজ extract-triggered বিল্ড + লগ।
- **Task/Credit এই প্যাচে ফোনে প্রমাণ হয়নি** — synthetic registration কোডে লেখা, কিন্তু `:p1`/`:p3`/`:p5`-তে Task পেজ কনটেন্টসহ রেন্ডার না হওয়া পর্যন্ত "ঠিক হয়েছে" বলা যাবে না (REGRESSION.md (c)/(d))। তবে একটা জিনিস #22-তে আগেই প্রমাণিত: `:p0`-তে (Service0, যেটা resolver-এ আছে) Task আর Credit প্রথমবারের মতো রেন্ডার হয়েছে — WebView পথটা কাজ করে যখন renderer service resolve হয়।
- **vivo PEM কোডে ঠিক করা যায় না** — এই প্যাচের কোনো ফিক্স PEM force-stop থামায় না (NOT_DONE.md দেখুন)।
- **item 6 (ActiveServices fail-open → null) ইচ্ছাকৃতভাবে করা হয়নি** — কারণসহ নিচে (সিদ্ধান্ত সেকশন)।
- **ProxyService$P2 ANR-এর ফিক্স নেই** — কারণ অজানা, traces.txt ছাড়া নিরাপদ ফিক্স সম্ভব নয় (NOT_DONE.md)।
- **vcam DiagnosticLog SIGSEGV এই প্যাচে নেই** — vcam-সাইড ফিক্স, CloneLab প্যাচের আওতার বাইরে (NOT_DONE.md)।

## কেন — প্রমাণিত তথ্য (Diagnostics #22 + mylog #7, নতুন করে তদন্ত করা হয়নি)
- **Parser-level gap প্রমাণিত:** mylog A L27948 `Patch101 webview services: pkg.services=15 parcel: Service0=true Service4=false Service5=false resolver: Service0=true Service4=false Service5=false`; L27949 `map STILL incomplete after a forced re-parse ... re-parsing again cannot fix a parser-level gap`। Framework parser এই ডিভাইসে WebView APK-র মাত্র 15টা service ফেরত দেয়; forced re-parse আগেই চেষ্টা করা হয়েছে, ফেল করেছে; one-shot marker পথ এটা ঠিক করতে পারে না।
- **Bind failure চারটা slot/process-এ প্রমাণিত:** Mako `:p1` → Service4/5, Mako `:p5` → 20/21, Mako `:p3` → 12/13, vcam `:p1` → 4/5।
- **Task/Credit প্রথমবার রেন্ডার হয়েছে — slot `:p0`-তে (Service0, যেটা resolver-এ আছে):** Task 15:07:08.953 → পেজ JS চলেছে 15:07:09.691; Credit (`#/user-income-diamond`) 15:07:21.726 → JS 15:07:21.861; slot `:p0` pid 28733; পেজ JS executed + Mako API কল (`getAppUser`, `app/task/v2/list`, `app/sign/list`, `app/mine/vip`, `app/mine/income`)। এটাই প্রমাণ করে WebView পথ কাজ করে যখন renderer service resolve হয় — আর `:p0` ছাড়া অন্য slot-এ bind ফেল করাই spin-এর কারণ।
- **Spin মেকানিজম (mylog #5 + P101 কোড থেকে প্রমাণিত):** tap → loadUrl → Patch92 strip + remap → Patch101 NON-STUB check → Patch100 fail-closed return 0 → `E/cr_ChildProcessConn: Failed to establish the service connection.` — সেই মুহূর্ত থেকে লোড মৃত: zero retry, zero fallback, zero renderer start, zero DNS (`web.matchu.app`), zero page callback, zero timeout, zero crash।
- **JobService NPE (#21, Diary 4550–4562):** `NullPointerException: Attempt to read from field 'android.content.pm.ServiceInfo top.niunaijun.blackbox.entity.JobRecord.mServiceInfo' on a null object reference` — `AppJobServiceDispatcher.getJobService(AppJobServiceDispatcher.java:94)`, via onStartJob:32 → ProxyJobService.onStartJob:23। #22-তে 0 hit — তবু খোলা ছিল।
- **RockerView NPE (#22):** `NullPointerException: Attempt to invoke virtual method 'void android.graphics.Canvas.drawColor(int, android.graphics.PorterDuff$Mode)' on a null object reference` — `RockerView.run(RockerView.java:294)`, #22-তে 5 distinct + mylog B-তে 8 event, caught/non-fatal, `SurfaceHolder: Surface has already been released` IllegalStateException-এর সঙ্গে জোড়া — draw thread pause/stop-এর পরেও আঁকতে থাকে।
- **ProxyService$P2 background ANR (#22, mylog L23941):** `am_anr [0,31453,com.clonelab.app:p2,...,executing service com.clonelab.app/top.niunaijun.blackbox.proxy.ProxyService$P2, waited 32004ms]` + `am_kill ... bg anr` — প্রথম ProxyService ANR। ফিক্স নেই (নিচে NOT_DONE দেখুন)।

## কী বদলানো হয়েছে — ১: synthetic registration (CORE)
- `Bcore/.../core/system/pm/BPackageManagerService.java` — **checkWebViewRendererServices() full-pool rewrite (0–39):**
  - P101-র শুধু 0/4/5 probe সরানো হয়েছে — প্রমাণিত blind spot (0/4/5 আছে কিন্তু 12/13/20/21 নেই এমন parcel/resolver নীরবে পাস করত)। এখন 40টা index-ই probe হয়; `Patch101 webview services:` লগ লাইনের prefix আগের মতোই (ফোন যাচাই comparable থাকে), এখন `parcel: X/40 (missing=...) resolver: Y/40 (missing=...)` আকারে।
  - Parcel incomplete হলে **delete করার আগে in-memory parser diagnostic** (`diagnoseWebViewParser()`) — `parserApk(sourceDir)` দিয়ে APK আবার parse করে parsed service count + কোন `SandboxedProcessService` index পাওয়া গেল, তা লগ করে (`Patch102 webview parser: parsed services=... renderer indices=[...]`)। In-memory parse-ও incomplete হলে parser-level gap **confirmed** — delete+reinstall skip করা হয়, marker লেখা হয় না, সরাসরি synthetic registration-এ যাওয়া হয়। In-memory parse complete হলে (parcel আসলেই stale) আগের P101 forced re-parse পথ (delete + marker one-shot) চলে।
  - Parcel complete কিন্তু resolver incomplete হলে আগের মতো re-populate (removeAll+addAll); তারপরেও incomplete থাকলে বাকিগুলো synthetically register হয়।
  - **`registerSyntheticRendererServices()` (CORE):** resolver-এ missing প্রতিটা index 0–39-এর জন্য synthetic `BPackage.Service` বানানো হয় — নাম `org.chromium.content.app.SandboxedProcessService<N>`, processName parsed template-এর নিজের processName থেকে trailing number বদলে (`:sandboxed_process0` বা expanded `com.google.android.webview:sandboxed_process0` — যেটাই এই ডিভাইসে parser দিয়েছে, Service0-র working bind দিয়ে প্রমাণিত form; অনুমান নয়), বাকি সব ফিল্ড parsed template service-র `ServiceInfo` clone (exported, enabled, permission, flags, applicationInfo)। কোনো parsed renderer না থাকলে minimal `ServiceInfo` (package ApplicationInfo থেকে, exported=false, process `:sandboxed_process<N>`)।
  - **CRITICAL placement — দুটো নিয়মই মানা হয়েছে:** (1) synthetic entry resolver-এ যায় (`ComponentResolver.addService`) **আর** `ps.pkg.services`-এ append হয় — তাই পরের removeAllComponents + addAllComponents-এও সেটা আবার add হয়; (2) registration চলে `systemReady()`-র শেষে (re-add লুপের পরে) **আর** `BlackBoxSystem.startup()`-এ install-এর পরেও (`ensureWebViewRendererServices()`) — fresh parse-ও ভাঙা থাকলে একই startup-এ repair হয়। **Unconditional** — one-shot marker-এর ওপর নির্ভর করে না। Idempotent — শুধু এখন missing index-গুলোই add হয়।
  - **Thread-safety:** `ps.pkg.services`-এ append `synchronized (mPackages)`-এর ভেতরে — install/uninstall/query পথ যে লক ধরে ওই list iterate করে, সেই লকই; দুটো লক sequential-ভাবে নেওয়া হয় (append-এর `synchronized (mPackages)` ব্লক বন্ধ হওয়ার পর `addService`, যেটা ভেতরে resolver mLock নেয়) — install পথের মতোই sequential, আর কোনো পথই resolver mLock ধরে `mPackages` নেয় না (কোনো reversal নেই)। [Patch 102 repair (auditor N6): আগের "lock order mPackages → resolver mLock, install পথের মতোই" বাক্যটা imprecise ছিল — install পথ লক দুটো nested নয়, sequential-ভাবে নেয়।]
  - **`writeWebViewRendererStateFile()`:** ফলাফল `diagnostics/webview-renderer-state.txt`-এ লেখা হয় (status `ok` / `synthetic` / `reparse` + resolver X/40 + missing list) — export-এ দেখা যায়, `:black` start ধরা লাগে না। Best effort — লেখা ফেল করলে startup ভাঙে না।
  - `webViewApkFingerprint()` এখন `webViewApkSourceDir()` হেল্পার ব্যবহার করে (আচরণ একই) — diagnostic আর fingerprint একই sourceDir লজিক শেয়ার করে।
  - P101-র `forceWebViewReparse()` + marker one-shot + `STILL incomplete` লাইন অক্ষত — শুধু তখনই চলে যখন in-memory parse complete (parcel আসলেই stale)।
- `Bcore/.../core/system/pm/BPackage.java` — synthetic ctor: `Component`-এ protected no-arg ctor + `Service(BPackage owner, ServiceInfo info)` — owner + info + className (= info.name) + metaData সেট করে, intents খালি থাকে (renderer service explicit component-এ bind হয়, intent filter-এ নয়)। `getComponentName()` (owner.packageName + className) তাই resolver key ঠিক দেয়; owner-র mExtras BPackageSettings বলে resolver-র `newResult` পথ `generateServiceInfo` চালাতে পারে।
- `Bcore/.../core/system/pm/ComponentResolver.java` — নতুন `addService(BPackage.Service)` (package-private): mLock-এর ভেতরে `mServices.addService(s)` — `ServiceIntentResolver.addService` package-private বলে dedicated entry point এখানেই, `BPackageManagerService` থেকে reach করা হয়নি। `addServicesLocked`-এর `fixProcessName` ধাপ এখানে লাগে না — non-null processName-এ সেটা no-op, আর builder final value সেট করেই দেয়।
- `Bcore/.../core/system/BlackBoxSystem.java` — `startup()`-এ pre-install লুপের পর `BPackageManagerService.get().ensureWebViewRendererServices()` — systemReady() install-এর আগে চলে বলে তখন missing/stale রেকর্ড repair করা যায়নি; install-এর পর আবার check করে একই startup-এ post-repair state লগ + state ফাইল লেখা হয়।

## কী বদলানো হয়েছে — ৫: guest-visible diagnostic
- `Bcore/.../fake/service/IActivityManagerProxy.java` — `BindService` hook-এ renderer bind-এর সময় `logRendererResolverStateOnce(userId)` — প্রতি process-এ একবার, প্রথম renderer bind-এ: `Patch102 BindService: renderer resolver state: X/40 (missing=...)` (Log.d, `ActivityManagerStub` ট্যাগ)। এই hook guest process-এ চলে (mylog #5/#7-তে Mako `:p0` pid 28733 আর vcam pid 31356-এর Patch100 BindService লাইনই প্রমাণ) — তাই app চলাকালীন নেওয়া mylog-ই synthetic registration-এর প্রমাণ দেয়, `:black` start ধরা লাগে না। 40টা `getServiceInfo` কল (প্রতিটা :black-এ binder IPC), শুধু প্রথম renderer bind-এ; try/catch-এ মোড়া — ফেল করলে bind-এর আচরণ একদম আগের মতোই থাকে।

## কী বদলানো হয়েছে — ৭: JobService NPE guard
- `Bcore/.../app/dispatcher/AppJobServiceDispatcher.java` — `getJobService()`-এ `queryJobRecord()`-র ফলাফল null-check: `record == null || record.mServiceInfo == null` হলে null ফেরত। `BJobManagerService.queryJobRecord` plain `mJobRecords.get` (map miss → null), আর `BJobManager.queryJobRecord` RemoteException-এও null ফেরে — তাই job কখনো schedule না হলে record null-ই আসে, আর পুরনো কোড `record.mServiceInfo` dereference করে NPE করত। দুই caller-ই (`onStartJob` L32, `onStopJob`) ফলাফল null-check করে false ফেরে — null ফেরত upstream-এ NPE করতে পারে না। লগ একবারই (static guard): `Slog.w` + `HookAudit.recordPine` — `BActivityThread.createJobService`-এর failed-create প্যাটার্নেরই জোড়া। নতুন import দুটো: `top.niunaijun.blackbox.app.HookAudit`, `top.niunaijun.blackbox.utils.Slog`।

## কী বদলানো হয়েছে — ৮: RockerView null-Canvas guard
- `app/.../widget/RockerView.java` — `run()`-এ: প্রতি iteration-এ `canvas = null` reset (failed `lockCanvas()`-এর পর আগের iteration-এর already-posted canvas finally-তে double-unlock হতো); `lockCanvas()`-র পর null-check — null হলে draw skip করে পরের cycle-এ আবার চেষ্টা (surface destroyed হলে, বা দুটো draw thread race করলে, `lockCanvas()` throw না করে null ফেরে — এটাই #22-র `RockerView.java:294` NPE)। `surfaceCreated()`-এ: flag reset "visible থাকলেই draw" (onVisibilityChanged-এর নিয়ম), আর নতুন thread শুধু তখনই যখন আগেরটা মৃত — rapid destroy/create-এ দুটো draw thread এক SurfaceHolder-এ race করত (NPE-র একটা উৎস); পুরনো thread বেঁচে থাকলে সেটাই reuse হয় (holder একই object, নতুন surface-এ re-attach হয়)। `surfaceDestroyed()`-এ: flag false + দুই thread-কেই interrupt — sleep (30 ms draw / 300 ms callback) শেষ হওয়ার আগেই thread বেরিয়ে যায়, released surface-এ আর draw করে না; interrupt-এ `InterruptedException` নীরবে ধরা হয় (error নয়, break)।

## সিদ্ধান্ত — ৬: ActiveServices fail-open → null করা হয়নি (ইচ্ছাকৃত, কারণসহ)
- `ActiveServices.bindService` resolution ফেল করলে input intent ফেরত দেয় (L114–121)। null ফেরত দিলে hook fail-closed return 0 করত (L563–565-র fall-through) — renderer bind-এর ক্ষেত্রে P101 guard ইতিমধ্যে ঠিক সেই outcome দেয় (NON-STUB → return 0, AMS ডাকা হয় না), তাই renderer-এর জন্য null-change কোনো নতুন protection দিত না।
- কিন্তু fail-open **load-bearing**: `resolveInfo == null` + `isOpenPackage(target) == true` হলে hook আসল AMS-এ original intent পাঠিয়ে host pass-through bind করে (যেমন package "android"-এর service, Gboard, camera — `AppSystemEnv.sSystemPackages`-এর open package-গুলো)। null ফেরত দিলে ওই pass-through bind-গুলো ভেঙে যেত (return 0) — renderer সমস্যার বাইরে অনেক বড় behaviour change।
- তাই **কোনো বদল নয়** — P101 guard-ই renderer fail-closed করে, আর non-renderer open-package fail-open ইচ্ছাকৃত pass-through, বাগ নয়। এই সিদ্ধান্ত NOT_DONE.md-তেও লেখা আছে।

## ছোঁয়া হয়নি — ৯: no-change (ইচ্ছাকৃত)
- Layer 2 (`resetLibraryProcessType`, AppServiceDispatcher) — কখনো চলেনি; প্রমাণ আসতে হবে resolver repair-এর পর আসল Task-page load থেকে। ছোঁয়া হয়নি।
- `WebViewRendererSlots` remap — সঠিক বলে খণ্ডন-প্রমাণিত (slot = bpid % 10, mapped = slot*4+index; `:p5` → 20/21 mylog-এর সংখ্যার সঙ্গে মেলে)। ছোঁয়া হয়নি।
- Parcel read/write কোড — field-by-field faithful বলে যাচাইকৃত। ছোঁয়া হয়নি।
- Parser-এ কোনো `externalService` carve-out নেই — খুঁজে পাওয়া যায়নি, বানানো হয়নি।
- `PackageParserCompat` (Marshmallow-era reflection mirror) — parser-level gap-এর উৎস সন্দেহভাজন, কিন্তু parser নিজে ঠিক করার চেষ্টা করা হয়নি (synthetic registration-ই ফিক্স)।

## যাচাই (এই VM-এ যা করা হয়েছে — কম্পাইল নয়)
- ৭টা ফাইলের ডিফ: `BPackage.java`, `ComponentResolver.java`, `BPackageManagerService.java`, `BlackBoxSystem.java`, `IActivityManagerProxy.java`, `AppJobServiceDispatcher.java`, `RockerView.java` + ৩টা ডক। নতুন ফাইল ০টা।
- **Repair (auditor, 2026-12-09 — ৬টা actionable non-blocker; N4/N7 ইচ্ছাকৃতভাবে ছোঁয়া হয়নি):** (N1) per-file লাইন সংখ্যা — নিচের টেবিল (P101 baseline-এর সঙ্গে diff, `diff`-এ যাচাইকৃত; `BPackage.java` **+28/−0**, `ComponentResolver.java` **+16/−0** — আগের রিপোর্টের ভুল সংখ্যা docs-এ কোথাও ছিল না, তাই টেবিলেই সঠিক সংখ্যা লেখা হলো); (N2) `RockerView.surfaceCreated()`-এ পুরনো thread-এর bounded join (150 ms) `isAlive()` চেকের আগে — alive-but-exiting thread-এ আর নতুন thread না-শুরুর race বন্ধ, main thread-এ indefinite block নেই; (N3) `AppJobServiceDispatcher.sNullJobRecordLogged` এখন `volatile`; (N5) "parcel is complete but the resolver is missing services" লাইনের prefix `Patch102` → `Patch101` ফেরত — `Patch101 webview services` BPackageManagerService-এ আবার **১০ বার**; (N6) `registerSyntheticRendererServices`-এর lock-order কমেন্ট ঠিক করা হয়েছে (install পথ sequential, nested নয় — উপরের Thread-safety বাক্যও সেই অনুযায়ী ঠিক করা); (N8) `systemReady()` আর `ensureWebViewRendererServices()`-এ `checkWebViewRendererServices()` কল `try/catch (Throwable)`-এ মোড়া — ফেল করলে `Slog.e` (Patch102 prefix) লগ করে startup চলতে থাকে; `BlackBoxSystem.startup()`-এর পথ `ensure...()`-এর ভেতরেই গার্ড করা, তাই BlackBoxSystem.java-তে বদল লাগেনি। N4 (guest diagnostic-এর 40 IPC, একবার per process) আর N7 (fallback processName form) — কোনো বদল নয়।
- **Repair-পর per-file লাইন সংখ্যা (P101 baseline-এর সঙ্গে diff):**
| ফাইল | যোগ (+) | বাদ (−) |
|---|---|---:|
| Bcore/src/main/java/top/niunaijun/blackbox/core/system/pm/BPackage.java | 28 | 0 |
| Bcore/src/main/java/top/niunaijun/blackbox/core/system/pm/ComponentResolver.java | 16 | 0 |
| Bcore/src/main/java/top/niunaijun/blackbox/core/system/pm/BPackageManagerService.java | 435 | 48 |
| Bcore/src/main/java/top/niunaijun/blackbox/core/system/BlackBoxSystem.java | 10 | 0 |
| Bcore/src/main/java/top/niunaijun/blackbox/fake/service/IActivityManagerProxy.java | 57 | 0 |
| Bcore/src/main/java/top/niunaijun/blackbox/app/dispatcher/AppJobServiceDispatcher.java | 46 | 0 |
| app/src/main/java/com/clonelab/app/widget/RockerView.java | 111 | 15 |
| CHANGES_BN.md | 90 | 0 |
| NOT_DONE.md | 25 | 0 |
| REGRESSION.md | 29 | 0 |
- ব্রেস/প্যারেন/ব্র্যাকেট ব্যালান্স (string/comment বাদ দিয়ে গোনা): ৭/৭ ঠিক।
- P89–P101 মার্কার অক্ষত — কোনো patch-এর মার্কার সংখ্যা কমেনি, grep-এ যাচাই। `Patch101 webview services` BPackageManagerService-এ ৯ বার, NON-STUB গার্ড + `forceWebViewReparse` + `STILL incomplete` লাইন অক্ষত।
- strings.xml ছোঁয়া হয়নি — তবু পুরো tree-র ৪টা strings.xml-এ apostrophe স্ক্যান করা হয়েছে (unescaped ০টা, backslash গুনে; ফলাফল NOT_DONE.md-তে)।
- কোনো `.kt` ফাইল বদলানো হয়নি (Kotlin ≤1.4 স্ক্যান লাগেনি)।
- কল-সাইট সিগনেচার যাচাই (P99-fix1 শিক্ষা — হাতে মেলানো, parameter by parameter): NOT_DONE.md-র কল-সাইট তালিকা দেখুন।
- zip থেকে যাচাই: size + SHA-256 + `unzip -t` CRC OK + ফাইল সংখ্যা + root path (কোনো `Clonelab-main/` prefix নেই) + 0 `.apk` — NOT_DONE.md দেখুন।

## ফোন-টেস্ট চেকলিস্ট (Patch 102-র প্রমাণ — কী খুঁজতে হবে)
- বিল্ড: **extract-triggered** Actions run সবুজ হতে হবে (upload-triggered run কখনো নয়); reinstall-এর পর "Photos and videos" permission আবার দিতে হবে; mylog CloneLab খোলার **আগে** চালু করতে হবে।
- **Synthetic registration কাজ করেছে — এই লাইনগুলোই প্রমাণ:**
  - `:black` start-এ (full logcat ধরলে): `Patch101 webview services: pkg.services=... parcel: X/40 (missing=...) resolver: Y/40 (missing=...)` — তারপর `Patch102 webview services: parser-level gap CONFIRMED ...` + `Patch102 webview services: registered N synthetic renderer services (indices: ...)` — আর পরের start-এ `resolver: 40/40 (missing=none)`।
  - `Patch102 webview parser: parsed services=15 renderer indices=[0]` — parser gap-এর confirmatory প্রমাণ (15টা service, শুধু index 0)।
  - **Guest-এ (mylog-এই যথেষ্ট, `:black` start লাগে না):** প্রথম renderer bind-এ `Patch102 BindService: renderer resolver state: 40/40 (missing=none)` — Mako বা vcam process-এ।
  - Export-এ `diagnostics/webview-renderer-state.txt`: `Patch102 webview renderer state: synthetic` (বা `ok`) + `resolver=40/40` + `resolver-missing=none`।
- **Task/Credit সাফল্যের প্রমাণ (REGRESSION.md (c)/(d)):** `:p1`/`:p3`/`:p5` যেকোনো slot-এ Task চাপ → `Patch100 BindService: AMS returned` non-0 + loadUrl `#/task` + getaddrinfo → `web.matchu.app` ফেচ + পেজ JS চলা + 0 `Failed to establish the service connection`। `:p0`-তে আগেই প্রমাণিত — এই প্যাচের প্রমাণ অন্য slot-এ হতে হবে।
- **JobService guard:** `Patch102 getJobService:` লাইন (একবার) + তারপর ওই jobId-তে আর NPE নয়; `onStartJob` false ফেরে, অ্যাপ বাঁচে।
- **RockerView guard:** RockerView খোলা/বন্ধ + rotate/pause-এ 0 `RockerView.java:294` NPE + 0 `Surface has already been released` লুপ।
- **Layer 2 প্রমাণ (resolver repair-এর পর):** Task-page load-এ `Patch101: LibraryProcessType already unset` বা `reset ... 3 -> 0` লাইন — এই প্যাচে Layer 2 বদলানো হয়নি, শুধু প্রমাণের শর্ত তৈরি হয়েছে।

# Patch 101 — comprehensive patch: WebView bind + :p0 মেমরি + :black রিস্টার্ট + SignInHub রায় (2026-12-09)

## সৎ সীমা — প্রথমেই পড়ুন
- **এই VM-এ কম্পাইল করা হয়নি** — JDK/SDK/NDK নেই। আসল প্রমাণ ফোনের সবুজ extract-triggered বিল্ড + লগ।
- **vivo PEM কোডে ঠিক করা যায় না** — এই প্যাচের কোনো ফিক্স PEM force-stop থামায় না (kill 3: idle 135 MB main, kill 4: foreground oom_adj 0 :p0)। Part 2 মেমরি শুধু PEM-এর ফ্রিকোয়েন্সি কমানোর mitigant, PEM-ফিক্স নয়। ফোন-সাইড whitelist যাচাই (NOT_DONE.md D1) ছাড়া লগইন সফল হবে না।
- **bind / Task / Credit ফোনে প্রমাণ হয়নি** — Fix 1+2 + onBind Layer 1+2 কোডে লেখা, কিন্তু Task পেজ কনটেন্টসহ রেন্ডার না হওয়া পর্যন্ত "ঠিক হয়েছে" বলা যাবে না (REGRESSION.md (c)/(d))।
- **SignInHub (Google Sign-In বোতাম) সত্যিই অসম্ভব** — কোনো কোড ফিক্স নেই, চেষ্টাও করা হয়নি (Part 4)। ক্লোনে email/password লগইন, বা আসল Mako অ্যাপে (ক্লোনের বাইরে) Google লগইন — এটাই নির্দেশ।
- **onBind Layer 2 best-effort** — reflective reset; ফোনে প্রমাণ না হলে Layer 1-ই ভরসা (নিচে দেখুন)।

## কেন — পাঁচটা তদন্তের সারাংশ (INVESTIGATIONS.md, আর নতুন করে তদন্ত করা হয়নি)
- **Part 1 (bind):** mylog #4-তে `:p1`-তে SandboxedProcessService4/5 bind-এ `AMS returned 0` + `cr_ChildProcessConn: Failed to establish the service connection`। গোড়ার কারণ: `ActiveServices.bindService` virtual resolution ফেল করলে INPUT intent-ই ফেরত দেয়, হুক সেটাকে stub ভেবে আসল AMS-এ পাঠায়, আর আসল AMS `externalService=true` সার্ভিসে plain bind প্রত্যাখ্যান করে (AOSP 16-তে SecurityException, এই vivo ROM-এ return 0)।
- **Part 2 (:p0 মেমরি):** `:p0` ~1 GiB balloon Mako-সাইড native (Flutter/Dart/NIM) — CloneLab-সাইড allocator-রা transient, বৃদ্ধির ~0.1–1%। তাই Part 2 mitigant মাত্র।
- **Part 3 (:black রিস্টার্ট):** 3rd pruner kill-এর পর 16 s AMS backoff window-এ vivo fast_freezer UID freeze করে pending restart callback বাতিল করে — `:black` ~165 s মৃত ছিল, main বেঁচে ছিল।
- **Part 4 (SignInHub):** NO_IMPL + SERVICE_INVALID — GMS fake-এর signature null; আসল GMS service/account/authenticator নেই; UID identity forge করা যায় না।
- **Part 5 (look-back):** P89–P100 সব ফ্লো আবার যাচাই — চেকলিস্ট নিচে।

## কী বদলানো হয়েছে — Part 1: WebView bind (B1)
- `Bcore/.../fake/service/IActivityManagerProxy.java` — **Fix 1 (stub check):** `BindService.hook`-এ `proxyIntent` পাওয়ার পর `method.invoke` করার আগে যাচাই — target `SandboxedProcessService*` আর proxyIntent host stub (host package) না হলে আসল AMS-এ ডাকা হয় না; distinct লগ (`Patch101 BindService: virtual bind returned NON-STUB intent ... real AMS NOT CALLED`) সহ fail-closed `return 0`-তে পড়ে। Scope ইচ্ছাকৃতভাবে সরু: শুধু renderer-service target-ই গার্ড পায়; আসল open-system-package pass-through (যেমন package "android") আগের মতোই চলে। P21 কমেন্টের ভুল বাক্যটা (`method.invoke` কখনো original intent নিয়ে চলে না) সংশোধন করা হয়েছে — Fix 1-ই সেটা renderer bind-এ সত্যি করে। আসল unblock Fix 2 (নিচে) — এই গার্ড শুধু invalid AMS কল থামায়। Sweep: `BindIsolatedService` / `BindServiceInstance` একই `hook()` শেয়ার করে, তাই ফিক্স দুটোতেই প্রযোজ্য; অন্য কোনো জায়গা virtual-bind ফলাফল আসল AMS-এ পাঠায় না।
- `Bcore/.../core/system/pm/BPackageManagerService.java` — **Fix 2 (map gap: diagnostic + forced re-parse):** `systemReady()`-তে নতুন `checkWebViewRendererServices()` — প্রতি `:black` start-এ এক লাইন Slog (`Patch101 webview services: pkg.services=... parcel: Service0/4/5=... resolver: Service0/4/5=...`, mylog-এ দেখা যায়)। Parcel-এ Service0/4/5 সব না থাকলে (প্রমাণিত stale-parcel আকৃতি) stored রেকর্ড + conf ফাইল মুছে দেওয়া হয়, যাতে একই startup-এ `installPreInstallPackagesForUser` APK আবার parse করে fresh রেকর্ড বানায়। One-shot per APK fingerprint (host sourceDir + lastModified, marker ফাইল `diagnostics/webview-renderer-reparse.marker`) — re-install-ও ভাঙা থাকলে প্রতি start-এ delete+reinstall চক্র হবে না, বদলে `STILL incomplete` লগ আসবে। Parcel ঠিক কিন্তু resolver-এ ঘাটতি থাকলে শুধু resolver আবার populate করা হয় (delete/reinstall নয়)।
- `Bcore/.../fake/hook/WebViewUserAgentHook.java` — **onBind collision Layer 1 (আসল ফিক্স):** `install()` step 1-এর `WebSettings.getDefaultUserAgent()` কল শুধু main guest process-এ (processName == packageName) চলে। এই কল provider-কে in-process browser হিসেবে initialise করে (LibraryProcessType 3) — আর `install()` চলে `handleBindApplication`-এ EVERY guest process-এ, `:p1` stub-সহ। তাই `:p1`-তে type 3 আগে বসে যেত, আর `SandboxedProcessService.onBind` type 4 বসাতে গিয়ে throw করত ("Trying to change the LibraryProcessType from 3 to 4", mylog #3 :p1 22:31:37.620) — P99 collision। `:p1`-এ warm-up বাদ গেলে provider সেখানে lazy initialise হয় (বা renderer stub-এ কখনোই নয় — ঠিক যেটা দরকার)। একমাত্র ক্ষতি: `:p0`-র বাইরে `getDefaultUserAgent` কলের "REAL" audit লেবেল (sRealDefaultUa null থাকে, FAKE ধরা হয়) আর early warm-up; fake UA-তে কোনো প্রভাব নেই।
- `Bcore/.../app/dispatcher/AppServiceDispatcher.java` — **onBind collision Layer 2 (best-effort, কখনো throw করে না):** `service.onBind(intent)`-এর আগে, শুধু WebView child service-এর জন্য, Chromium `LibraryLoader.sLibraryProcessType` static-কে reflective reset (3 → 0, PROCESS_UNSPECIFIED) করার চেষ্টা — তাহলে onBind-এর setter 4 বসাতে পারে। ক্লাস নাম obfuscate করা যায় না (native code নামে খোঁজে), কিন্তু private field নাম বিল্ডভেদে বদলাতে পারে — না পেলে শুধু লগ, onBind আগের মতোই চলে, P99 গার্ড এখনো collision-এর নাম ধরে। Bounded downside: এই চেষ্টা ছাড়া নিশ্চিত null binder; চেষ্টা সফল হলে নিশ্চিত ব্যর্থতা working binder হতে পারে। ফোন প্রমাণ: `Patch101: reset LibraryLoader.sLibraryProcessType 3 -> 0` লাইন + F1 bind লাইন + onServiceConnected + রেন্ডার হওয়া পেজ।

## কী বদলানো হয়েছে — Part 2: :p0 মেমরি (mitigant, PEM-ফিক্স নয়)
- `Bcore/.../blackbox/BlackBoxCore.java` — **Pine debug gating (সিদ্ধান্ত নিচে):** `PineConfig.debug = true` (unconditional) → `LiveTrace.isEnabled(getContext())` — LiveTrace/diagnostics flag ফাইল (`filesDir/diagnostics/live-trace.enabled`, Diagnostics স্ক্রিনের toggle) অনুযায়ী। প্রতি প্রসেসে attach-এ একবার পড়া হয় — Pine লাইন পেতে LiveTrace চালু করে তারপর clone খুলতে হবে; আগে থেকে চলা clone পুরনো মান রাখে। `PineConfig.debuggable` ছোঁয়া হয়নি (native-side চেক, per-call লগ নয়)।
- `Bcore/pine-core/.../PineConfig.java` — `debug` ডিফল্ট `true` → `false` (attach-এর আগে Pine ব্যবহার quiet থাকে)।
- `Bcore/.../app/BActivityThread.java` — **P72 File hook:** দুই জায়গায় (File-method hook, `SQLiteDatabase.openDatabase(File, OpenParams)`) `file.getAbsolutePath()` → `file.isAbsolute() ? file.getPath() : file.getAbsolutePath()` — absolute path-এ allocation নেই, relative path-এ আগের আচরণ অপরিবর্তিত (`realPathFor` শুধু absolute fake-dir prefix মেলায়)। তৃতীয় জায়গা (~3209, `rewritePatch72SqliteStringArg`) String arg — `getAbsolutePath()` নেই, কিছু বদলায়নি।
- `Bcore/pine-core/.../Pine.java` — **`getCallbacks()` cache:** `HookRecord` এখন `MethodHook[]` snapshot cache করে, শুধু add/remove-এ rebuild হয়। Cached array কখনো escape/mutate করে না — একমাত্র caller `handleCall`, শুধু index/length পড়ে; তিনটে মেথডই একই monitor-এ synchronized।
- `Bcore/.../fake/service/libcore/OsStub.java` — **`sSeenSharedAccess` cap:** HookAudit-এর P95 precedent (`MAX_DEDUP_ENTRIES` 1000) অনুযায়ী 1000-entry clear cap — `:p0` hook পথের একমাত্র unbounded map বন্ধ।
- **করা হয়নি:** onTrimMemory dispatch (অপ্রমাণিত, নিজের ডিজাইন + ফোন টেস্ট লাগে — NOT_DONE দেখুন)। `:p0` kill/restart, force-stop, data clear — কখনোই নয়।

## Pine-debug gating সিদ্ধান্ত (কেন BuildConfig.DEBUG নয়, কেন Diagnostics অন্ধ হয় না)
- `BuildConfig.DEBUG` দিয়ে গেট করলে এই ফিক্স ইউজারের আসল বিল্ডে কাজ করত না — ইউজার Debug variant বিল্ড করে (`compileCloneLab64DebugKotlin`), সেখানে DEBUG true হতো।
- গেট বন্ধ করলে যা যায়: per-call Pine `handleCall` লাইন। যা থাকে (বদলি): Diagnostics আসলে যা পড়ে — bind লাইন, loadUrl, ONREQ/NEXT, MakoGate marker, HookHealth row — সব explicit Slog / HookAudit.recordPine / LiveTrace.record কলে লেখা, যারা `PineConfig.debug`-এর ওপর নির্ভর করে না (HookAudit/LiveTrace-এর নিজের flag-file চেক আছে)। তাই tracing বন্ধ থাকলেও ওই প্রমাণ-লাইনগুলো আসে; শুধু যেসব হুকে explicit recordPine নেই, তাদের per-call activity আর দেখা যায় না — সেটা noise, signal নয়।

## কী বদলানো হয়েছে — Part 3: DaemonService রিস্টার্ট (E1)
- `app/.../util/BlackWatchdog.kt` — **তিন স্তর:** (1) **DeathRecipient fast path** — activity-manager binder-এ `linkToDeath`; `binderDied()` মিলিসেকেন্ডে `restartDaemon()` ডাকে (vivo freezer-এর আগেই), তারপর 2 s-এ re-link চেষ্টা (tick-ও re-link করে)। (2) **Backstop** — 30 s tick এখন toast-only নয়: `:black` মৃত থাকলে প্রতি tick-এ `restartDaemon()` (একবার নয় — restart attempt ফেল করতে পারে, retry লাগে); toast একবারই থাকে। (3) `recheckNow()` public — foreground re-check। `stop()`-এ unlink। `restartDaemon()` = `startForegroundService(DaemonService)` (Oreo-র নিচে `startService`), try/catch-সহ, AppLogger লাইনসহ।
- `app/.../view/main/MainActivity.kt` — নতুন `onResume()` → `BlackWatchdog.recheckNow()` (foreground-এ ফিরলেই রিস্টার্ট চেষ্টা)।
- **সীমা (সৎ):** targetSdk 30, তাই Android 12 background-FGS-start নিষেধ (targetSdk 31+) প্রযোজ্য হওয়ার কথা নয় — কিন্তু vivo Android 16 ফোনে যাচাই করতেই হবে; `ForegroundServiceStartNotAllowedException` এলে লগে জোরে ফেলবে, tick/backstop foreground-এ ফিরে কাজ করবে, AMS পথ unfrozen থাকলে কাজ করবে। main নিজেই মৃত/frozen থাকলে in-app কোড কিছু করতে পারবে না — শুধু AMS পথ বা ইউজারের foreground। **DaemonService ALREADY IS foreground service (P95)** — "foreground service বানাও" বলে কিছু বদলানো হয়নি; foreground-ness চলমান service-কে রক্ষা করে, pending restart-কে নয়। pruner kill বা PEM থামায় না।

## কী বদলানো হয়েছে — Part 4: SignInHub — কোড ফিক্স নেই (F1)
- **রায়: GENUINELY IMPOSSIBLE — কোনো কোড ফিক্স নেই, চেষ্টাও করা হয়নি, fake-ও করা হয়নি।** প্রমাণ: `NO_IMPL` intent + `SERVICE_INVALID (9)` — GMS fake-এর signature null (`FakeSystemPackages` ইচ্ছাকৃতভাবে signature দেয় না); আসল GMS service bind করার মতো কিছু নেই (P100 fail-closed bind লাইন); clone-এ Google account 0, authenticator নেই (GMS install নয়); caller identity kernel UID দিয়ে ঠিক হয়, forge করা যায় না (AppSystemEnv কমেন্ট: "uid 决定，不可伪造")। Link 1-এর সরু ফিক্স (host signature জোড়া / GMS clone হিসেবে install) পরের লিংকেই ভাঙবে — এটা research project, Patch 101 ফিক্স নয়।
- **ইউজারের নির্দেশ:** ক্লোনে email/password লগইন (সেটাই এই প্যাচের বাকি অংশ ঠিক করছে), বা আসল Mako অ্যাপে (ক্লোনের বাইরে) Google লগইন। ক্লোনের ভেতরে Google লগইন কখনো কাজ করবে না।
- **আলাদা রাখা জরুরি:** এটা native Google Sign-In বোতামের ফ্লো। Gmail/WebView OAuth ফ্লো (REGRESSION.md (a) — `accounts.google.com` WebView-এ লোড) আলাদা ফ্লো — সেটা Part 1 bind ফিক্সের প্রার্থী, এখনো খোলা। দুটো গুলিয়ে লেখা যাবে না।

## Look-back চেকলিস্ট (Part 5) — P89–P100, Patch 101 অবস্থাসহ
- **A1 Password লগইন, vivo PEM-এ মৃত্যু — কোডে ঠিক করা যায় না।** ৪ kill, সব `stop com.clonelab.app due to stop by com.vivo.pem`। Patch 101: কোডে ঠিক করা যায় না (vivo system force-stop)। বাকি: ফোন-সাইড whitelist যাচাই (NOT_DONE.md D1)।
- **A2 Password "long spin" — কারণ অপ্রমাণিত, এখনো খোলা।** 23:xx attempt-গুলোর জন্য 0 ONREQ/NEXT/BUSINESS-STATUS/Dio/LOGINED। প্রমাণ লাগবে: attempt-এর ঠিক পরেই নেওয়া Diagnostics export, একই সেশনে (NOT_DONE.md দেখুন)।
- **A3 Email লগইন সাফল্য — একবার প্রমাণিত (pre-P100), P101-তে আবার প্রমাণ বাকি।** ফোন টেস্ট: সঠিক পাসওয়ার্ড → BUSINESS-STATUS 100038/800003 + LOGINED + 0 FATAL, PEM-কে অনুমতি দিলে অ্যাপ বেঁচে থাকে।
- **A4 Gmail/WebView OAuth — ফিক্স দাবি করা, ফোন প্রমাণ বাকি।** P100 F3 swallow 17:42:45-এ একবার ফায়ার করেছে (#18 L518 — মেকানিজম ফোন-প্রমাণিত), কিন্তু Gmail ফ্লো নিজে এখনো অপ্রমাণিত। প্রমাণ: Gmail → Next → `accounts.google.com` loadUrl + OAuth পেজ রেন্ডার + 0 `Service not registered`।
- **A5 P90 authenticator cache — এখনো UNPROVEN।** install half ফোন-প্রমাণিত (`P90 pre-install ok`, #18); account half কখনো টেস্ট হয়নি (`Accounts: 0` সব export-এ)। প্রমাণ: account-backed অ্যাপে clone-এ লগইন, তারপর সঠিক per-user accounts ফাইলে account দেখা।
- **A6 SignInHub instant-fail — Part 4 রায়: GENUINELY IMPOSSIBLE।** আর ফিক্সের প্রমাণ লাগবে না — সৎ বিবৃতিই deliverable।
- **B1 WebView child-service bind (AMS 0) — Part 1 টার্গেট, ফোন প্রমাণ বাকি।** প্রমাণ: AMS non-0 return / onServiceConnected + রেন্ডার হওয়া পেজ (B2)।
- **B2 Task tap — এখনো খোলা (পেজ-লোড)।** প্রমাণ: loadUrl `#/task` + getaddrinfo → `web.matchu.app` ফেচ + আসল রেন্ডার (ফাঁকা WebView বেঁচে থাকা প্রমাণ নয়)।
- **B3 Credit tap — এখনো খোলা।** কোনো লগে কখনো ধরাই পড়েনি; B2-র মতোই প্রমাণ লাগবে।
- **B4 Task/Credit spin, DNS — fixed (DNS অংশ), রেন্ডার প্রমাণ B2-তে।**
- **B5 P89/P90 pre-install + host-install crash — fixed, carry।** #13–#18-তে 0 MissingWebViewPackageException, 0 Fragment not attached।
- **B6 P91 ApkInfo NPE + PROFILE mislabel — fixed, carry।**
- **B7 P92 BIND_EXTERNAL_SERVICE — fixed, carry।** #13–#18-তে 0 লাইন।
- **B8 P93 NetworkCallback ক্লাস নাম — fixed, carry।**
- **B9 P94 DNS — fixed, carry।**
- **B10 P99 WebView 158 + LibraryProcessType গার্ড + LogcatTee — fixed (সীমাসহ: গার্ড ≠ bind ফিক্স)।** Tee কাজ করে (#18 diary-তে WITHOUT clean shutdown মার্কার)।
- **B11 Mako খোলা ধীর (renderer 4–14 s) — কারণ অপ্রমাণিত, এখনো খোলা।** কোনো assigned সোর্সে এই টাইমিং নেই; P89-র একমাত্র যাচাইকৃত ধীরতা 3rd process-এর আগের 8 s gap। ফিক্সের আগে timed open trace লাগবে।
- **C1 P97 MakoGate SIGSEGV — fixed, carry।** mylog #3/#4 + #13–#18-তে 0 tombstone/SIGSEGV; MakoGate 11/11 + 31/31।
- **C2 P96 `!/` split-APK + NPE গার্ড — fixed, carry।**
- **C3 P98 null-intent crash loop — fixed, carry (এখন post-fix অনুপস্থিতির প্রমাণসহ: #16/#17/#18 + mylog #3/#4-তে 0 recurrence)।**
- **C4 P99 renderer death → app kill — mitigation দাবি করা, Task-ফ্লো ফোন প্রমাণ বাকি।** Setup-phase মৃত্যুতে `onRenderProcessGone` লাইন আসতেই পারে না (REGRESSION.md নোট)।
- **C5 P99-fix1 compile fix — fixed, carry।**
- **C6 P100 double-unbind swallow — মেকানিজম ফোন-প্রমাণিত (17:42:45, #18 L518), Gmail-ফ্লো প্রমাণ বাকি (A4)।** AMS-null প্রশ্ন এখনো খোলা (NOT_DONE.md)।
- **C7 P95 :black গার্ড/Daemon — fixed, carry (watchdog firing অপ্রমাণিত ছিল — E2; Part 3 এখন restart যোগ করেছে, firing প্রমাণ ফোনে বাকি)।**
- **C8 Chamet/P87 — Patch 101 scope-এর বাইরে, parked।** P88 halted — re-offer নয়।
- **D1 vivo PEM (ফোন-সাইড) — কোডে ঠিক করা যায় না।** যাচাই ধাপ NOT_DONE.md-তে।
- **D2 :p0 ~1 GiB balloon — Part 2 টার্গেট (mitigant)।** প্রমাণ: post-Part-2 রানে am_pss-এ `:p0` PSS লগইন জুড়ে ~800 MB-এর অনেক নিচে থাকা। PEM-ফিক্স নয় (kill 3 প্রমাণ: 135 MB-তেও PEM মারে)।
- **D3 :p0 flat-but-dead — এখনো খোলা।** প্রমাণ A2-র মতোই।
- **E1 DaemonService 3rd restart — Part 3 টার্গেট, ফোন প্রমাণ বাকি।** প্রমাণ: 3rd pruner kill-এর পর ~16–20 s-এ `:black` am_proc_start (DaemonService), বা DeathRecipient লাইন।
- **E2 P95 Watchdog/MemorySampler firing — এখনো অপ্রমাণিত।** প্রমাণ: ভবিষ্যৎ export-এ WATCHDOG লাইন (Part 3-র restart লাইন এখন সেটাই দেবে)।
- **F1 Google SignInHub — Part 4: GENUINELY IMPOSSIBLE।**
- **G1 Crash লাইন হারানো — fixed, carry (LogcatTee)।** system_server লাইন শুধু adb/mylog দেয় — অ্যাপ পড়তে পারে না।
- **G2 Call-site signature discipline — standing rule, Patch 101-তেও মানা হয়েছে (তালিকা NOT_DONE.md-তে)।**
- **G3 Stale Diagnostics export — প্রক্রিয়াগত, এখনো খোলা।** নিয়ম: লগইন প্রমাণের export attempt-এর ঠিক পরেই, একই সেশনে নিতে হবে।
- **H1 vcam Fix 8 — আওতার বাইরে, ছোঁয়া হয়নি।** প্রমাণ শুধু ইউজারের আসল answered call।
- **H2 Patch 88 / Chamet — halted, ছোঁয়া হয়নি।**
- **H3 Patch 43 / Prompto — halted, ছোঁয়া হয়নি।**

## Part 5 সংশোধন (ডক বনাম লগ — লগ জিতেছে)
1. **P99 CHANGES-এর "no loadUrl log" ভুল ছিল:** mylog #3-তে Pine `WebView.loadUrl(String, Map)` হুক ফায়ার করেছে (L21083) আর Flutter Task URL action লগ করেছে (L19193)। সত্যিকারের অনুপস্থিতি: `web.matchu.app`-এর getaddrinfo, ফেচ, রেন্ডার। সংশোধন: "loadUrl CALLED (hook fired); no success/completion, no DNS fetch, no render।" P99 সিদ্ধান্ত (পেজ রেন্ডার হয়নি) বহাল।
2. **P100 "swallow did NOT fire" — সেশন qualifier লাগে:** mylog #4 window-এ (23:42–23:54) সত্যি (0 swallow, 49× registered=true)। কিন্তু swallow ফোনে একবার ফায়ার করেছে — #18 L518, 17:42:45, conn `WV.lw2@f829aec`। F3 মেকানিজম ফোন-প্রমাণিত; শুধু Gmail-ফ্লো প্রমাণ বাকি।
3. **":p0 850 → 1,031 MB in 16 s" (kill 2) UNVERIFIED:** PID 17189-এর কোনো am_pss লাইন নেই; একমাত্র kill-2 সাইজ প্রমাণ am_kill last field 781212। 932→994 MB (kill 1) আর 1,021→1,090 MB (kill 4) am_pss থেকে যাচাইকৃত।
4. **Diagnostics #18 MEMORY section session 2-তে stale:** `:p0=17189:228.5MB` 23:46:38–23:48:53 একইভাবে repeat; am_kill-এর সাথে মেলে না। kill-2 সাইজের জন্য MEMORY section cite করা যাবে না — am_kill/am_pss ব্যবহার করতে হবে।

## যা বদলানো হয়নি (P89–P100 মার্কার সব অক্ষত)
- P92 strip (flags `0x80000000` মাস্ক), WebViewRendererSlots remap, P95 Daemon/MemorySampler/Watchdog, P96 NPE গার্ড + `!/` fallback, P97 ৬৪ KiB হিপ + ৪ MiB স্ট্যাক + try/catch, P98 null-intent গার্ড, P99 WebViewClientWrapper + LogcatTee + WebView 158 হুক + LibraryProcessType গার্ড + fix1 `, null` (AppLogger.kt:111/113/122/140), P100 F1–F6 — সব ডিফে যাচাই করা হয়েছে। `isWebViewPackage`, `isChromiumInitCaller`, `Patch92 strip`, `patch94DnsServers`, `dhcp.dns2`, `NETWORK_CALLBACK_CLASS_NAME` — সব আছে।
- PEM, Patch 88/43/Prompto (halted), data backup/restore (user-cancelled), vcam (আলাদা অ্যাপ) — ছোঁয়া হয়নি।

## যাচাই (এই VM-এ যা করা হয়েছে)
- P100 tree-র snapshot (`/tmp/patch101-p100`, এডিটের আগে) + P100 zip-এর ৭ ফাইল tree-র সাথে byte-for-byte মিল — tree P100 level-এ আছে বলে প্রমাণিত। এডিটের পর diff: শুধু নিচের ফাইলগুলো বদলেছে (লাইন সংখ্যা যাচাই সেকশনে)।
- **Auditor repair (2026-12-09):** ৭টা item ফিক্স — (4) Fix 1 গার্ড এখন implicit intent-ও ধরে (`resolvesToWebViewRendererService`); (5) null fingerprint → stable `"unknown"` key, one-shot বহাল; (6) `forceWebViewReparse`-এ `getContext()` null হলে repair skip করে return; (7) BlackWatchdog লগ আসল branch-এর নাম লেখে; (1)/(3) NOT_DONE.md-র ফাইল count + getter লাইন রেফ ঠিক; (8) B11 — কোনো বদল নয় (auditor-নিশ্চিত)। নতুন ফাইল ০টা — ফাইল সংখ্যা ১৪-ই আছে।

### লাইন সংখ্যা যাচাই (P100 → P101 diff)

P100 tree (`/tmp/patch101-p100` snapshot) থেকে `diff -U0`-তে গোনা (`+++`/`---` হেডার বাদে) — ১৪টা ফাইলই নিচে, আর কিছু নয়।

| ফাইল | যোগ (+) | বাদ (−) |
|---|---|---|
| Bcore/pine-core/src/main/java/top/canyie/pine/Pine.java | 18 | 1 |
| Bcore/pine-core/src/main/java/top/canyie/pine/PineConfig.java | 5 | 1 |
| Bcore/src/main/java/top/niunaijun/blackbox/BlackBoxCore.java | 28 | 1 |
| Bcore/src/main/java/top/niunaijun/blackbox/app/BActivityThread.java | 14 | 2 |
| Bcore/src/main/java/top/niunaijun/blackbox/app/dispatcher/AppServiceDispatcher.java | 76 | 0 |
| Bcore/src/main/java/top/niunaijun/blackbox/core/system/pm/BPackageManagerService.java | 189 | 0 |
| Bcore/src/main/java/top/niunaijun/blackbox/fake/hook/WebViewUserAgentHook.java | 63 | 8 |
| Bcore/src/main/java/top/niunaijun/blackbox/fake/service/IActivityManagerProxy.java | 94 | 1 |
| Bcore/src/main/java/top/niunaijun/blackbox/fake/service/libcore/OsStub.java | 14 | 0 |
| CHANGES_BN.md | 126* | 0 |
| NOT_DONE.md | 31 | 0 |
| REGRESSION.md | 38 | 0 |
| app/src/main/java/com/clonelab/app/util/BlackWatchdog.kt | 177 | 14 |
| app/src/main/java/com/clonelab/app/view/main/MainActivity.kt | 11 | 0 |
| **মোট** | **884*** | **28** |

* CHANGES_BN.md-র row-এ এই টেবিলের নিজের লাইনগুলোও ধরা আছে (টেবিল যোগ করার পরের গণনা)।
- ব্রেস/প্যারেন/ব্র্যাকেট ব্যালান্স (স্ট্রিং/কমেন্ট বাদ দিয়ে): ছোঁয়া সব Java/Kotlin ফাইল — সব ঠিক (সংখ্যা নিচে)।
- Kotlin ≤1.4 স্ক্যান: ছোঁয়া `.kt` ফাইলে `lowercase()`/`sumOf` বা অন্য 1.5+ API নেই; strings.xml ছোঁয়া হয়নি।
- প্রতিটা নতুন/বদলানো কল-সাইটের আর্গুমেন্ট সংখ্যা callee সিগনেচারের সাথে হাতে মেলানো (P99-fix1 শিক্ষা) — তালিকা NOT_DONE.md-র Patch 101 সেকশনে।
- zip থেকে পড়ে যাচাই: CRC OK, 0 .apk, wrapper/nested ফোল্ডার নেই, সব মার্কার অক্ষত।
- কম্পাইল হয়নি (VM-এ JDK/SDK/NDK নেই) — ফোনের সবুজ বিল্ডই আসল প্রমাণ।

# Patch 100 — Gmail-লগইন WebView ক্র্যাশ: double-unbind ফিক্স + bind/unbind লগ (Diagnostics #17) (2026-12-08)

## সৎ সীমা — প্রথমেই পড়ুন
- **এই VM-এ কম্পাইল করা হয়নি** — JDK/SDK/NDK নেই। আসল প্রমাণ ফোনের সবুজ extract-triggered বিল্ড + লগ।
- **Gmail লগইন ফোনে প্রমাণ হয়নি** — F3 ক্র্যাশ ঠেকানোর জন্য লেখা, কিন্তু ফোনে Gmail → Next → OAuth পেজ লোড না হওয়া পর্যন্ত "ঠিক হয়েছে" বলা যাবে না। REGRESSION.md দেখুন — (a)–(f) সব ফ্লো ফোন প্রমাণ বাকি।
- **double-unbind মেকানিজম "leading, not proven"** — F1/F3-র লগ লাইনই ফোনে সেটা প্রমাণ করবে।
- **খোলা প্রশ্ন (AMS-null):** F3-র swallow-এর পর `ContextImpl.unbindService` forget-এর return (null) আসল AMS `unbindService`-এ পাঠায়। এই VM-এ AOSP সোর্স থেকে যাচাই করা যায়নি AMS null connection সহ্য করে কি না — ফোনে "connection is null" IAE এলে F3-কে dummy `IServiceConnection` ফেরত দিতে হবে (NOT_DONE.md দেখুন)।

## কেন — Diagnostics #17-র প্রমাণ, এক লাইনে
- Crash 23:11:41.559, PID 25292 (`:p1` renderer, sandboxed_process0), একটাই ইভেন্ট: `E cr_JniAndroid: Handling uncaught Java exception` + `java.lang.IllegalArgumentException: Service not registered: WV.lw2@dc7e131` at `LoadedApk.forgetServiceDispatcher:2095` ← `ContextImpl.unbindService:2338` ← `ContextWrapper.unbindService:953` ← `WV.kw2.run` ← `TaskRunnerImpl.runTask`। স্ট্যাক ফাইলে ২ বার আসে (LOGCAT DIARY + SYSTEM LOGCAT — একই ইভেন্টের দুই কপি), ৪ বার নয়। `E chromium: Crashing due to uncaught Java exception` + native libwebviewchromium স্ট্যাক শুধু একবার (SYSTEM LOGCAT কপি, লাইন 3019–3031) — LOGCAT DIARY কপিতে নেই (এটাই Q2 ঠিক করে)।
- Mako `:p0` PID 25260 বেঁচে ছিল, 246.9MB স্থির (23:11:37–23:13:53, ২৮ স্যাম্পল)। `:p2` PID 25419 আগে থেকেই থাকা webview_service (23:11:38.297-এ শুরু), crash-পরের renderer নয়। 0 aw_browser_terminator, 0 onRenderProcessGone, 0 FATAL/tombstone/SIGSEGV, 0 loadUrl URL, 0 oauth/accounts.google.com লাইন — OAuth পেজ লোডের আগেই renderer মরেছে, ইউজার যা দেখে "ক্র্যাশ" সেটা Google লগইন পেজের মৃত্যু, Mako বেঁচে ছিল।
- `setWebViewClient` wrap: Hook Audit-এ ৫, Live Trace ডুপ্লিকেটসহ মোট ১০। MakoGate 11/11 + 31/31 crash সেশনে Hook Audit/Live Trace-এ যাচাই হয়েছে, logcat diary-তে নয় (সেখানে 0 MAKO-GATE লাইন)।
- Crash-এর আগে: `cr_ChildProcessConn: Failed to establish the service connection` 23:11:36.976 (crash-এর ~৪.৬ সেকেন্ড আগে); P99-র LibraryProcessType গার্ড ফায়ার করেছে 23:11:40.295 (`W AppServiceDispatcher: onBind: LibraryProcessType collision ... the bind returns null, as before`)।

## মূল কারণ (কোড থেকে তদন্ত করা)
- **নির্ণায়ক তথ্য:** #17 ক্র্যাশ BlackBox-এর কোনো হুক চলার আগেই হয় — `ContextImpl.unbindService` প্রথমে `LoadedApk.forgetServiceDispatcher` ডাকে; স্ট্যাক প্রমাণ করে exception ওখানেই throw হয়, তাই `UnbindService` হুক কখনো চলেইনি। BlackBox-এর কোনো unbind-হুক বাগ এই exception ঘটায় না। `(outerContext, WV.lw2)` পেয়ার `:p1`-র `LoadedApk.mServices`-এ ছিল না।
- **Leading মেকানিজম (অপ্রমাণিত):** Chromium-এর failure পথে DOUBLE-UNBIND — BlackBox bind ফেল করায় (fail-closed `return 0`, বা virtual bind "সফল" কিন্তু `onBind` LibraryProcessType collision-এ null ফেরত দেয় — mylog #3-তে প্রমাণিত), Chromium কানেকশন ভেঙে দেয়, আর `WV.kw2.run` দুইবার unbind করে (বা দুটো teardown পথ একই `WV.lw2` unbind করে); দ্বিতীয় `forgetServiceDispatcher` throw করে।
- **পথ সংশোধন:** `IActivityManagerProxy.java` আসলে `Bcore/src/main/java/top/niunaijun/blackbox/fake/service/IActivityManagerProxy.java`-তে (core/system/am/ নয়); `ProxyService.java` `.../blackbox/proxy/ProxyService.java`-তে।

## কী বদলানো হয়েছে — F1–F6
- `Bcore/.../fake/service/IActivityManagerProxy.java` — **F1 (ডায়াগনস্টিক, আচরণ বদলায় না):** প্রতিটা `BindService` হুক কলে এক লাইন লগ — intent component, flags (hex), ServiceConnection-এর class + identity hash, delegate hit/none, proxyIntent null-or-not (`Patch100 BindService: ...`); AMS return-ও লগ হয়; fail-closed `return 0` পথে intent-সহ `Log.w` লগ। নতুন হেল্পার `connDesc()` / `flagsHex()` (outer class-এ, দুই হুকই ব্যবহার করে)।
- `Bcore/.../fake/service/IActivityManagerProxy.java` — **F2 (`mConnection` swap মুছে ফেলা):** পুরনো লাইন ৩৮১–৩৮৪ ডিলিট — `ServiceConnectionDelegate` (একটা `IServiceConnection.Stub`, `ServiceConnection` নয়) `ServiceDispatcher.mConnection`-এ (declared `ServiceConnection`) লেখা হতো; বসলে প্রথম `connected()` ডেলিভারিতে main thread-এ `NoSuchMethodError` হতো। এতদিন শুধু এই জন্যে ঢাকা ছিল যে `onBind` সবসময় null ফেরত দিত, `connected()` আসার আগেই। delegate এমনিই `connected()` আসল `InnerConnection`-এ forward করে, যা dispatcher's নিজের অপরিবর্তিত `mConnection` দিয়ে ডেলিভার করে — replacement লেখার দরকার নেই। **আর** delegate তৈরি এখন `proxyIntent != null` চেকের পরে — ফেল করা bind আর map entry বানায় না। ফলে `BRLoadedApkServiceDispatcher` / `BRLoadedApkServiceDispatcherInnerConnection` import দুটোও তুলে দেওয়া হয়েছে (আর কোথাও ব্যবহৃত নয়; receiver পথের `WeakReference` import আছে)।
- `Bcore/.../fake/hook/WebViewUserAgentHook.java` — **F3 (মূল ফিক্স, একমাত্র সব-কারণ-ঢাকা ফিক্স):** নতুন `installForgetServiceDispatcherHook()` (একই install পয়েন্ট থেকে, guest/BAppClient প্রসেসেই — `install()`-এর শেষে ডাকা হয়)। `android.app.LoadedApk.forgetServiceDispatcher(Context, ServiceConnection)`-এ Pine হুক (hidden ক্লাস বলে `Class.forName`, সরাসরি রেফারেন্স নয় — SDK 28 stub-এ নেই; precedent: BActivityThread-এর `Class.forName("android.app.ContextImpl")`)। `afterCall`-এ শুধু `IllegalArgumentException` যার মেসেজ `"Service not registered"` দিয়ে শুরু হয়, সেটা ধরা হয় — Slog.e + HookAudit ERROR-এ conn class + identity-সহ জোরে লগ করে `callFrame.setResult(null)` দিয়ে throw-এর বদলে null ফেরত দেওয়া হয় — unbind idempotent হয়। মেসেজ-ম্যাচ ছাড়া অন্য exception আগের মতোই propagate করে, যাতে আসল অ্যাপ double-unbind বাগ লগে দৃশ্যমান থাকে। এটা framework-এর ডকুমেন্টেড contract-এর সাথেও মেলে ("Regardless of the return value [of bindService], you should later call unbindService")।
- `Bcore/.../fake/hook/WebViewUserAgentHook.java` — **F1 (forget পাশের লগ):** একই হুকের `beforeCall` প্রতিটা unbind-এ লগ করে — outerContext class, conn class + identity, আর `LoadedApk.mServices`-এ (reflection, install-এ cache করা `Field`, না থাকলে "unknown") পেয়ারটা registered কি না (`true`/`false`/`unknown`)। F1 bind লাইনের সাথে মিলিয়ে পড়লে এটাই ফোনে double-unbind তত্ত্ব প্রমাণ/খণ্ডন করবে।
- `Bcore/.../fake/service/IActivityManagerProxy.java` — **F4:** `UnbindService`-এ এখন `BindService`-এর মতোই `isEnable()` (`isBlackProcess() || isServerProcess()`)। আগে default (শুধু black process) ছিল — `:black`-এ bind প্রক্সি হতো কিন্তু unbind আসল InnerConnection দিয়ে পাস-through হতো, অথচ real AMS-এর কাছে delegate ছিল — virtual ConnectedServiceRecord লিক করত।
- `Bcore/.../fake/service/IActivityManagerProxy.java` — **F5:** unbind-এ delegate না পেলে আর নীরবে পাস-through নয় — host-passthrough bind না হলে (নতুন `sHostPassThroughBinders` WeakHashMap-সেটে binder নেই) `Slog.w` লগ হয় conn class-সহ। Host-passthrough bind-এর binder `BindService`-এর host পথে সেটে রাখা হয় (weak key — dead binder নিজে থেকেই বেরিয়ে যায়, সেট বাড়ে না)। ফেল-করা bind-এর পর unbind-এ delegate নেই — সেটাই double-unbind পথের আঙুলের ছাপ, তাই এই warn।
- **F6 (ইচ্ছাকৃতভাবে বদলানো হয়নি):** fail-closed `return 0` রাখা হয়েছে (unresolvable service-এর সঠিক উত্তর; F3 সেটাকে নিরাপদ করে)। ফেল করা bind-এর জন্য binder বানানো হয়নি।

## কী বদলানো হয়েছে — Q2 hardening (ডায়াগনস্টিক, ফিক্স নয়)
- `app/.../util/LogcatTee.kt` + `app/.../util/LogcatReader.kt` — KEEP/interesting লিস্টে তিনটে substring যোগ: `cr_JniAndroid`, `Crashing due to uncaught Java exception`, `Service not registered` (দুটো লিস্ট sync রাখা হয়েছে, আগের নিয়ম মতো)। logcat system-wide, তাই `:p0`-র diary `:p1`-র Chromium লাইন ধরতে পারে — এটাই "Crashing..." লাইনটা DIARY কপিতে না থাকার ফাঁক বন্ধ করে। (নোট: `cr_` আগেই `cr_JniAndroid` ট্যাগ ধরত — explicit entry-টা intent ডকুমেন্ট করে।)
- `Bcore/.../fake/hook/WebViewUserAgentHook.java` — "client wrapped at set-time" লগে এখন WebView-এর identity (class + identity hash) থাকে — Slog.d + HookAudit, প্রতিটা WebView-এ এক লাইন। #17-তে wrap লাইনে কোন WebView ছিল তা প্রমাণ করা যায়নি; এখন যাবে।
- **স্পষ্ট করে লেখা হলো (REGRESSION.md + NOT_DONE.md-তেও):** wrapper-এর সাফল্যের মাপকাঠি (`WebView.onRenderProcessGone` LiveTrace লাইন) setup-phase মৃত্যুতে দাবি করা যাবে না — সেখানে Chromium-এর কোনো WebContents/delegate নেই, তাই ওই লাইন আসতেই পারে না। Q2-র ফিক্স আসলে Q1-র ফিক্সই (F3)।

## নতুন ফাইল
- `REGRESSION.md` — ইউজারের আসল ফ্লো (a)–(g), প্রতিটার সঠিক লগ-প্রমাণসহ, আর Patch 100-র নিজের অবস্থা (কোন ফ্লো প্রমাণিত/অপ্রমাণিত)। প্রতিটা ভবিষ্যৎ প্যাচ শিপের আগে এগুলো ফোন লগ দিয়ে আবার যাচাই করতে হবে।

## যা বদলানো হয়নি (P89–P99+fix1 মার্কার সব অক্ষত)
- P92 strip (flags `0x80000000` মাস্ক), WebViewRendererSlots remap, P95 Daemon/MemorySampler/Watchdog, P96 NPE গার্ড + `!/` fallback, P97 ৬৪ KiB হিপ + ৪ MiB স্ট্যাক + try/catch, P98 null-intent গার্ড, P99 WebViewClientWrapper + LogcatTee + WebView 158 হুক + LibraryProcessType গার্ড (AppServiceDispatcher.java:116–131) + fix1 `, null` (AppLogger.kt:111/113/122/140) — সব ডিফে যাচাই করা হয়েছে। `isWebViewPackage`, `isChromiumInitCaller`, `patch94DnsServers`, `dhcp.dns2`, `NETWORK_CALLBACK_CLASS_NAME` — সব আছে।
- PEM/মেমরি সমস্যা, Patch 88/43/Prompto (halted), data backup/restore (user-cancelled) — ছোঁয়া হয়নি।

## যাচাই (এই VM-এ যা করা হয়েছে)
- zip থেকে পড়ে যাচাই: ৪টা কোড ফাইল + ৩টা ডক, CRC OK, 0 .apk, wrapper/nested ফোল্ডার নেই।
- ব্রেস/প্যারেন/ব্র্যাকেট ব্যালান্স (স্ট্রিং/কমেন্ট বাদ দিয়ে): IActivityManagerProxy.java, WebViewUserAgentHook.java, LogcatTee.kt, LogcatReader.kt — সব ঠিক।
- Kotlin ≤1.4 স্ক্যান: ছোঁয়া `.kt` ফাইলে `lowercase()`/`sumOf` বা অন্য 1.5+ API নেই; strings.xml ছোঁয়া হয়নি।
- প্রতিটা নতুন/বদলানো কল-সাইটের আর্গুমেন্ট সংখ্যা callee সিগনেচারের সাথে হাতে মেলানো (P99-fix1 শিক্ষা) — তালিকা NOT_DONE.md-র Patch 100 সেকশনে।
- কম্পাইল হয়নি (VM-এ JDK/SDK/NDK নেই) — ফোনের সবুজ বিল্ডই আসল প্রমাণ।

# Patch 99-fix1 — কম্পাইল ফিক্স (২০২৬-১২-০৮)

## কী ভেঙেছিল
Patch 99-র GitHub Actions বিল্ড ফেল করেছে (`:app:compileCloneLab64DebugKotlin`, `BUILD FAILED in 2m 35s`)। কারণ: `AppLogger.kt`-র ৪টা নতুন লাইন `write(...)`-কে ৩টা আর্গুমেন্ট দিয়ে ডেকেছিল, কিন্তু `write(level, category, message, error: Throwable?)`-র ৪র্থ প্যারামিটার `error`-র কোনো ডিফল্ট ভ্যালু নেই — তাই কম্পাইলার ৪টা এরর দিয়েছে (`No value passed for parameter 'error'`, লাইন ১১১, ১১৩, ১২২, ১৪০)। পুরনো কোড সবসময় `info()`/`warning()` wrapper দিয়ে ডাকত, যারা `null` পাস করে — নতুন লাইনগুলো সরাসরি `write()` ডেকেছিল, তাই মিস হয়েছে।

## ফিক্স
৪টা লাইনেই ৪র্থ আর্গুমেন্ট হিসেবে `null` যোগ করা হয়েছে — wrapper-দের মতোই:
- লাইন ১১১: previous session UNCAUGHT EXCEPTION মার্কার
- লাইন ১১৩: previous session WITHOUT clean shutdown মার্কার
- লাইন ১২২: new session মার্কার
- লাইন ১৪০: session ended cleanly মার্কার

আর কিছু বদলানো হয়নি। Patch 99-র বাকি ৯টা ফাইল অপরিবর্তিত।

## সৎ কথা
- Kotlin কম্পাইল এরর ৪টাই ছিল, ৪টাই ফিক্স করা হয়েছে। কিন্তু Java কম্পাইল (`compileCloneLab64DebugJavaWithJavac`) আগের রানে চলেইনি — তাই WebViewClientWrapper-র ২২টা `@Override` সিগনেচারসহ Java ফাইলগুলো এখনো অপ্রমাণিত। পরের বিল্ড রানই আসল প্রমাণ।

# CloneLab Patch — কী বদলানো হয়েছে

বেস: `Clonelab-main__4__0_u1er.zip`-এর বাইরের (নতুন) কপি — `Clonelab-main/`।
এই প্যাচ জিপে শুধু বদলানো আর নতুন ফাইল আছে, Patch 1 + Patch 2 মিলিয়ে
একটাই জিপ। রেপো রুটে আনজিপ করলেই Replace / Add হয়ে যাবে। ভেতরে
`Clonelab-main/Clonelab-main/` নেস্টেড ফোল্ডার নেই।

## Patch 99 — Task-ক্লিক renderer-মৃত্যু ফিক্স + ক্র্যাশ-সহ্য লগ এক্সপোর্ট (mylog #3, Diagnostics #16) (2026-12-08)

## সৎ সীমা — প্রথমেই পড়ুন
- **এই প্যাচ bind-এর গোড়ার গলদ ঠিক করে না — শুধু তার মৃত্যু থেকে অ্যাপকে বাঁচায়।** Task পেজ লোড না-ও হতে পারে (renderer কানেকশনই বসে না — নিচে দেখুন), কিন্তু Mako আর মরবে না — WebView ফাঁকা হয়ে থাকবে, আবার চাপলে/রিলোড করলে চেষ্টা হবে।
- **এই VM-এ কম্পাইল করা হয়নি** — JDK/SDK/NDK নেই। আসল প্রমাণ ফোনের সবুজ extract-triggered বিল্ড + লগ।

## কেন — mylog #3-র প্রমাণ, এক লাইনে
- mylog #3 (2026-12-08 22:31:34–47, ৫৬,৭৭৩ লাইন, দুই ফাইল মিলিয়ে একটাই ১২.৬ সেকেন্ডের ক্যাপচার): Task চাপ → **৪৮৮ মিলিসেকেন্ডে মৃত্যু**। 40.927 Flutter ACTION `/web?url=...web.matchu.app.../task`; 41.075 Pine `WebView.loadUrl(String, Map)` ধরে; 41.125 `cr_ChildProcessConn: The connection is not bound for 4780`; 41.176 `Destroying ChildProcessService pid=4780`; 41.187 renderer `:p1` (4780) নিজেই `System.exit(0)` করে; 41.312 `aw_browser_terminator.cc:176 Renderer process (4780) crash detected (code -1)`; **41.315 `aw_browser_terminator.cc:124 Render process (4780) kill (OOM or update) wasn't handed by all associated webviews, killing application` — এটাই খুনি**; 41.415 Mako `:p0` (4738) মরে, ইউজার CloneLab MainActivity-তে ফিরে আসে। Task পেজ একবারও রেন্ডার হয়নি (loadUrl সাকসেস লগ, getaddrinfo, ফেচ — কিছুই নেই)।
- **এটা PEM নয়** (0 pem/am_kill/force-stop), **LMK/pruner নয়** (0), **FATAL/ANR/tombstone/SIGSEGV নয়** (0), **P96 segfault / P98 NPE / P92 / P91 নয়** (0) — ফোনের কোনো সেটিং এই ক্র্যাশ ঠেকাতে পারবে না।
- **ফাইল-লেবেল সংশোধন:** অডিটে নিজে পড়ে যাচাই করা হয়েছে — চেইনের লাইনগুলো File B-তে (`mylog-b6ced34b.txt`), File A-তে নয় (A শেষ হয় 39.073-এ, tap 40.927-এ)। শুধু LibraryProcessType লাইনটা আসলেই File A-তে (16688–16705)।

## কী বদলানো হয়েছে — ভাগ ১: renderer-মৃত্যু (a+b+c)

- `Bcore/.../fake/hook/WebViewClientWrapper.java` — **(a) নতুন ফাইল, মূল ফিক্স:** `WebViewClient`-এর delegating wrapper। `onRenderProcessGone(WebView, RenderProcessGoneDetail)` (API 26+) — `didCrash()` সহ Slog + LiveTrace (`WebView.onRenderProcessGone`) লগ করে **সবসময় `true` ফেরত দেয়** (handled — Chromium তখন অ্যাপ মারে না, WebView ফাঁকা হয়ে থাকে)। আসল ক্লায়েন্টের এই মেথড ডাকা হয় না (ডিফল্ট `false` = অ্যাপ মারা), আর callback থেকে কখনো throw হয় না। বাকি ২২টা `WebViewClient` মেথড (SDK 28 স্টাবের তালিকা — `shouldOverrideUrlLoading` ×২, `onPageStarted/Finished`, `onLoadResource`, `onPageCommitVisible`, `shouldInterceptRequest` ×২, `onReceivedError` ×২, `onReceivedHttpError`, `onReceivedSslError`, `onReceivedClientCertRequest`, `onReceivedHttpAuthRequest`, `onReceivedLoginRequest`, `onScaleChanged`, `onUnhandledKeyEvent`, `shouldOverrideKeyEvent`, `onFormResubmission`, `doUpdateVisitedHistory`, `onSafeBrowsingHit`) হুবহু আসল ক্লায়েন্টে forward করে — try/catch ছাড়া, যাতে আসল ক্লায়েন্টের exception আগের মতোই propagate করে। `null` কখনো wrap হয় না, double-wrap হয় না। ইচ্ছাকৃতভাবে callback থেকে auto-reload করা হয়নি — মৃত renderer অবস্থায় reload অপ্রমাণিত; অ্যাপ (Flutter) রিলোড/আবার তৈরি করতে পারে।
- `Bcore/.../fake/hook/WebViewUserAgentHook.java` — **(a) হুক বসানো (step 4, `install()`-এর শেষে):** `WebView.setWebViewClient(WebViewClient)`-এ Pine হুক — অ্যাপ যে ক্লায়েন্টই set করুক, যখনই করুক, wrapper বসে (construction-time-এ বসালে হতো না — Flutter WebView বানানোর পরে নিজের ক্লায়েন্ট set করে, সেটা overwrite করত)। `WebView.getWebViewClient()`-ও হুক করা — আসল ক্লায়েন্ট ফেরত দেয়, যাতে identity তুলনা (`getWebViewClient() == আমার ক্লায়েন্ট`) ঠিক থাকে। SDK ≥ 26 গেট (`Build.VERSION_CODES.O`) — নিচে `onRenderProcessGone`/`getWebViewClient()` নেই। প্রতিটা হুক আলাদা try/catch — একটা ফেল করলে অন্যটা থামে না, WebView বানানো কখনো ভাঙে না। Construction-time safety net: অ্যাপ কখনো ক্লায়েন্ট set না করলে ctor হুকে default ক্লায়েন্টের wrapper বসে (`ensureWrappedClient`) — নাহলে wrap করার কিছুই থাকত না।
- `Bcore/.../fake/hook/WebViewUserAgentHook.java` — **(b) WebView 158 ফিক্স:** `applyFakeUserAgentMetadata` এখন `unwrapMetadataTarget()` ডাকে — প্রার্থীগুলো ক্রমান্বয়ে চেষ্টা করে, কোনো মেম্বার না থাকলে throw করে না: (1) public `getDelegate()`; (2) declared `getDelegate()` + `setAccessible`; (3) যেকোনো declared ফিল্ড, যার ভ্যালুর ক্লাসে `setUserAgentMetadataFromMap(Map)` আছে (ফিল্ডের নাম ধরা হয় না — প্রতি ভার্সনে obfuscated); (4) যেকোনো no-arg মেথড, যার return type-এ setter আছে (invoke-এর আগেই return-type যাচাই — অন্ধভাবে কোনো মেথড ডাকা হয় না)। মোট ব্যর্থতায় WebView ভার্সনসহ `Slog.w` লগ, তারপর আগের handler fallback চেষ্টা। PROXY_OVERRIDE: গেট এখন আলাদা — `getFactoryHandler()` (গেট ছাড়া) + `isFeatureSupported()` (TRUE/FALSE/null-অনির্ধারিত)। ফ্যাক্টরি না পেলে আগের মতো; গেট NO/অনির্ধারিত হলে একবার `Slog.w` (ভার্সন + কারণ) দিয়ে সরাসরি `getProxyController()` পথ চেষ্টা করে। সত্যিই boundary না থাকলে catch-এ ERROR লগ + HookAudit ERROR — আর নীরবে skip নয়। WebView 158.0.8127.92-তে `WV.vq`-র `getDelegate()` নেই — এটাই ৪ বার ফেল করছিল (mylog #3, B:20144–20669, ১৯ ms-এ ৪ বার)।
- `Bcore/.../app/dispatcher/AppServiceDispatcher.java` — **(c) LibraryProcessType গার্ড:** `onBind`-এর `service.onBind(intent)` (লাইন ৭৯) এখন `IllegalStateException`-এর জন্য আলাদা catch পায় — `isLibraryProcessTypeCollision()` (মেসেজ `"Trying to change the LibraryProcessType"` দিয়ে শুরু) মিললে প্রসেসে একবার `Log.w` (সার্ভিস ক্লাস + from→to + কেন আর কিছু করা যায় না) দিয়ে আগের মতোই null ফেরত। অন্য `IllegalStateException` আগের মতো `printStackTrace()`। কারণ: provider-এর browser-side init আর child service একই stub প্রসেস `:p1`-এ চলে (স্টক Android-এ দুটো আলাদা OS প্রসেস) — তাই Chromium-এর `LibraryLoader.setLibraryProcessType` দুইবার সেট করতে চায়; সেটার BlackBox-এ intercept/pre-set করার API নেই, আর retry করলেও লাভ নেই (setter throw-এর আগেই static ৩-এ থাকে, দ্বিতীয়বারও throw করে)। বাইন্ড এখনো null ফেরত দেয় — গার্ড শুধু নাম দেয়, bind ঠিক করে না।

## Bind তদন্ত — কেন কানেকশন বসেনি (অপ্রমাণিত, কিন্তু সুনির্দিষ্ট)
- **প্রমাণিত ক্রম:** কানেকশন tap-এর সময় ভাঙেনি — শুরু থেকেই বসেনি। 35.179 (tap-এর ~৬ সেকেন্ড আগে) `Failed to establish the service connection` (A:1105); P92 strip ঠিকমতো চলেছে, `WebViewRendererSlots` remap 0→4/1→5 হয়েছে, কোনো collision লাইন নেই, কোনো retry লাইন নেই। `loadUrl`-এর ৫০ ms পরে Chromium `addStrongBinding()`-এ দেখে `mService == null` (binder কখনো `onServiceConnected`-এ আসেনি)।
- **সবচেয়ে শক্ত সন্দেহ (অপ্রমাণিত):** LibraryProcessType এক্সেপশন (37.620) `onBind`-এর try-তে ধরা পড়ে `return null` দেয় — ওই attempt-এ binder Chromium-এ পৌঁছায় না, যা 41.125-এর `mService == null` অবস্থার সাথে মেলে। কিন্তু প্রথম ফেইল (35.179) এক্সেপশনের (37.620) ২.৪ সেকেন্ড আগে — তাই এক্সেপশন প্রথম attempt-এর ব্যাখ্যা দিতে পারে না (হয়তো retry-তে ফেল করেছে — লগে আলাদা করা যায় না)। বাদ পড়েনি: `IActivityManagerProxy.BindService`-এর fail-closed `return 0`, বা `ServiceConnectionDelegate` proxy swap। **এই প্রমাণে bind-পথের কোনো কোড বদল শিপ করা হয়নি।**
- **যা প্রমাণ করবে (ফোন টেস্ট):** (1) Task tap-এর আশেপাশে Chromium verbose ট্যাগ (`cr_ChildProcessConn`, `cr_ChildProcLH`, `cr_BindingManager`, `cr_ChildProcessLauncher`, `cr_ChildProcessService`) — `onServiceConnected` কখনো ফায়ার করে কি না, LibraryProcessType স্ট্যাক প্রতিটা attempt-এ আসে কি একবার; (2) **কন্ট্রোল টেস্ট — clone-এর ভেতরে plain WebView-তে `web.matchu.app` খোলা (যেমন Via):** Via-ও একইভাবে মরলে bind ফেইল BlackBox-generic (proxy bind পথ); Via পেজ লোড করলে Mako/Flutter-specific (WebView-হুক লেয়ারের ফিক্স)। এই টেস্ট দুই হাইপোথিসিস পরিষ্কার আলাদা করে।

## কী বদলানো হয়েছে — ভাগ ২: ক্র্যাশ-সহ্য লগ এক্সপোর্ট (d)
- **সমস্যার মূল (কোড থেকে যাচাই করা, অনুমান নয়):** AppLogger ডায়েরি ঠিকই ছিল — প্রতি লাইনে append+close (flush হয়), launch-এ কখনো মুছে না, রোটেশন শুধু ২ MB-এ `.1` করে। আসল ফাঁক তিনটে: (1) Task-ক্লিকের খুনের লাইনগুলো (renderer `System.exit`, `aw_browser_terminator`, ChildProcessService destroy, `loadUrl`) শুধু logcat-এ থাকে, ডায়েরিতে নয়; (2) Pine storm-এ (~৪,৫০০ লাইন/সেকেন্ড) ring buffer কয়েক সেকেন্ডেই ঘুরে যায় — এক্সপোর্টের সময় লাইন আর বাফারে নেই; (3) `LogcatReader` ৫০০ লাইন / ২০০ KB-এ কাটত, আর "interesting" ফিল্টারে `pine` ট্যাগ থাকায় ৫০০ লাইনের বাজেট Pine নয়েজেই শেষ হতো (Diagnostics #16: ৫০০ লাইন / ৩৩ সেকেন্ড, ০টা kill লাইন)।
- `app/.../util/LogcatTee.kt` — **(d) নতুন ফাইল (৩০৯ লাইন):** একটাই daemon থ্রেড, main process-এ (`App.onCreate` থেকে, MemorySampler-এর মতো গেট), streaming `logcat -v threadtime` চালায় (শুরুতে বাফার ডাম্প = backfill, তারপর live follow)। শুধু ক্র্যাশ-প্রাসঙ্গিক লাইন রাখে (substring তালিকা: `AndroidRuntime`, `FATAL`, `CloneLabDiagnostics`, `BlackBox`, `MakoGate`, `MAKO`, `cr_`, `WebView`, `ChildProcess`, `System.exit`, `System.err`, `LibraryProcessType`, `loadUrl`, `web.matchu`, `aw_browser_terminator`, `tombstone`, `SIGSEGV`, `ANR`, `WIN DEATH`, `Force finishing/stopping`, `Killing `, `Uncaught` + F-লেভেল; **Pine ট্যাগ ইচ্ছাকৃতভাবে বাদ** — Pine লাইন শুধু মেসেজ মিললে থাকে, যেমন `loadUrl`; `ClassInvocationStub` ENOENT নয়েজ বাদ)। প্রতিটা লাইন redact করে `filesDir/diagnostics/logcat-diary.log`-এ লেখে, **প্রতি লাইনে `flush()`**। কখনো throw করে না; exec ফেল করলে একটা AppLogger FAILURE লিখে ওই launch-এ tee চলে না। **ক্যাপ/রোটেশন (ঠিক নিয়ম): ৪ MB প্রতি ফাইল; current + previous (`.1`) = ডিস্কে সর্বোচ্চ ৮ MB।** ৪ MB ছাড়ালে ফাইল বন্ধ করে `.1` করে (পুরনো `.1` মুছে), নতুন ফাইল খোলে। ফাইল launch-এ কখনো মোছা হয় না, Clear-ও মুছে না। ক্র্যাশের পর re-open + export করলে সেশনটা থাকে — ৮ MB ফিল্টারড লাইন লিখতে ঘণ্টার পর ঘণ্টা লাগে।
- `app/.../util/AppLogger.kt` — প্রতি লাইনে এখন `[pid=NNNN]`। main process-এ `initialize()` আগের ৬৪ KB পড়ে দেখে: আগের `=== new session ===`-এর পরে `=== session ended cleanly ===` না থাকলে `=== previous session ended WITHOUT clean shutdown (crash, kill, or swipe-away — no clean-shutdown line) ===` (বা `UNCAUGHT_EXCEPTION` থাকলে তার ভ্যারিয়েন্ট) লিখে, তারপর `=== new session pid=N ===`। shutdown hook `=== session ended cleanly ===` লেখে (best-effort: SIGKILL/force-stop/native ক্র্যাশে hook চলে না — লাইন না থাকাটাই ক্র্যাশের সংকেত)। `clear()` ইচ্ছাকৃতভাবে logcat ডায়েরি মোছে না।
- `app/.../util/LogcatReader.kt` — `MAX_LINES` ৫০০ → **২০০০**, `MAX_CHARS` ২০০ KB → **৫১২ KB**; `pine`/`Pine` interesting-ট্যাগ থেকে বাদ (হুক-ইনস্টল Hook Health-এ আছে); tee-র মতোই crash substring যোগ; `ClassInvocationStub` বাদ; হেডারে এখন লেখা থাকে এটা শুধু ring-buffer tail, আসলটা LOGCAT DIARY সেকশনে।
- `app/.../view/setting/LogsActivity.kt` — এক্সপোর্টে নতুন সেকশন `=== LOGCAT DIARY (continuous, from app open — survives crashes) ===` (দুটো tee ফাইল, APP LOG আর SYSTEM LOGCAT-এর মাঝে); SYSTEM LOGCAT-এর নাম বদলে "recent ring-buffer tail"।
- `app/.../app/App.kt` — `onCreate`-এ `LogcatTee.start(this)` (MemorySampler-এর পাশে, একই main-process-only / never-throws নিয়ম)।
- **এখনো যা পাওয়া যাবে না, আর কেন:** system_server-এর লাইন (`am_proc_died`, `am_kill`, PEM force-stop) অন্য UID-র লগ — কোনো অ্যাপ পড়তে পারে না; সেগুলো শুধু full logcat (adb/mylog) দেবে। সেশন মার্কার ক্র্যাশ আর swipe-away আলাদা করতে পারে না (দুটোতেই shutdown hook চলে না) — শুধু `UNCAUGHT_EXCEPTION` ভ্যারিয়েন্টটা ক্র্যাশ-নির্দিষ্ট।

## যা বদলানো হয়নি (P98 আচরণ)
- P98 null-intent গার্ড, P97 ৬৪ KiB হিপ + ৪ MiB স্ট্যাক + try/catch, P96 `!/` fallback + NPE গার্ড, P95 Daemon/MemorySampler/Watchdog, P94 DNS, P92 strip, P91 carve-out — সব হুবহু আছে (ডিফে যাচাই করা)। (a)-র জন্য `WebViewUserAgentHook.install()`-এ শুধু step 4 যোগ + ctor হুকে এক লাইন — UA/proxy আচরণ বদলায়নি।
- PEM/মেমরি সমস্যা, login-success ক্র্যাশ — ছোঁয়া হয়নি, NOT_DONE.md দেখুন।

## ফোনে যাচাই করার তালিকা
1. জিপ আপলোড করো — সবুজ **extract-triggered** GitHub Actions বিল্ড দেখো (upload-triggered রানের সবুজ বিল্ড প্রমাণ নয়)।
2. নতুন CloneLab ইনস্টল করো, "Photos and videos" পারমিশন আবার দাও, CloneLab রিস্টার্ট করো।
3. Mako খোলো — খোলা থাকতে হবে, লগইন করো।
4. **Task চাপো — Mako মরলে চলবে না।** WebView ফাঁকা হয়ে থাকতে পারে (bind এখনো ভাঙা) — সেটাই (a)-র সাফল্য; পেজ লোড হলে আরও ভালো (bind-ও ঠিক হয়েছে বুঝতে হবে)। তারপর Credit-ও চাপো।
5. Diagnostics এক্সপোর্ট করো — দেখতে হবে: (ক) **নতুন কোনো FATAL নেই**, (খ) `WebView.onRenderProcessGone ... handled` লাইন আছে (LiveTrace) — এটাই (a)-র প্রমাণ, (গ) `loadUrl` + `web.matchu.app` ফেচ, (ঘ) MEMORY সেকশন, (ঙ) MakoGate verified + `11/11` + `31/31`।
6. **কন্ট্রোল টেস্ট:** clone-এর ভেতরে Via (plain WebView) দিয়ে `web.matchu.app` খোলো — Via মরলে bind BlackBox-generic, না মরলে Mako/Flutter-specific — রিপোর্টে জানাও।
7. **লগিং প্রমাণ:** Mako খুলে Task চেপে ক্র্যাশ করাও (বা ফাঁকা WebView দেখো), CloneLab আবার খুলে Diagnostics এক্সপোর্ট করো — এক্সপোর্টে `LOGCAT DIARY` সেকশনে **খোলা থেকে মৃত্যু পর্যন্ত পুরো লগ** থাকতে হবে (`loadUrl`, renderer লাইন, `:p0` মৃত্যু), আর `WITHOUT clean shutdown` মার্কার থাকতে হবে।

## Patch 98 — Task-ক্লিক ক্র্যাশ লুপ ফিক্স: null-intent NPE + START_STICKY (Diagnostics #15) (2026-12-08)

## সৎ সীমা — প্রথমেই পড়ুন
- **এই প্যাচ vivo PEM-কিল থামাবে না।** PEM সমস্যা আলাদা, এখনো খোলা (NOT_DONE.md দেখুন) — এই প্যাচ ঠিক করে শুধু Diagnostics #15-র ক্র্যাশ লুপ, যাতে Task ক্লিক করলেই Mako আর মরে না যায়।
- **এই VM-এ কম্পাইল করা হয়নি** — JDK/SDK/NDK নেই। আসল প্রমাণ ফোনের সবুজ extract-triggered বিল্ড + লগ।

## কেন — Diagnostics #15-র প্রমাণ, এক লাইনে
- Diagnostics #15 (2026-12-08 21:45, Pixel 7a): **৪টা একদম একই FATAL, ১০ সেকেন্ডে** (21:45:11/13/17/21) — সবই `com.clonelab.app:p0`, সবই: `RuntimeException: Unable to start service ProxyService$P0 with null: NPE at Intent.getParcelableExtra` — `ProxyServiceRecord.create:41` ← `AppServiceDispatcher.onStartCommand:79` ← `ProxyService.onStartCommand:35`। মেকানিজম: সিস্টেম START_STICKY সার্ভিসকে `:pN` কিলের পর **null intent** দিয়ে রিস্টার্ট করে; `create()` সেটা dereference করে → NPE → `:p0` মরে → সিস্টেম আবার রিস্টার্ট করে → লুপ। তাই Mako-তে আর ঢোকাই যাচ্ছিল না।
- **Task ক্লিক আসলে কাজ করেছিল** — `Net.WebView.loadUrl | web.matchu.app` লাইন এসেছিল (P94-পরবর্তী যুগে প্রথম loadUrl) — কিন্তু ক্র্যাশ `:p0`-কে পেজ রেন্ডারের আগেই মেরে ফেলেছে, তাই পেজ-লোডের প্রমাণ এখনো বাকি।
- **START_STICKY সিদ্ধান্ত — রাখা হয়েছে:** গার্ডসহ null রিস্টার্ট এখন নিরাপদ no-op (নিচে F1/F2), আর dispatcher থেকে NOT_STICKY ফেরত দিলে P95-র daemon-বাঁচানোর উদ্দেশ্য (কিলের পর সার্ভিস ফিরিয়ে আনা) নষ্ট হতো। `return START_STICKY;` হুবহু আছে।

## কী বদলানো হয়েছে (ফাইল ধরে)
- `Bcore/.../proxy/record/ProxyServiceRecord.java` — **F1 (মূল ফিক্স):** `create()`-এর মাথায় null গার্ড — intent null হলে null ফিল্ডের রেকর্ড ফেরত দেয় (`new ProxyServiceRecord(null, null, null, 0, 0)`) — কলারদের আগের `mServiceIntent`/`mServiceInfo` null চেক তখন নিরাপদ পথ নেয়। ctor অর্ডার ফাইল থেকে যাচাই করা (Intent, ServiceInfo, IBinder, userId, startId)।
- `Bcore/.../app/dispatcher/AppServiceDispatcher.java` — **F2:** `onStartCommand`-এর মাথায় স্পষ্ট গার্ড — proxyIntent null হলে `Log.w(TAG, "onStartCommand: null intent (sticky restart after kill), ignoring")` লগ করে `START_NOT_STICKY` ফেরত, `create()`-এ পৌঁছানোর আগেই। নতুন import শুধু একটাই: `android.util.Log` (TAG আগেই ছিল)। **F4:** `peekService`-এর মাথায় `if (intent == null) return null;` — null `FilterComparison` ম্যাপ লুকআপে NPE করত। **O1 (হার্ডেনিং):** `getOrCreateService` আগে try-র বাইরে ডাকা হতো — সার্ভিস-তৈরির ব্যর্থতা একই "Unable to start service" FATAL ফেলত। `onStartCommand`-এ কলটা এখন বিদ্যমান try-র ভেতরে (ব্যর্থতা → লগ + START_NOT_STICKY); `onBind`-এ নিজের try/catch-এ মোড়া (ব্যর্থতা → লগ + null) — `onBind`-এ বিদ্যমান try-তে সরাসরি ঢোকানো যায়নি, কারণ `service` লোকাল try-র পরে ব্যবহৃত হয় (Java definite-assignment)।
- `Bcore/.../proxy/ProxyService.java` — **F3:** P95-র ভুল কমেন্ট বদলে সঠিকটা লেখা — null intent এখন নিরাপদ (F1-র null রেকর্ড + F2-র গার্ড), তাই sticky রিস্টার্ট harmless no-op। `return START_STICKY;` বদলানো হয়নি।
- `Bcore/.../utils/compat/BundleCompat.java` — **H1:** `getBinder(Intent, String)`-এ null intent গার্ড — `intent.getBundleExtra` NPE করত (F1-র আগে এই পথেই ক্র্যাশ হতো)।
- `Bcore/.../core/system/pm/BPackageManagerService.java` — **H2:** `queryIntentServicesInternal`-এ null intent গার্ড (`return null`) — `intent.getComponent()` NPE করত।
- `Bcore/.../core/system/am/ActiveServices.java` — **H3:** `stopService`-এর মাথায় null intent গার্ড (`return 0`) — `findRunningServiceRecord` NPE করত।
- `Bcore/.../proxy/record/ProxyActivityRecord.java` — **R1 (একরূপতা):** `create()`-এর মাথায় null গার্ড — `new ProxyActivityRecord(0, null, null, null)` (ctor অর্ডার ফাইল থেকে যাচাই করা)।
- `Bcore/.../proxy/record/ProxyBroadcastRecord.java` — **R2:** `create()`-এর মাথায় null গার্ড — `new ProxyBroadcastRecord(null, 0)`।
- `Bcore/.../proxy/record/ProxyPendingRecord.java` — **R3:** `create()`-এর মাথায় null গার্ড — `new ProxyPendingRecord(null, 0)`।

## যা বদলানো হয়নি (P97 আচরণ)
- P97-র ৬৪ KiB হিপ + ৪ MiB স্ট্যাক + try/catch, P96-র `!/` fallback + NPE গার্ড, P95 Daemon/MemorySampler/Watchdog, P94 DNS, P92 strip, P91 carve-out — সব হুবহু আছে (ডিফে যাচাই করা)।
- PEM/মেমরি সমস্যা, task/credit — ছোঁয়া হয়নি, NOT_DONE.md দেখুন।

## ফোনে যাচাই করার তালিকা
1. জিপ আপলোড করো — সবুজ **extract-triggered** GitHub Actions বিল্ড দেখো (upload-triggered রানের সবুজ বিল্ড প্রমাণ নয়)।
2. নতুন CloneLab ইনস্টল করো, "Photos and videos" পারমিশন আবার দাও, CloneLab রিস্টার্ট করো।
3. Mako খোলো — **Mako খোলা থাকতে হবে, ক্র্যাশ ছাড়া।** লগইন করো।
4. Task / credit-score খোলো — **পেজ লোড হতে হবে** (এটাই Diagnostics #15-র আসল পরীক্ষা — আগে ক্র্যাশ পেজের আগেই মারত)।
5. Diagnostics এক্সপোর্ট করো — দেখতে হবে: (ক) **নতুন কোনো FATAL / "Unable to start service" / NPE নেই**, (খ) null-intent রিস্টার্ট হলে `onStartCommand: null intent (sticky restart after kill), ignoring` লাইন থাকতে পারে — সেটা স্বাভাবিক, ক্র্যাশ নয়, (গ) `:p0` স্থিতিশীল।

## Patch 97 — MakoGate SIGSEGV রিগ্রেশন ফিক্স (Diagnostics #12) — জরুরি (2026-12-08)

## সৎ সীমা — প্রথমেই পড়ুন
- **এই প্যাচ vivo PEM-কিল থামাবে না।** PEM সমস্যা আলাদা, এখনো খোলা (NOT_DONE.md দেখুন) — এই প্যাচ ঠিক করে শুধু Diagnostics #12-র নেটিভ segfault, যাতে Mako আর ৬–৮ সেকেন্ডে মরে না যায়।
- **এই VM-এ কম্পাইল করা হয়নি** — JDK/SDK/NDK নেই। আসল প্রমাণ ফোনের সবুজ extract-triggered বিল্ড + লগ।

## কেন — Diagnostics #12-র প্রমাণ, এক লাইনে
- Diagnostics #12 (2026-12-08 21:07–21:08, iQOO I2302T Android 16): **দুইটা একদম একই tombstone**, ৭ সেকেন্ড ব্যবধানে (21:08:29 pid 877, uptime 8s; 21:08:36 pid 1966, uptime 6s)। দুটোতেই signal 11 (SIGSEGV), code 2 (SEGV_ACCERR), একই ৮টা PC — সবই libblackbox.so-তে। ফ্রেম #05 `std::__ndk1::__thread_proxy` — অর্থাৎ মরছে libblackbox.so-র spawn করা একটা **ব্যাকগ্রাউন্ড থ্রেড**, main থ্রেড নয়। দুই tombstone-এ fault addr = sp+0x58 — স্ট্যাক পয়েন্টারের ঠিক পাশে, অর্থাৎ স্ট্যাক শেষ হয়ে গেছে।
- **শূন্য `[MAKO-GATE]` রানটাইম লাইন** — verify কখনো return-ই করেনি; MakoGate install-ই হয়নি।
- **P96 রিগ্রেশন প্রমাণ:** P96-র আগের mylog #1 + mylog #2-তে ZERO tombstone / Fatal signal / SIGSEGV। P96-র একমাত্র নেটিভ বদল MakoGateHook.cpp-র `!/` split-APK fallback — সেটাই প্রথমবার এই পথ খুলে দিয়েছে।

## আসল দোষ — এক লাইন
- `Bcore/.../cpp/Hook/MakoGateHook.cpp:2905`, `fileContainsString()`: `char chunk[1024 * 1024];` — **১ MiB স্ট্যাক অ্যারে**। MakoGate watcher থ্রেডের ডিফল্ট স্ট্যাক ~১ MiB (~৯৯২ KiB ব্যবহারযোগ্য) — অ্যারেটা একাই স্ট্যাক ছাড়িয়ে যায় → স্ট্যাক শেষ → SIGSEGV। অ্যারেটা Patch 61 থেকে latent ছিল; P96-র আগে `verifyLibappBuild` `open()`-এই ফেল করে `-1` ফিরত, `fileContainsString` কখনো ডাকাই হতো না — তাই আগে ক্র্যাশ হয়নি। পথ: `watcherMain` → `verifyLibappBuild:2943` → `fileContainsString`।
- **P96-র `!/` fallback ফেরানো হয়নি — ক্র্যাশটাই ঠিক করা হয়েছে।** fallback না থাকলে split APK-তে MakoGate আবার অন্ধ হয়ে যেত (mylog #2-র অবস্থা)।

## কী বদলানো হয়েছে (ফাইল ধরে)
- `Bcore/.../cpp/Hook/MakoGateHook.cpp` — **একটাই ফাইল**, ৬টা ফিক্স:
  - **F1 (মূল কারণ):** ১ MiB স্ট্যাক অ্যারে মুছে `std::unique_ptr<char[]> chunk(new char[64 * 1024])` — ৬৪ KiB **হিপ** অ্যালোকেশন। window/overlap লজিক হুবহু একই (nlen-1 পর্যন্ত trim)। আর স্ট্যাকে ১ MiB অ্যারে বসে না, তাই এই পথে স্ট্যাক শেষ হওয়া অসম্ভব। `fd < 0` গার্ডও যোগ হয়েছে।
  - **F2 (defence in depth):** watcher থ্রেড এখন `pthread_create` + `pthread_attr_setstacksize` **৪ MiB** স্ট্যাক নিয়ে spawn হয়; pthread_create ফেল করলে পুরোনো `std::thread` fallback। থ্রেডের স্ট্যাক এখন ৪ গুণ বড় — ভবিষ্যতে কোনো বড় স্ট্যাক বাফার এলেও এই থ্রেড মরবে না। `watcherThreadEntry` trampoline যোগ হয়েছে; `<pthread.h>` + `<memory>` include যোগ হয়েছে (দুটোই ব্যবহৃত — pthread_create/attr আর unique_ptr)।
  - **F3 (fail-safe):** `watcherMain()`-এর পুরো body আর `MakoGateHook::install()`-এর পুরো body `try { ... } catch (...)` — যেকোনো exception মানে **"হুক বসবে না + লগ হবে"**, প্রসেস মরবে না। catch-এ ALOGD + `[MAKO-GATE] watcher threw, not hooking` trace + `mako.Gate.libapp` FAILED (Hook Health)। আগের সব early-return পথ হুবহু আছে। non-arm64 install-ও একইভাবে wrap করা হয়েছে।
  - **F4 (use-after-free):** `info.dli_fname` এখন `xdl_close()`-এর **আগে** `std::string pathStr`-এ কপি করা হয় — আগের কোড হ্যান্ডল বন্ধ করার পর `dli_fname` পড়ত (হ্যান্ডলের ভেতরের স্টোরেজ)। `dli_fbase` সাধারণ কপি করা মান, আগের মতোই নিরাপদ। null/খালি পথের চেক এখন `pathStr`-এ।
  - **F5 (minor):** `elfBuildIdMatches` note walk-এ `namesz`/`descsz`-কে size_t-তে cast করে **তারপর** +3/align করা হয় (u32 arithmetic-এ wrap ঠেকাতে), আর `memcmp(notes + nameOff, "GNU", 3)`-এর আগে `nameOff + 3 <= notes.size()` চেক।
  - **F6 (minor):** `isResidentReadable` এখন `[addr, addr+len)`-র **প্রতিটা পেজ** mincore দিয়ে দেখে — আগে শুধু প্রথম+শেষ পেজ দেখত, মাঝের খারাপ পেজ পার হয়ে পরে fault করত।
  - **অতিরিক্ত অডিট (checked-and-left):** পুরো ফাইলে আর কোনো >64 KiB স্ট্যাক অ্যারে নেই — বাকি সবচেয়ে বড়গুলো `char buf[256]` (isMainGuestProcess), `char buf[96]` ×2, `char buf[32]` — ছোট, ছোঁয়া হয়নি। `alloca`/VLA কোথাও নেই। verify/install পথের deref: `pathStr.c_str()` কখনো null নয়; `elfBuildIdMatches`-এ সব read সাইজ-চেকের ভেতরে (`p_filesz ≤ 1 MiB` cap আছে); `hexEncodeLower` `descOff + descsz` চেকের ভেতরে ডাকা হয়; `xdl_info`-র রিটার্ন চেক করা হয় ব্যবহারের আগে।

## যা বদলানো হয়নি (P89–P96 আচরণ)
- P96-র `!/` split-APK fallback হুবহু আছে (এই প্যাচের ভিত্তি — ক্র্যাশ ঠিক করা হয়েছে, fallback নয়)।
- P95 Daemon/MemorySampler/Watchdog, P94 DNS, P92 strip, P91 carve-out, P90 per-user install — সব হুবহু আছে (ডিফে যাচাই করা)।
- PEM/মেমরি সমস্যা, task/credit — ছোঁয়া হয়নি, NOT_DONE.md দেখুন।

## ফোনে যাচাই করার তালিকা
1. জিপ আপলোড করো — সবুজ **extract-triggered** GitHub Actions বিল্ড দেখো (upload-triggered রানের সবুজ বিল্ড প্রমাণ নয়)।
2. নতুন CloneLab ইনস্টল করো, "Photos and videos" পারমিশন আবার দাও, CloneLab রিস্টার্ট করো।
3. Mako খোলো — **Mako ৩০ সেকেন্ডের বেশি খোলা থাকতে হবে, segfault ছাড়া।** আগে ৬–৮ সেকেন্ডে মরত — এটাই মূল পরীক্ষা।
4. তারপর লগইন করো, তারপর Diagnostics এক্সপোর্ট করো — দেখতে হবে: (ক) **নতুন কোনো tombstone / Fatal signal / SIGSEGV নেই**, (খ) MakoGate স্ট্যাটাস — `[MAKO-GATE] libapp.so build verified` + `11/11` + `31/31` লাইন, (গ) MEMORY সেকশন আছে।

## Patch 96 — MakoGate split-APK ফিক্স + NPE গার্ড + মেমরি সতর্কতা (mylog #2 + P93→P94 রিগ্রেশন যাচাই) (2026-12-08)

## সৎ সীমা — প্রথমেই পড়ুন
- **এই প্যাচ vivo PEM-কিল থামাবে না।** mylog #2-তে PEM দুইবার (20:03:10, 20:05:40) চারটা প্রসেসই মেরেছে — `:p0` adj 0 foreground-এ থাকা সত্ত্বেও, battery allow থাকা সত্ত্বেও। কোডে এটা ঠেকানোর উপায় নেই (Patch 95-ও একই কথা বলেছে)। এই প্যাচ ঠিক করে: MakoGate যাতে split APK-তেও বসে (Diagnostics আবার দেখতে পাবে), কয়েকটা আসল NPE গার্ড, আর মেমরি বৃদ্ধির সতর্কতা।

## কেন — mylog #2-র প্রমাণ, এক লাইনে
- mylog #2 (2026-12-08 20:03–20:05, iQOO/vivo, 16,463 লাইন): ০ FATAL, ০ ANR — আবারও কোড ক্র্যাশ নয়; PEM-ই খুনি, দুইবার, ১৫০ সেকেন্ড ব্যবধানে। `:p0` ১,০৯০ → ১,২৬৩ MB (৯৩ সেকেন্ডে +১৭২ MB)। লগইন রিকোয়েস্ট আসলে ফায়ার করেছে (Flutter `/login` + সার্ভারের 10068 পাসওয়ার্ড-এরর উত্তর 20:05:33) — আগের "০ ONREQ = রিকোয়েস্ট হয়নি" ধারণা ভুল ছিল; MakoGate হুক বসেনি বলেই Diagnostics অন্ধ ছিল।
- **P93→P94 রিগ্রেশন খণ্ডন:** P93 vs P94-র পুরো ডিফ পড়া হয়েছে — শুধু ২টা ফাইল (`IConnectivityManagerProxy` + `IWifiManagerProxy`), ১২৮ লাইন যোগ / ৭ লাইন বাদ, সবই Java LinkProperties/DhcpInfo-তে DNS তালিকা। Dio/getaddrinfo ওই তালিকা পড়ে না। P94 লগইন ভাঙতে পারে না — প্রমাণসহ।
- **মূল কারণ (নতুন):** Mako split APK হিসেবে ইনস্টল (base + config.arm64_v8a), extractNativeLibs=false — লোডার libapp.so-কে APK-র ভেতর থেকে ম্যাপ করে, তাই dli_fname হয় `.../split_config.arm64_v8a.apk!/lib/arm64-v8a/libapp.so`। `verifyLibappBuild()` ওই পুরো স্ট্রিং `open()` করতে গিয়ে ফেল করে ("build check failed", 20:03:18.171) — MakoGate কখনো install-ই হয়নি।

## কী বদলানো হয়েছে (ফাইল ধরে)
- `Bcore/.../cpp/Hook/MakoGateHook.cpp` — **মূল ফিক্স:** `verifyLibappBuild()`-এ `!/` পথের হ্যান্ডলিং — `open()` ফেল করলে `!`-এর আগের অংশ (APK ফাইল) খুলে snapshot hash খোঁজা হয়। .so APK-তে uncompressed থাকে (লোডার শুধু সেভাবেই mmap করতে পারে), তাই hash APK বাইটেই থাকে — পাওয়া গেলে "verified (2)"। ELF build-id চেক ZIP কনটেইনারে অর্থহীন, তাই ওখানে শুধু hash স্ক্যান। হুক install-এর পরের ধাপ (base ঠিকানা) ছোঁয়া হয়নি।
- `Bcore/.../core/system/am/ActiveServices.java` — **NPE গার্ড:** `onServiceUnbind()`-এ `mServiceIntent` null চেক (`onServiceDestroy`-র মতো) — target-less unbind `:black`-কে NPE-তে মারত।
- `Bcore/.../utils/compat/BundleCompat.java` — **NPE গার্ড:** `getBinder(Bundle)` / `putBinder(Bundle)`-এ null bundle গার্ড — সার্ভার মরা অবস্থায় null bundle NPE করত।
- `Bcore/.../app/LauncherActivity.java` — **NPE গার্ড:** `launch()`-এ null intent, `onCreate()`-এ null launch_intent / packageName — দুটোই log + finish/return।
- `Bcore/.../proxy/ProxyService.java` — **ভবিষ্যতের Bad notification ঠেকানো:** `showNotification()`-এ icon/title/text + আগের থেকে তৈরি ".blackbox_core" চ্যানেল (DaemonService-র মতো; ".blackbox_proxy" চ্যানেল কেউ তৈরি করে না)। আজ dead code (কোনো caller নেই), কিন্তু একটা ভবিষ্যৎ কল `:pN`-কে মারত।
- `app/.../util/MemorySampler.kt` — **মেমরি সতর্কতা:** `:pN` প্রসেস 800 MB / 1 GB পার হলে সেই স্যাম্পল লাইনে একবার `WARN :p0=...MB>800MB` মার্কার — পরের Diagnostics-এ বৃদ্ধির মোড়গুলো চোখে পড়বে, লাইন বিয়োগ করতে হবে না।
- **Patch 95-র সব ফিক্স এই জিপে আছে** (Daemon নোটিফিকেশন + Daemon ডিফল্ট ON, null-Bundle/সার্ভিস গার্ড, খালি catch-এ লগ, P49 typo, MakoGate শুধু main প্রসেসে, MemorySampler + Watchdog) — P95-র ২০টা ফাইল + ২টা নতুন ফাইল হুবহু নেওয়া হয়েছে, বেসের সাথে ডিফ দিয়ে যাচাই করা (ঠিক ২২টা এন্ট্রি)।

## ফোনে যাচাই করার তালিকা
1. জিপ আপলোড করো — সবুজ **extract-triggered** GitHub Actions বিল্ড দেখো (upload-triggered রানের সবুজ বিল্ড প্রমাণ নয়)।
2. নতুন CloneLab ইনস্টল করো, "Photos and videos" পারমিশন আবার দাও, CloneLab রিস্টার্ট করো।
3. **Daemon নোটিফিকেশন দেখতে হবে:** CloneLab চালু করলেই নোটিফিকেশন শেডে "CloneLab — Running in background" স্থায়ী নোটিফিকেশন থাকবে।
4. Mako খোলো — **MakoGate বসেছে কিনা দেখো:** Diagnostics-এ `mako.Gate.libapp` OK ("build-id verified" বা "snapshot-hash verified") আর `[MAKO-GATE] libapp.so build verified` লাইন থাকবে; "build check failed" আর আসবে না। এটাই P96-র মূল প্রমাণ।
5. লগইন করো — **সৎ প্রত্যাশা:** vivo PEM আবারও মারতে পারে (এই প্যাচ PEM থামায় না)। আর mylog #2-তে সার্ভার 10068 (পাসওয়ার্ড ভুল) উত্তর দিয়েছিল — পাসওয়ার্ডটা আসল ফোনে যাচাই করে আবার টাইপ করো। লগইন হলে Diagnostics-এ ONREQ/NEXT লাইন আসবে (MakoGate এখন বসে)।
6. লগইন হলে task / credit-score খোলো — পেজ **লোড হতে হবে** (Patch 94-র DNS ফিক্স + এই প্যাচের MakoGate)।
7. Diagnostics এক্সপোর্ট করো — দেখো: (১) `=== MEMORY ===` সেকশনে `:p0` লাইনে WARN মার্কার আছে কিনা; (২) WATCHDOG লাইন আছে কিনা; (৩) Patch 94-র `dns=` লাইন আগের মতোই আছে।

## Patch 95 — `:black` সার্ভার বাঁচানো + NPE-FATAL গার্ড + মেমরি মাপা (mylog #2 + চিরুনি অভিযান Phase 1/2) (2026-12-08)

## সৎ সীমা — প্রথমেই পড়ুন
- **এই প্যাচ vivo PEM-কিল থামাবে না।** mylog #2-তে PEM দুইবার (20:03:10, 20:05:40) চারটা প্রসেসই মেরেছে — `:p0` adj 0 foreground-এ থাকা সত্ত্বেও, Recents লক + background power allow + battery optimization allow থাকা সত্ত্বেও। PEM force-stop foreground service মানে না, তাই Daemon ON করলেও PEM মারবে। এই প্যাচ ঠিক করে নিচের আসল কোড-বাগগুলো (Daemon নোটিফিকেশন ভাঙা, NPE-FATAL, নীরব মৃত্যু, মাপার অভাব) — PEM আর কাঠামোগত মেমরি ডুপ্লিকেট NOT_DONE-তে।

## কেন — mylog #2 + অডিটের প্রমাণ, এক লাইনে
- mylog #2 (2026-12-08 20:03–20:05, vivo, 16,463 লাইন): ০ FATAL, ০ ANR — আবারও কোড ক্র্যাশ নয়; PEM-ই খুনি, দুইবার। দ্বিতীয় উইন্ডো পুরো দেখা যায়: রিলঞ্চ 20:03:13, Mako MainActivity resumed 20:03:18, মরার ১ সেকেন্ড আগেও `:p0` ফাইল I/O করছিল (Pine getFilesDir/File.exists), ২ মিনিট ২২ সেকেন্ড লগইন স্পিনের পর PEM। `:p0` ৭৮১→৮২৩MB, গ্রুপ ১.২৩→১.৩২GB।
- চিরুনি অভিযান Phase 1+2 (সোর্স zip, ১০৫৭ ফাইল, read-only): F1 — `:black`-এর কোনো সুরক্ষা নেই (Daemon ডিফল্ট OFF, unstable provider); F2 — মেমরি কাঠামোগত (প্রতি `:pN`-এ পুরো রানটাইমের ডুপ্লিকেট, largeHeap নেই, আর থাকলেও কাজ করত না — নেটিভ PSS); F3 — watchdog/restart নেই, binderDied শুধু null করে, RemoteException গিলে null — নীরব স্পিন। আর Phase 2-র সতর্কবার্তা: Phase 1-র মতো Daemon ON করলে `:black` সঙ্গে সঙ্গে `Bad notification for startForeground`-এ মরত — নোটিফিকেশনে icon/title/text ছিল না। তাই Patch 95-এ নোটিফিকেশন ঠিক করা হয়েছে সবার আগে।

## কী বদলানো হয়েছে (ফাইল ধরে)
- `Bcore/.../core/system/DaemonService.java` — **মূল ফিক্স (A):** builder-এ `.setSmallIcon(R.drawable.ic_launcher)` (Bcore-র নিজের res/drawable/ic_launcher.png, নতুন রিসোর্স নয়), `.setContentTitle("CloneLab")`, `.setContentText("Running in background")`, `.setOngoing(true)`; `DaemonInnerService`-র `nm.cancel(NOTIFY_ID)` লুকানোর ট্রিক তোলা (InnerService এখন শুধু start হয়ে stopSelf করে — ক্লাস রাখা হয়েছে কারণ manifest-এ declared); `NOTIFY_ID` `hostPkg.hashCode()` (ProxyService-র সাথে ভাগ করা হতো) → fixed constant `0xDAE001`। চ্যানেল নতুন করে তৈরি করিনি — `BlackBoxCore.initNotificationManager()` (`doAttachBaseContext`, Daemon শুরুর আগে) ঠিক একই `<pkg>.blackbox_core` চ্যানেল তৈরি করে (কোড পড়ে যাচাই করা)।
- `app/.../view/main/BlackBoxLoader.kt:39` — **(B):** Daemon ডিফল্ট `false` → `true` (এক শব্দের বদল)। Settings টগল (`SettingFragment.kt:74-78`) যেমন আছে তেমনই — ইউজার চাইলে বন্ধ করতে পারবে; আগে থেকে `false` সেভ করা থাকলে সেই মানই থাকবে।
- `Bcore/.../blackbox/BlackBoxCore.java` — **(C+D):** `getService()`-এ null-Bundle গার্ড (`ProviderCall.callSafely()` null দিলে `Slog.e` + null ফেরত, `BundleCompat.getBinder(null)`-র NPE আর নয়) + null-binder গার্ড; null binder `mServices`-এ ক্যাশ হয় না (পরের কলে আবার fetch)। `:350`-র `isBinderAlive()` চেক রাখা হয়েছে। `startLogcat()`-র খালি catch-এ `Slog.e`।
- `Bcore/.../core/system/BProcessManagerService.java` — **(C, সার্ভার-দিক):** `initAppProcessL`-এ null init Bundle গার্ড (`Log.e` + `return false`) — ক্লায়েন্ট উত্তর দেওয়ার আগেই মরলে `BundleCompat.getBinder(null)`-র NPE-তে `:black` নিজেই মরত।
- `Bcore/.../fake/frameworks/BPackageManager.java` — **(C, হট-পথ):** `getApplicationInfo` + `getPackageInfo`-তে null-service গার্ড — `:black` মরা অবস্থায় `getService()` null দেয়, dereference করলে NPE উঠত যা `catch (RemoteException)` ধরে না; এখন null ফেরত যায় (BActivityThread-র Patch 59 গার্ড null return সামলায়)।
- `Bcore/.../fake/frameworks/BAccountManager.java` — **(C, হট-পথ):** `getAccountsForPackage`, `getAccountsByTypeForPackage`, `getAccountsAsUser`, `getAccountByTypeAndFeatures`, `getAccountsByFeatures` — একই null-service গার্ড (void মেথড দুটো no-op ফেরে)।
- `Bcore/.../app/BActivityThread.java` — **(E):** ৭টা খালি catch-এ এক লাইনের `Slog.e/w`: `initProcess` binderDied re-link, `CrashHandler.create`, `waitForNativeLibs`, `installProviders` (providerInfo dereference না করে), `loadXposed` onPackageLoad, `rescanIOHook` দুই জায়গায়। আচরণ বদলায়নি, শুধু লগ।
- `Bcore/.../fake/hook/WebViewUserAgentHook.java:172`, `.../utils/WebViewRendererSlots.java:106`, `.../core/system/pm/PackageManagerCompat.java:70`, `.../fake/service/IConnectivityManagerProxy.java:419, :423` — **(E):** খালি catch-এ `Slog.w`/`Log.w` (IConnectivityManagerProxy ফাইলের কনভেনশন `Log` বলে সেখানে `Log.w`) — Patch 94-র DNS add ব্যর্থ হলে gateway-only + লগ।
- `Bcore/.../utils/WebViewRendererSlots.java` — **(J):** ৫ম রেন্ডারারের সংঘর্ষের দাবি সত্যি (slot 9, index ≥ 4 → mapped ≥ 40 = POOL) — আসল ফিক্স সম্ভব নয় (পুল ঠিক ৪০-এ পূর্ণ, ফাঁকা স্লট নেই), তাই overflow-এ আগের মতো null ফেরে কিন্তু এখন `Slog.w` লগ করে (আগে নীরবে হতো)।
- `Bcore/.../app/HookAudit.java` — **(H):** `sSeen`/`sSeenFailedStats` আনবাউন্ডেড ম্যাপে ক্যাপ — `MAX_DEDUP_ENTRIES = 1000`, ছাড়ালে clear (শুধু dedup উইন্ডো রিসেট, পরিসংখ্যান হারায় না)।
- `Bcore/src/main/AndroidManifest.xml:1439-1443` — **(F):** `ProxyPendingActivity$P49`-র `android:process=":p48"` → `":p49"` (৫০টা এন্ট্রি মিলিয়ে দেখা — শুধু এটাই ভুল ছিল)।
- `Bcore/src/main/cpp/Hook/MakoGateHook.cpp` (+ `.h` কমেন্ট) — **(G):** watcher শুধু main guest প্রসেসে — `install()`-এর গোড়ায় `/proc/self/cmdline` (argv[0]) পড়ে `com.matchu.machat`-এর সাথে মেলায়; সেকেন্ডারি প্রসেস (যেমন `:remote`) `mako.Gate.libapp` SKIPPED রেকর্ড করে watcher চালায় না। argv[0] আগেই সেট হয় (`VirtualRuntime.setupRuntime()` `:524` → `setArgV0`, install `:599`-এর আগে — কোড পড়ে যাচাই করা); cmdline পড়া না গেলে fail-OPEN (পুরোনো আচরণ)। JNI সিগনেচার বদলায়নি। **C++ বদল আনকম্পাইলড** (এই VM-এ C++ কম্পাইল হয় না)।
- `Bcore/.../proxy/ProxyService.java` — **(K):** `onStartCommand` `START_NOT_STICKY` → `START_STICKY`। STICKY রিস্টার্টে null intent আসে — `AppServiceDispatcher.onStartCommand` (`:78-82`) null intent সহ্য করে (`START_NOT_STICKY` ফেরত), তাই রিস্টার্টে ক্র্যাশ হবে না (কোড পড়ে যাচাই করা)।
- `app/.../util/MemorySampler.kt` (নতুন, ১৯৮ লাইন) + `app/.../app/App.kt` + `app/.../view/setting/LogsActivity.kt` — **(L, ডায়াগনস্টিক, ফিক্স নয়):** ৫-সেকেন্ড PSS স্যাম্পলার — শুধু `ActivityManager.getProcessMemoryInfo()` (binder API), `/proc/meminfo` কখনো নয়; শুধু main প্রসেস থেকে, শুধু ক্লোন চললে লেখে; `filesDir/diagnostics/memory.log` রিং বাফার (১২৮KB); Diagnostics এক্সপোর্টে `=== MEMORY ===` সেকশন (LIVE TRACE-এর পর)। কোনো tick ব্যর্থ হলে নীরবে গোনে, টানা ৩ বার ব্যর্থ হলে নিজে থামে — কখনো throw করে না।
- `app/.../util/BlackWatchdog.kt` (নতুন, ১৪৫ লাইন) + `App.kt` — **(M, ডায়াগনস্টিক, ফিক্স নয়):** `:black` watchdog — ৩০-সেকেন্ড পোলিং, `isBinderAlive()` চেক, মৃত হলে একবার টোস্ট (`:black server is not responding — restart CloneLab`) + AppLogger `WATCHDOG` লাইন। App-level (MainActivity-bound হলে ক্লোন foreground-এ থাকলে onPause-এ ঘুমিয়ে যেত — ঠিক সেই সময়েই দরকার); শুধু ক্লোন চললে binder চেক করে, না চললে শুধু skip করে; পুরো tick try/catch-এ মোড়া। টোস্ট best-effort (ব্যাকগ্রাউন্ড টোস্ট সিস্টেম ফেলে দিতে পারে) — AppLogger লাইনই নির্ভরযোগ্য রেকর্ড।
- **ছোঁয়া হয়নি (ইচ্ছাকৃত):** `MainActivity.kt` (watchdog App-level-এ সরানো হয়েছে বলে আগের মতোই আছে), `ProxyJobService.java`, `BProcessManagerService.java`-র bpid অ্যালোকেটর (I — রেস প্রমাণিত হয়নি), Patch 94-র DNS হাঙ্ক, Patch 93-র callback/loadUrl হুক, Patch 92-র strip, Patch 91-র ছাড়/সেফটি-নেট, Patch 90-র প্রি-ইনস্টল, Mako API পথ, Mojo/IPC কোড।

## ফোনে যাচাই করার তালিকা
1. জিপ আপলোড করো — সবুজ **extract-triggered** GitHub Actions বিল্ড দেখো (upload-triggered রানের সবুজ বিল্ড প্রমাণ নয়)।
2. নতুন CloneLab ইনস্টল করো, "Photos and videos" পারমিশন আবার দাও, CloneLab রিস্টার্ট করো।
3. **Daemon নোটিফিকেশন দেখতে হবে:** CloneLab চালু করলেই নোটিফিকেশন শেডে "CloneLab — Running in background" স্থায়ী নোটিফিকেশন থাকবে। এটাই প্রমাণ Daemon ON হয়েছে আর `Bad notification` ক্র্যাশ হয়নি। নোটিফিকেশন না থাকলে বা `:black` মারা গেলে প্যাচ লাগেনি।
4. Mako খোলো, লগইন করো — **সৎ প্রত্যাশা:** vivo PEM আবারও মারতে পারে (এই প্যাচ PEM থামায় না)। যা দেখতে হবে: (১) লগইন স্পিনের সময় `:black` আগের চেয়ে টিকে থাকে কিনা (pruner-কিল কমে কিনা); (২) কোনো `Bad notification` / FATAL নেই; (৩) `:black` মরলে টোস্ট আসে কিনা (watchdog)।
5. Diagnostics এক্সপোর্ট করো — দেখো: (১) `=== MEMORY ===` সেকশন আছে, প্রতি ৫ সেকেন্ডে `main` / `:black` / `:p0` / `:p1` PSS লাইন (মরার আগে `:p0` কত ছিল, সেটা এখন জানা যাবে); (২) `WATCHDOG` লাইন আছে কিনা; (৩) Patch 94-র `dns=` লাইন আগের মতোই আছে।

## Patch 94 — ফেক LinkProperties/DhcpInfo-তে আসল DNS সার্ভার ফেরত (Diagnostics #30) (2026-12-08)

## কেন — Diagnostics #30-র প্রমাণ, এক লাইনে
- Patch 93 প্রমাণিত (#30: callback হুক OK, loadUrl host web.matchu.app দেখা যায়, ০ FATAL) — কিন্তু task/credit-score পেজ এখনো শুধু স্পিনার ঘোরে। #30-র নতুন প্রমাণ: রেন্ডারার প্রসেস (pkg=com.google.android.webview) কখনো `registerNetworkCallback` ডাকে না, কখনো DNS চেষ্টা করে না; কিন্তু তদন্তে দেখা গেল (১) হুক রেন্ডারারে ঠিকই বসে — একই ইনস্টল মেথডের ভাই হুক (getActiveNetwork/getNetworkCapabilities) রেন্ডারারে ফায়ার করে, তাই "হুক বসে না" ভুল; (২) রেন্ডারারের কাজই নেটওয়ার্ক দেখা নয় — নেটওয়ার্ক স্ট্যাক নেটওয়ার্ক সার্ভিসে/অ্যাপ প্রসেসে থাকে; (৩) প্রথম loadUrl-এর (16:47:52) পরেই অ্যাপ প্রসেস থেকে DNS + TCP connect হয়েছে (web.matchu.app → 13.35.20.42:443), কিন্তু পেজ রেন্ডার হয়নি; (৪) `my_connect`/`my_getaddrinfo` নেটিভ হুক শুধু পাস-থ্রু (লগ ছাড়া কিছু করে না); (৫) Mojo FD ভাঙে না — `AppServiceDispatcher.onBind` আসল Chromium সার্ভিসের binder-ই সরাসরি ফেরত দেয়। **তাহলে কনটেইনার নেটওয়ার্কে আচরণগতভাবে কী বদলায়? শুধু একটা জিনিস — DNS।** Patch 21 থেকে ফেক LinkProperties আসল DNS সার্ভার মুছে শুধু [gateway] বসাত, আর DhcpInfo-ও dns1/dns2 = gateway বসাত। Chromium-এর নিজের রিজলভার DNS পড়ে LinkProperties থেকে (সিস্টেম রিজলভারের net.dns* থেকে নয়) — তাই গেটওয়ে DNS না দিলে ক্লোনের রিজলভার আসল ফোনের মতো কাজ করে না, অথচ getaddrinfo (আসল net.dns*) ঠিকই চলে: ঠিক #30-র চিত্র (Mako-র নিজের নেটওয়ার্ক ঠিক, WebView পেজ আটকে, Chromium-এর DoH চেষ্টা পৌঁছানো যায় না এমন IPv6 DNS-এ গিয়ে errno=101 খায়)। **মূল কারণ (এলিমিনেশনে প্রমাণিত):** কনটেইনারের নেটওয়ার্ক-আচরণের বদলগুলোর মধ্যে শুধু DNS ফেকটাই আচরণগত — বাকি সব হুক log-only/passthrough (কোড পড়ে যাচাই করা)।

## কী বদলানো হয়েছে (ফাইল ধরে)
- `Bcore/.../fake/service/IConnectivityManagerProxy.java` — **মূল ফিক্স:** `fakeLinkProperties()`-এ `setDnsServers(fake, [gateway])` বদলে নতুন হেল্পার `patch94DnsServers(real, gatewayAddr)` — আসল DNS সার্ভারগুলো আগে (আসল ক্রমে, ডুপ্লিকেট ছাড়া), গেটওয়ে শুধু না থাকলে শেষে যোগ করা হয়; আসল তালিকা null/খালি হলে আগের gateway-only আচরণই থাকে। শুধু DNS সার্ভারের ঠিকানা রাখা হয় — link address, route, interface কিছুই ছোঁয়া হয় না, তাই পরিচয় ফাঁস হয় না (সিস্টেম রিজলভার এমনিতেই এই সার্ভারগুলো ব্যবহার করে)। `syntheticLinkProperties()`-তেও একই নিয়ম (আসল DNS আগে, গেটওয়ে শেষে; একটা খারাপ সার্ভার পুরো synthetic মারতে পারবে না — প্রতিটা add আলাদা try/catch)। `FixAttributionSource`-এর `getLinkProperties` কনটেক্সটে এখন `dns=<তালিকা>` যোগ হয় — পরের Diagnostics-এ প্রমাণ হবে কোন DNS দেওয়া হয়েছে। কোনো ব্যর্থতায় gateway-only-তে ফিরে যাওয়া হয় (fail-open)।
- `Bcore/.../fake/service/IWifiManagerProxy.java` — **একই ত্রুটির দ্বিতীয় অর্ধেক:** `GetDhcpInfo` এখন আসল DHCP রিপ্লাই থেকে শুধু dns1/dns2 পড়ে (আসল IP/gateway/server address কখনো ব্যবহার বা ফেরত দেওয়া হয় না — Patch 39-র fail-closed নিয়ম অক্ষত; আসল কল ফেল করলে আগের gateway-only আচরণই থাকে)। dns1 গেটওয়েই থাকে (আগের মতো), dns2-তে আসল প্রাইমারি DNS বসে (থাকলে আর গেটওয়ে থেকে আলাদা হলে)।
- **ছোঁয়া হয়নি (ইচ্ছাকৃত):** Patch 93-র ক্লাস-নাম/loadUrl হুক/WATCHED লাইন, Patch 92-র strip হাঙ্ক, Patch 91-র ছাড়/কার্ভ-আউট/সেফটি-নেট/ক্লাসিফায়ার/ডিডাপ, Patch 90-র per-user প্রি-ইনস্টল/USER_ALL/`BAccountManagerService` বদল, Patch 89-র হোস্ট-ক্র্যাশ ফিক্স/প্রসেস-নাম ডায়াগনস্টিক, Mako API পথ, WebViewFactory হুক (বানানো হয়নি), Mojo/IPC কোড — কিছুই ছোঁয়া হয়নি। `BActivityThread.java`, `HookAudit.java`, `IActivityManagerProxy.java`, `IPackageManagerProxy.java`, `AppSystemEnv.java`, `WebViewUserAgentHook.java`, `AppLogger.kt`, `AppsFragment.kt`, `MainActivity.kt` অপরিবর্তিত।

## ফোনে যাচাই করার তালিকা
1. জিপ আপলোড করো — সবুজ **extract-triggered** GitHub Actions বিল্ড দেখো (upload-triggered রানের সবুজ বিল্ড প্রমাণ নয়)।
2. নতুন CloneLab ইনস্টল করো, "Photos and videos" পারমিশন আবার দাও, CloneLab রিস্টার্ট করো।
3. Mako খোলো — task / credit-score (WebView) সেকশনে ঢোকো, পেজ **লোড হতে হবে** (কনটেন্ট দেখা যাবে, শুধু স্পিনার নয়)।
4. Diagnostics এক্সপোর্ট করো — দেখো: (১) `IConnectivityManagerProxy.getLinkProperties` লাইনে `dns=<আসল সার্ভার,গেটওয়ে>` আছে (ফিক্স লেগেছে); (২) `pkg=com.google.android.webview` বা `com.matchu.machat` থেকে web.matchu.app-এর getaddrinfo/DNS বা নেটওয়ার্ক কল আছে — ফেচ শুরু হয়েছে; (৩) কোনো WebView FATAL নেই।

## Patch 93 — NetworkCallback হুকের ভুল ক্লাস-নাম ঠিক + WebView.loadUrl ডায়াগনস্টিক (Diagnostics #28) (2026-12-08)

## কেন — Diagnostics #28-র প্রমাণ, এক লাইনে
- Patch 92 প্রমাণিত (#28: ০ BIND_EXTERNAL_SERVICE, ০ FATAL, রেন্ডারার non-isolated চলে) — কিন্তু Mako-র task/credit-score পেজ এখনো শুধু স্পিনার ঘোরে, "poor network" আসে না। #28-এ `NetworkCallback` হুকের জন্য শুধু SKIPPED লাইন — Chromium আদৌ `registerNetworkCallback` ডাকে কিনা, সেটা ডায়াগনস্টিকে দেখাই যাচ্ছিল না। **মূল কারণ (প্রমাণিত):** P55 থেকে কোডটা ভুল নাম খুঁজছিল — `android.net.NetworkCallback` নামে কোনো টপ-লেভেল ক্লাসই নেই; আসল ক্লাসটা নেস্টেড `android.net.ConnectivityManager$NetworkCallback`। Android SDK-র প্রমাণ: API 35 `android.jar`-এ `android/net/ConnectivityManager$NetworkCallback.class` আছে, `android/net/NetworkCallback.class` নেই। তাই তিনটে রেজোলিউশন পথই (caller forName, boot forName, আর মেথড-সিগনেচার থেকে খোঁজা — যেটা `getName()`-কে ভুল স্ট্রিংয়ের সাথে মেলাত) চিরকাল ফেল করেছে, আর Pine হুক কখনো বসেনি।

## কী বদলানো হয়েছে (ফাইল ধরে)
- `Bcore/.../app/BActivityThread.java` — **(১) ক্লাস-নাম ঠিক:** নতুন কনস্ট্যান্ট `NETWORK_CALLBACK_CLASS_NAME = "android.net.ConnectivityManager$NetworkCallback"` (Patch 93 কমেন্টসহ — SDK প্রমাণ লেখা আছে); caller forName, boot forName, মেথড-ডেরিভেশনের `getName()` তুলনা, আর HookAudit ERROR স্ট্রিং — সব জায়গায় ভুল নামের বদলে এই কনস্ট্যান্ট। P56/P87-র ভুল দাবি করা কমেন্টে সংক্ষিপ্ত Patch 93 সংশোধনী নোট যোগ করা হয়েছে, পুরোনো কমেন্ট-ইতিহাস মুছে ফেলা হয়নি। `Class<?> networkCallbackClass = null;` আগের মতোই NON-final (P56-র শিক্ষা); তিন-পথের কাঠামো, P59 প্রোব, HookHealth OK/SKIPPED শাখা — সব যেমন ছিল তেমনই আছে। হুকের চুক্তি বদলায়নি: log-only beforeCall, callback অবজেক্ট কখনো wrap করা হয় না। **(২) নতুন log-only `WebView.loadUrl` হুক (ডায়াগনস্টিক):** `installPatch93WebViewLoadUrlHook()` — `installPatch55NetworkDiagnostics()` থেকে `installPatch55NetworkCallbackHooks()`-এর ঠিক পরেই ডাকা হয়। `loadUrl(String)` আর `loadUrl(String, Map)` — দুটো overload-ই আলাদা try/catch-এ খোঁজা হয় (না থাকলে নীরবে স্কিপ); beforeCall-এ শুধু পেজের HOST লগ হয় (`android.net.Uri.parse(url).getHost()` — পার্স না হলে "unparseable"), পুরো URL/পাথ/কোয়েরি কখনো লগ হয় না (socket হুকের মতোই host-শুধু নিয়ম)। beforeCall কখনো throw করে না — লগিং try/catch-এর ভিতরে, ব্যতিক্রম হলে ERROR LiveTrace লাইন। অন্তত একটা overload হুক হলে HookHealth OK (`net.WebView.loadUrl`), না হলে SKIPPED। args বদলানো হয় না, কিছু wrap/block করা হয় না।
- `Bcore/.../app/HookAudit.java` — WATCHED সেটে Connectivity সেকশনে `getLinkProperties`-এর ঠিক পরে যোগ: `registerNetworkCallback`, `registerDefaultNetworkCallback`, `unregisterNetworkCallback` (Patch 93 কমেন্টসহ)। Binder প্রক্সি এখন এই কলগুলো result/error-সহ লগ করবে — দ্বিতীয় ভিজিবিলিটি চ্যানেল: আসল সার্ভিস রেজিস্ট্রেশন মানে কিনা, সেটা Pine হুকের পাশাপাশি দেখা যাবে।
- **সততার সাথে:** নাম ঠিক করলে হুকের ভিজিবিলিটি ফেরে — Chromium-এর আচরণ এতে একটুও বদলায় না। পেজ আটকে থাকার আসল কারণ #28 থেকে এখনো প্রমাণিত নয় (sync কোয়েরি চলে, প্রক্সি কিছু নেই, বিকেলে কোনো DNS নেই, Mako Dart নিষ্ক্রিয়) — পরের এক্সপোর্টে নতুন ভিজিবিলিটি (callback রেজিস্ট্রেশন লাইন + Binder result + loadUrl host লাইন) সেটাই ঠিক করবে। **ছোঁয়া হয়নি (ইচ্ছাকৃত):** Patch 92-র strip হাঙ্ক, Patch 91-র ছাড়/কার্ভ-আউট/সেফটি-নেট/ক্লাসিফায়ার/ডিডাপ, Patch 90-র বদল, Patch 89-র হোস্ট-ক্র্যাশ ফিক্স/প্রসেস-নাম ডায়াগনস্টিক, Mako API পথ — কিছুই ছোঁয়া হয়নি। `AppSystemEnv.java`, `WebViewUserAgentHook.java`, `AppLogger.kt`, `AppsFragment.kt`, `MainActivity.kt`, `IActivityManagerProxy.java`, `IPackageManagerProxy.java` অপরিবর্তিত।

## ফোনে যাচাই করার তালিকা
1. জিপ আপলোড করো — সবুজ **extract-triggered** GitHub Actions বিল্ড দেখো (upload-triggered রানের সবুজ বিল্ড প্রমাণ নয়)।
2. নতুন CloneLab ইনস্টল করো, "Photos and videos" পারমিশন আবার দাও, CloneLab রিস্টার্ট করো।
3. Mako খোলো — task / credit-score (WebView) সেকশনে ঢোকো।
4. Diagnostics এক্সপোর্ট করো — দেখো: (১) callback ERROR লাইন আর নেই, HookHealth-এ `net.ConnectivityManager.callbacks` OK; (২) `Net.ConnectivityManager.callback` রেজিস্ট্রেশন লাইন আছে (টাইমস্ট্যাম্পসহ) — Chromium রেজিস্টার করে; (৩) `IConnectivityManagerProxy.registerNetworkCallback` লাইন আছে, ok=OK (আসল সার্ভিস মেনেছে) বা রিজেক্ট করলে এরর; (৪) `Net.WebView.loadUrl` লাইনে পেজের host আছে — Mako নেভিগেট করেছে; (৫) ওই host-এর জন্য `pkg=com.google.android.webview` বা `com.matchu.machat` থেকে getaddrinfo/DNS লাইন আছে — ফেচ শুরু হয়েছে; (৬) কোনো WebView FATAL নেই।

## Patch 92 — Mako WebView রেন্ডারার bind-এর SecurityException ঠিক (Diagnostics #27) (2026-12-08)

## কেন — Diagnostics #27-র প্রমাণ, এক লাইনে
- Patch 91-র ফিক্স কাজ করেছে (#26-র `ApkInfo` NPE আর নেই, webview লাইন এখন `REAL`), কিন্তু Mako আবার ৩ বার একইভাবে ভেঙেছে — `Chrome_ProcessLauncherThread`-এ `SecurityException: BIND_EXTERNAL_SERVICE failed, ComponentInfo{com.clonelab.app/top.niunaijun.blackbox.proxy.ProxyService$P1} is not an externalService`। Chromium রেন্ডারার `bindIsolatedService` দিয়ে বাঁধে, আর BlackBox সেই bind-কে ProxyService$P1 স্টাবে ঘুরিয়ে দিলেও ফ্ল্যাগের `BIND_EXTERNAL_SERVICE` বিটটা যেমন ছিল তেমনই পাঠিয়ে দিত — তাই আসল AMS স্টাবটাকে externalService ঘোষণা না থাকায় প্রত্যাখ্যান করত।

## কী বদলানো হয়েছে (ফাইল ধরে)
- `Bcore/.../fake/service/IActivityManagerProxy.java` — **মূল ফিক্স, একটাই হাঙ্ক (`BindService.hook()`-এর একদম উপরে, `:317-338`):** bind-এর ফ্ল্যাগ আর্গুমেন্ট (`args[5]`) থেকে `Context.BIND_EXTERNAL_SERVICE` বিট (`0x80000000`) ছেঁটে ফেলা হয় — বিটটা থাকলেই শুধু, না থাকলে কিছুই বদলায় না। হাঙ্কটা হুকের উপরে বলে নিচের দুটো আসল-AMS কল-সাইট (হোস্ট পাস-থ্রু আর প্রক্সি bind) আর `ClassInvocationStub.java:175`-র ফলব্যাক re-invoke — তিনটেতেই ছেঁটা ফ্ল্যাগ যায়। `args[5]` পুরোনো AIDL-এ `Integer` আর API 31+-এ `Long` হয় বলে আসল boxed টাইপটাই রাখা হয়েছে (reflective invoke-এর সিগনেচার মিলতে হবে)। বিট ছেঁটে ফেললে একটা `Log.d` লাইন আসে (`Patch92: stripped BIND_EXTERNAL_SERVICE from bindService flags`) — পরের Diagnostics-এই প্রমাণ হবে ফিক্সটা ফায়ার করেছে। রেন্ডারার এখন `:pN`-এ guest-এর UID-তেই non-isolated চলে (Chromium-এর sandbox isolation রেন্ডারারের জন্য ছাড়া হলো — কনটেইনার মডেলের স্বাভাবিক সীমা, বিস্তারিত NOT_DONE দেখুন)।
- **ছোঁয়া হয়নি (ইচ্ছাকৃত):** ম্যানিফেস্টে ProxyService-কে `android:externalService` ঘোষণা করা হয়নি — সেটা করলে AMS স্টাবটাকে আসল isolated প্রসেসে (আলাদা UID) চালাত, যেখানে `:black` সার্ভারে পৌঁছানো যায় না (`SystemCallProvider` exported=false) বলে `onBind` null দিত, আর ৫০টা স্লটের সবকটাতেই লাগত। WebViewFactory হুক বানানো হয়নি; `WebViewRendererSlots`, `unbindService`, `isEnable()` ছোঁয়া হয়নি; `BindServiceInstance.beforeHook`-এর `args[6]` (instanceName) null করা যেমন ছিল তেমনই আছে; Patch 88, Patch 89-র হোস্ট-ক্র্যাশ ফিক্স/প্রসেস-নাম ডায়াগনস্টিক, Patch 90-র per-user প্রি-ইনস্টল/USER_ALL/`BAccountManagerService` বদল, Patch 91-র ছাড়/কার্ভ-আউট/সেফটি-নেট/ক্লাসিফায়ার/ডিডাপ বদল, Mako API পথ, NetworkCallback (SKIPPED-ই আছে) — কিছুই ছোঁয়া হয়নি। `BActivityThread.java` এই জিপে নেই; `AppSystemEnv.java`, `WebViewUserAgentHook.java`, `AppLogger.kt`, `AppsFragment.kt`, `MainActivity.kt` অপরিবর্তিত।

## ফোনে যাচাই করার তালিকা
1. জিপ আপলোড করো — সবুজ **extract-triggered** GitHub Actions বিল্ড দেখো (upload-triggered রানের সবুজ বিল্ড প্রমাণ নয়)।
2. নতুন CloneLab ইনস্টল করো, "Photos and videos" পারমিশন আবার দাও, CloneLab রিস্টার্ট করো।
3. Mako খোলো — **ক্র্যাশ করবে না** — task / credit-score (WebView) সেকশনে ঢোকো, লোড হতে হবে।
4. Diagnostics এক্সপোর্ট করো — দেখো: কোনো WebView FATAL নেই; `BIND_EXTERNAL_SERVICE` SecurityException আর নেই; `Patch92: stripped BIND_EXTERNAL_SERVICE` লগ লাইন আছে (ফিক্স ফায়ার করেছে); আর Mako-র API রিকোয়েস্টে ONREQ/NEXT > 0 (আগের মতো সার্ভারে পৌঁছাচ্ছে)।

## Patch 91 — Mako স্টার্টআপ ক্র্যাশের null ঠিক + PROFILE লেবেলের ভুল ঠিক (Diagnostics #26) (2026-12-08)

## কেন — Diagnostics #26-র প্রমাণ, এক লাইনে
- Mako চালু হতেই `CrAsyncTask #3`-তে `ApkInfo` NullPointerException (`PackageInfo.getLongVersionCode()` null-এর উপর) — Chromium WebView চালু করার সময় নিজের embedding অ্যাপের প্যাকেজটাই `getPackageInfo(নাম, flags 0)` দিয়ে জিজ্ঞাসা করে, আর উত্তর null পেয়ে ভাঙে। আর `getPackageInfo` লাইনে `PROFILE` লেখা ছিল — সেটা আসল নকল নয়, অডিটের লেবেল-ভুল (classifier artifact): Patch 90-র প্রি-ইনস্টল ভার্চুয়াল WebView রেকর্ড বানানোর পর ভার্সন মিললেই ক্লাসিফায়ার `PROFILE` বলে, আসল হোস্ট রেকর্ড হলেও।

## কী বদলানো হয়েছে (ফাইল ধরে)
- `Bcore/.../fake/service/IPackageManagerProxy.java` — **ক্র্যাশের null বন্ধ (মূল ফিক্স):** (১) `GetPackageInfo`-তে `HookAudit.setCallContext("pkg=... flags=...")` এখন হুকের একদম উপরে (`:226`) — হোস্ট-প্যাকেজ deny-র আগেই, তাই deny/ছাড়/null — সব পথেই ডায়াগনস্টিকে কোন প্যাকেজ জিজ্ঞাসা করা হয়েছে লেখা থাকবে (আগে deny আগেই ফিরত, তাই #26-র null লাইনে প্যাকেজের নাম ছিল না)। (২) Chromium ছাড় (`:248`): জিজ্ঞাসা করা প্যাকেজ হোস্ট প্যাকেজ (`com.clonelab.app`) হলেও, কল স্ট্যাকে `org.chromium.*` ফ্রেম থাকলে deny স্কিপ করে — ভার্চুয়াল PM-এর হোস্ট শাখা তখন আসল হোস্ট রেকর্ড ফেরত দেয়। নতুন হেল্পার `isChromiumInitCaller()` (`:114`) স্ট্যাক স্ক্যান করে, ভুল হলে false ধরে deny বহাল থাকে; deny মুছে ফেলা হয়নি — Chromium নয় এমন সব কলার আগের মতোই null পায়। (৩) শেষ-উপায় সেফটি নেট (`:368`): শেষ `return null`-এর আগে, জিজ্ঞাসা করা প্যাকেজ নিজের অ্যাপের প্যাকেজ (`com.matchu.machat`) হলে হোস্ট PM-কে সরাসরি একবার জিজ্ঞাসা করে — ভার্চুয়াল লুকআপ কোনো কারণে মিস করলেও হোস্টে ওই অ্যাপ থাকলে আসল রেকর্ড মেলে। (৪) `GetApplicationInfo`-তেও একই তিনটি: উপরে context (`:531`), WebView/Trichrome ছাড় হুকের শুরুতেই (`:535` — আগে এখানে শুধু নকল-বাদ ছিল, সরাসরি হোস্ট-ছাড় ছিল না), Chromium ছাড় (`:559`), নিজের-প্যাকেজ নেট (`:617`)। আগের top exemption, P53/কমন নকল-গার্ড, হোস্ট-ভিজিবল ফল-থ্রু — সব যেমন ছিল তেমনই আছে।
- `Bcore/.../core/env/AppSystemEnv.java` — **Trichrome-এর দ্বিতীয় আসল পথ (`:127-130`):** ৪টা Trichrome নাম (`com.google.android.trichrome_library`, `.beta`, `.dev`, `.canary`) `sSystemPackages`-এ যোগ হয়েছে — আগে Trichrome এখানে ছিল না, তাই `isHostVisiblePackage` false হতো আর হোস্ট-ভিজিবল ফল-থ্রু কখনো চলত না। এখন ফল-থ্রু Trichrome-এর জন্য দ্বিতীয় আসল পথ। কনজিউমার যাচাই করা হয়েছে: `sSystemPackages` শুধু `isOpenPackage()` পড়ে — যার কলার `isHostVisiblePackage()` (PM ফল-থ্রু + ProfileFakeCheck ডায়াগনস্টিক) আর resolveIntent/resolveService/startService/bindService-এর পাস-থ্রু গেট; Trichrome-এর কোনো activity/service/intent-filter নেই, তাই নতুন কিছু resolve/লঞ্চ হয় না; ইনস্টল-লিস্টে WebView+Trichrome আগেই `isWebViewPackage` দিয়ে লুকানো (`BPackageManagerService`), তাই নতুন করে কিছু দেখাও যায় না।
- `Bcore/.../app/HookAudit.java` — **(১) ক্লাসিফায়ার ফিক্স (`:723-741`):** `matchesProfile()`-এর `getPackageInfo` শাখায় ভার্সন মেলানোর আগেই দেখা হয় — WebView প্যাকেজের ফেরত রেকর্ডে `FLAG_INSTALLED` থাকলে সেটা আসল হোস্ট রেকর্ড, `PROFILE` নয় (`return false`)। ভার্চুয়াল রেকর্ডে কখনো `FLAG_INSTALLED` থাকে না, তাই সেটা আগের মতোই ভার্সন মিলে `PROFILE` পড়ে; P53 নকলও আগের মতোই `expected==null` শাখায় `PROFILE` পড়ে। **(২) ডিডাপ ফিক্স (`:349, :382, :1110`):** ডিডাপ কি এখন `user|কলার-প্যাকেজ|api|জিজ্ঞাসা-করা-প্যাকেজ-context` — আগে শুধু `user|কলার-প্যাকেজ|api` ছিল, তাই একই সোর্সের (যেমন EMPTY) আগের লাইন ভিন্ন প্যাকেজের পরের null লাইন গিলে ফেলত। একই প্যাকেজের একই সোর্সের বারবার কল আগের মতোই এক লাইনে ডিডাপ হয়; `recordPine` কলারদের context নেই, তাদের কি বদলায়নি।
- **ছোঁয়া হয়নি (ইচ্ছাকৃত):** WebViewFactory হুক বানানো হয়নি; Patch 88, Patch 89-র হোস্ট-ক্র্যাশ ফিক্স/প্রসেস-নাম ডায়াগনস্টিক, Patch 90-র per-user প্রি-ইনস্টল/USER_ALL/`BAccountManagerService` বদল, Mako API পথ, NetworkCallback — কিছুই ছোঁয়া হয়নি। `BActivityThread.java` এই জিপে নেই; `WebViewUserAgentHook.java`, `AppLogger.kt`, `AppsFragment.kt`, `MainActivity.kt` অপরিবর্তিত।

## ফোনে যাচাই করার তালিকা
1. জিপ আপলোড করো — সবুজ **extract-triggered** GitHub Actions বিল্ড দেখো (upload-triggered রানের সবুজ বিল্ড প্রমাণ নয়)।
2. নতুন CloneLab ইনস্টল করো, "Photos and videos" পারমিশন আবার দাও, CloneLab রিস্টার্ট করো।
3. Mako খোলো — **ক্র্যাশ করবে না** — task / credit-score (WebView) সেকশনে ঢোকো, লোড হতে হবে।
4. Diagnostics এক্সপোর্ট করো — দেখো: কোনো WebView FATAL নেই; `getPackageInfo` webview লাইন এখন `REAL` (আগে ভুল করে `PROFILE` ছিল); আর কোনো null `getPackageInfo` লাইন থাকলে তাতে এখন `pkg=<নাম> flags=<সংখ্যা>` লেখা থাকবে — কোন প্যাকেজের null, সেটা আর অজানা থাকবে না।

## Patch 90 — WebView আসলেই ঠিক (Patch 89-র ভুলের মূল কারণ ধরে) (2026-12-07)

## কেন — Diagnostics #25-র প্রমাণ
- Patch 89 ইনস্টল করা অবস্থাতেই Mako-র WebView আবার `MissingWebViewPackageException: Current WebView Package (com.google.android.webview) is not installed for the current user` দিয়েছে (২০:৩০:৫৫, ৫ বার)। লগে Patch 89-র প্রসেস-নাম ডায়াগনস্টিক আছে (ইনস্টল সত্যিই চলছে), কিন্তু `getPackageInfo` এখনো P53-র নকল ফেরত দিচ্ছে (লাইন ৪১৩: v124.0.6562.72, "profile fake") — আসল রেকর্ড নয়।
- **Patch 89 কেন ফেল করেছে — এক লাইনে:** `BlackBoxSystem.startup()` WebView ইনস্টল করেছে `USER_ALL` (-1) ইউজারে, আসল ইউজার 0-তে নয়; আর `BPackageSettings.readUserState()`-এর `USER_ALL → installed=true` মিথ্যা গার্ডকে চিরকাল "ইনস্টল আছে" বলিয়েছে, তাই ইনস্টল আর কখনো রিট্রাই হয়নি।
- **মূল কারণ ১ (প্রি-ইনস্টল):** `BlackBoxSystem.startup()` (`BlackBoxSystem.java:77-88`) `installPackageAsUser(..., USER_ALL)` ডাকে; `BUserHandle.USER_ALL = -1` (`BUserHandle.java:38`); কোনো কোড -1-কে আসল ইউজারে ভাঙে না। `BPackageManagerService.java:777` `installed=true` শুধু `-1` কি-তে জমা করে। Mako ইউজার 0-তে চলে, তাই তার লুকআপ null পায়। তার উপর `BPackageSettings.java:84-86` `USER_ALL` জিজ্ঞাসায় `installed=true` জোর করে বসাত, তাই পরের প্রতিটা রানে গার্ড `isInstalled(pkg, USER_ALL)` true পেয়ে ইনস্টল চিরকাল স্কিপ করত। এই পথে কোনো লগও ছিল না (InstallResult ফেলে দেওয়া হতো, শুধু NameNotFoundException ধরা হতো) — তাই নীরবে ফেল করেছে।
- **মূল কারণ ২ (`getPackageInfo` এখনো নকল):** `IPackageManagerProxy.GetPackageInfo` (`IPackageManagerProxy.java:219, :250-256`) প্রথমে ভার্চুয়াল PM দেখে; null পেলে P53 নকল (`FakeSystemPackages.getFakePackageInfo` — v124.0.6562.72, কাল্পনিক sourceDir `/system/app/WebViewGoogle/WebViewGoogle.apk`, সিগনেচার নেই, metaData নেই, শুধু `FLAG_SYSTEM`) ফেরত দেয় — তারপরের `:254` হোস্ট-ভিজিবল ফল-থ্রু-র আগেই, যেটা আসল হোস্ট রেকর্ডই ফেরত দিত (WebView হোস্ট-ভিজিবল, `AppSystemEnv.java:106, :171`)। Patch 89 এই হুকটা কখনো ছোঁয়নি; `AppSystemEnv`-এ `getPackageInfo` মেথড আদৌ নেই — "আসল রেকর্ড ফেরত দেবে" দাবিটা ভুল ছিল, সেটা আসল ইনস্টলের মাধ্যমে পরোক্ষভাবে হওয়ার কথা ছিল, যা কখনো হয়নি। উল্টো দিকে `GetApplicationInfo` একই প্রক্সিতে (`:454-475`) WebView-কে নকল থেকে আগেই বাদ দিয়ে হোস্টে ফেলে — তাই `getApplicationInfo` আসল, `getPackageInfo` নকল ফেরত দিত। WebViewFactory `getPackageInfo` ব্যবহার করে, তাই নকল পেয়ে ভাঙত (ফোনের Android 15/16 ফ্যাক্টরি `isInstalledPackage` দেখে: `FLAG_INSTALLED` থাকতে হবে, লুকানো নয় — নকল তিন দিকেই ফেল: `FLAG_INSTALLED` নেই, সিগনেচার null, metaData null)।
- **মূল কারণ ৩:** WebViewFactory ক্লোন প্রসেসেই চলে; তার একমাত্র লোড-বহনকারী ইনপুট আনপ্রক্সিড `webviewupdate` সার্ভিস (আগেই আসল প্রোভাইডার ফেরত দেয় — ছোঁয়া হয়নি) আর প্রক্সিড `getPackageInfo`। ফ্যাক্টরি-লেভেল হুক নকলের কাল্পনিক APK পথ থেকে লোড করার মতো প্রোভাইডার বানাতে পারে না — আসল PackageInfo-ই লাগবে।

## কী বদলানো হয়েছে (ফাইল ধরে)
- `Bcore/.../fake/service/IPackageManagerProxy.java` — **প্রধান ফিক্স (A):** `GetPackageInfo`-তে WebView প্যাকেজ (`AppSystemEnv.isWebViewPackage` — ১০টা প্রোভাইডার + Trichrome নাম) হুকের শুরুতেই ছাড় পায় — ভার্চুয়াল PM দেখার আগেই হোস্টের আসল রেকর্ড (`method.invoke`) ফেরত যায় (আসল সিগনেচার, WebViewLibrary metaData, `FLAG_INSTALLED`, আসল sourceDir/nativeLibraryDir)। হোস্টে ওই ভ্যারিয়েন্ট না থাকলে invoke null দেয়, তখন নিচের চেইন চলে — তবে P53 নকল আর জেনেরিক কমন-লিস্ট নকল — দুটোতেই WebView ছাড় দেওয়া আছে (দ্বিতীয় স্তর), তাই উত্তর null ("ইনস্টল নেই") হয়, নকল আর কখনো নয়। `GetApplicationInfo`-তেও WebView ছাড় এখন শুধু `com.google.android.webview` নয়, সব `isWebViewPackage` নামে বাড়ানো হয়েছে (P53 নকল + কমন নকল — দুই জায়গাতেই)।
- `Bcore/.../core/system/BlackBoxSystem.java` — **প্রি-ইনস্টল মেরামত (B):** `startup()` আর `USER_ALL` পাস করে না; আসল ইউজারদের (`BUserManagerService.getUsers()` — id >= 0 ফিল্টার করা) প্রত্যেকের জন্য নতুন `installPreInstallPackagesForUser(userId)` হেল্পার ডাকে। হেল্পার প্রতি প্যাকেজে `isInstalled` গার্ড (আসল ইউজার ধরে), সফল/ব্যর্থ দুই পথেই Slog লেখে (আগে এই পথে শূন্য লগ ছিল), হোস্টে নেই এমন নাম স্কিপ করে।
- `Bcore/.../core/system/pm/BPackageManagerService.java` — **(B):** `installPackageAsUser()`-এ `USER_ALL` এলে সব আসল ইউজারে ভেঙে প্রত্যেকের জন্য ইনস্টল করে (শেষ সফলটা ফেরত, সব ফেল করলে প্রথম এরর); `installPackageAsUserLocked()`-এ `-1` এলে সরাসরি `installError` দিয়ে ফেরত — `createUser(-1)` আর কখনো হয় না। WebView/Trichrome লুকানো (Patch 89-র ৩ জায়গা) যেমন ছিল তেমনই আছে — এই ফাইলের ওই অংশ ছোঁয়া হয়নি।
- `Bcore/.../core/system/pm/BPackageSettings.java` — **(B):** `readUserState()` থেকে `USER_ALL → installed=true` মিথ্যাটা তোলা হয়েছে। এখন `USER_ALL` জিজ্ঞাসা `-1`-এর জমা থাকা স্টেট পড়ে; আসল কলাররা আসল ইউজার ধরে দেখে।
- `Bcore/.../core/system/user/BUserManagerService.java` — **(B):** `createUser()`-এ স্টার্টআপের পরে তৈরি হওয়া ভার্চুয়াল ইউজারকেও প্রি-ইনস্টল প্যাকেজ দেওয়া হয় (হুকটা `createUser()`-এ, `createUserLocked()`-এর ভিতরে নয় — কারণ লকড মেথডটা স্টার্টআপ স্ক্যানের সময়ও `mUserLock` ধরে চলে; স্ক্যানে লোড হওয়া ইউজাররা `startup()`-এর লুপেই পায়)। ইনস্টল লকের বাইরে হয়; ব্যর্থতা লগ হয়, ইউজার তৈরি ব্যর্থ হয় না; `-1` কখনো প্যাকেজ পায় না।
- `Bcore/.../core/system/accounts/BAccountManagerService.java` — **(B-র সুরক্ষা):** `loadAuthenticatorCache()` আর `USER_ALL` দিয়ে `queryIntentServices` করে না (ওটা শুধু মিথ্যার জোরেই সার্ভিস পেত; মিথ্যা তুললে অথেনটিকেটর ক্যাশ খালি আসত)। এখন প্রতিটা আসল ইউজার ধরে জিজ্ঞাসা করে, অ্যাকাউন্ট টাইপ ধরে মার্জ করে — আগের মতোই একবার করে ল্যান্ড করে।
- `Bcore/.../app/HookAudit.java` — **(A-র অডিট):** `getPackageInfo` অডিটে WebView-এর প্রত্যাশিত মান এখন আসল হোস্ট রেকর্ড। `isFakePackageVersion` দিয়ে আর যাচাই করা যায় না — নকলের ভার্সন আসল WebView UA থেকেই পার্স করা, তাই আসল রেকর্ডের versionName/versionCode নকলের সমান হয় (REAL-কে PROFILE ভাবত)। এখন লোড-বহনকারী ফ্ল্যাগ দিয়ে যাচাই: `FLAG_INSTALLED` না থাকলেই নকলের আকার (PROFILE), থাকলে REAL।
- `Bcore/.../app/ProfileFakeCheck.java` — **(A-র সেলফ-চেক):** `checkPackage()` হুকের WebView ছাড়টাই প্রথমে আয়না করে — WebView পেলেই `REAL | host fall-through (Patch 90: WebView is never faked)` লেখে, ভার্চুয়াল-রেকর্ড/নকল শাখায় যাওয়ার আগেই (Patch 90-র প্রি-ইনস্টলের পর ভার্চুয়াল রেকর্ড থাকলেও হুক সেটা ফেরত দেয় না, হোস্ট রেকর্ড দেয়)।
- `getFakePackageInfo` কলার অডিট (সব পথ যাচাই করা): `IPackageManagerProxy:250` (GetPackageInfo — উপরের ছাড় + গার্ড), `IPackageManagerProxy:454` (GetApplicationInfo — আগে থেকেই WebView বাদ ছিল, এখন সব ভ্যারিয়েন্টে বাড়ানো), `ProfileFakeCheck:294` (সেলফ-চেক — হুকের মতোই WebView শাখা আগে), `FakeSystemPackages:250` (ভিতরের তুলনা — শুধু `isFakePackageVersion`-এর ভিতরে; WebView-এর জন্য HookAudit আগেই আলাদা শাখা নেয়, তাই এ পথে WebView নকল আর পৌঁছায় না)। এই ৪টার বাইরে কোডবেসে `getFakePackageInfo`-এর আর কোনো কলার নেই — ক্লোন প্রসেসে WebView নকল ফেরত যাওয়ার আর কোনো পথ নেই।
- **Patch 89-র ফাইলগুলোর অবস্থা:** Patch 89-র ৭টা কোড ফাইলের মধ্যে শুধু **একটাই** বদলানো হয়েছে — `BPackageManagerService.java` (উপরের USER_ALL এক্সপ্যানশন + `-1` প্রত্যাখ্যান; WebView লুকানো অংশ ছোঁয়া হয়নি)। `AppSystemEnv.java`, `WebViewUserAgentHook.java`, `AppLogger.kt`, `AppsFragment.kt`, `MainActivity.kt` — সব অপরিবর্তিত। Patch 89-র হোস্ট-ইনস্টল ক্র্যাশ ফিক্স (`findFragmentByTag`, `isAdded`) আর প্রসেস-নাম ডায়াগনস্টিক যেমন ছিল তেমনই আছে।
- **WebViewFactory হুক (C) — করা হয়নি (ইচ্ছাকৃত):** মূল্যায়ন করে বাদ দেওয়া হয়েছে, NOT_DONE দেখুন। সংক্ষেপে: A-র ফিক্সেই ফ্যাক্টরি আসল PackageInfo পায় — হুক অপ্রয়োজনীয়; আর Android 15/16-এ ফ্যাক্টরির লুকানো API আকার আলাদা, `sProviderInstance`/`sPackageInfo` প্রতি-প্রসেসে ক্যাশ হয় — ভুল হুক প্রথম চেষ্টাতেই প্রসেসটা বিষিয়ে দিতে পারে। কাজ করা পথ ভাঙার ঝুঁকি নেওয়া হয়নি।

## ফোনে যাচাই করার তালিকা
1. জিপ আপলোড করো — সবুজ **extract-triggered** GitHub Actions বিল্ড দেখো (upload-triggered রানের সবুজ বিল্ড প্রমাণ নয়)।
2. নতুন CloneLab ইনস্টল করো, "Photos and videos" পারমিশন আবার দাও, CloneLab রিস্টার্ট করো।
3. Mako খোলো — আগে ঘুরত থাকা task / credit-score (WebView) সেকশনে ঢোকো — লোড হতে হবে, "poor network" আসবে না।
4. Diagnostics এক্সপোর্ট করো — নতুন কোনো WebView ERROR নেই তা দেখো; `PROFILE FAKE CHECK` সেকশনে `com.google.android.webview` লাইন `REAL | host fall-through` হতে হবে (আগে `PROFILE | profile fake` ছিল)। অ্যাপ লগে `P90 pre-install ok: com.google.android.webview (user 0)` লাইন থাকতে হবে।
5. CloneLab-এ একটা APK ইনস্টল করো (Patch 89-র ক্র্যাশ ফিক্স অক্ষত আছে কিনা) আর অ্যাকাউন্ট-যুক্ত অ্যাপে (অথেনটিকেটর ক্যাশ বদলের রিগ্রেশন চেক) লগইন চলে কিনা দেখো।

## Patch 89 — WebView আসলেই ইনস্টল + হোস্ট APK-ইনস্টল ক্র্যাশ + দেরিতে-খোলার ডায়াগনস্টিক (2026-12-07)

## কেন — Diagnostics #22-র প্রমাণ
- Mako-র WebView সেকশনগুলো "poor network" দেখিয়ে ঘুরতেই থাকে; এক্সপোর্টের কয়েক সেকেন্ড আগে (18:59:31) `WebView.ProxyOverride` ERROR: `MissingWebViewPackageException: Current WebView Package (com.google.android.webview) is not installed for the current user`। API পথ সুস্থ ছিল (47 রিকোয়েস্ট, 46 সম্পূর্ণ, ~১ সেকেন্ড, শূন্য DioException) — তাই ঘোরা সেকশনগুলো WebView-এরই ছিল। **মূল কারণ:** ক্লোনের PackageManager WebView-এর জন্য নকল (PROFILE) PackageInfo ফেরত দিত (v124.0.6562.72), তাই অ্যাপ ভাবত WebView আছে — কিন্তু আসল WebViewFactory ভার্চুয়াল ইউজারে প্যাকেজটা ইনস্টল করা না থাকায় লোড করতে পারত না।
- হোস্ট ক্র্যাশ (ব্যবহারকারী নিশ্চিত করেছেন, আসল): `IllegalStateException: Fragment AppsFragment not attached to an activity` — `showLoading(:364)` ← `installApk(:354)` ← `MainActivity$apkPathResult$1.onActivityResult(:198)`। **মূল কারণ:** পিকার থেকে ফেরার সময় ফ্র্যাগমেন্ট ডিটাচড থাকতে পারে (সোয়াইপে FragmentStateAdapter ধ্বংস করে, রিক্রিয়েটে `fragmentList` নতুন কিন্তু কখনো-অ্যাটাচ-হয়নি ইনস্ট্যান্স ধরে রাখে), আর `MainActivity` ওই বাসি `fragmentList[userId]`-কেই বিশ্বাস করত — ভুল ইউজারে ইনস্টলের ঝুঁকিও ছিল।
- দেরিতে খোলা: অ্যাপ লগে ৩টা প্রসেস (১৮:৫৪:৪১, ১৮:৫৪:৪২, ১৮:৫৪:৫০) — প্রতিটা ১ সেকেন্ডের কমে ইনিশিয়ালাইজ হয়; ৮ সেকেন্ডের গ্যাপটা ৩য় প্রসেস শুরু হওয়ার *আগে*, কোডের ভিতরে কিছু আটকে থাকে না। ১ম প্রসেস মেইন, ২য় `:black` সার্ভিস; ৩য় প্রসেসটা কী তা প্রমাণ করা যায়নি (ক্লোন-স্টাব নয়, ডেমন নয়, delayed স্টার্টও নয় — বিস্তারিত NOT_DONE দেখুন) — তাই দেরির কোনো ফিক্স বানানো হয়নি। উইন্ডো নিজে ~১৮:৫৪:৪৩-এই ওঠে — দেরি মনে হলে সেটা হয় অ্যাপের তালিকার স্পিনার, নয়তো প্রথম ফ্রেমের আগেই মেইন প্রসেস রিস্টার্ট।

## কী বদলানো হয়েছে
- `Bcore/.../AppSystemEnv.java`: WebView প্রোভাইডার + Trichrome লাইব্রেরির ১০টা প্যাকেজ (`com.google.android.webview`, `.dev`, `.beta`, `.canary`, `com.android.webview`, `com.huawei.webview`, `com.google.android.trichrome_library` + `.beta`, `.dev`, `.canary`) `sPreInstallPackages`-এ যোগ — CloneLab চালু হলে `BlackBoxSystem.startup()` GMS-এর মতো এগুলো সব ভার্চুয়াল ইউজারে সত্যিই ইনস্টল করে (হোস্টে নেই এমন নাম বাদ যায়)। এখন `getPackageInfo` আসল রেকর্ড (আসল sourceDir / সিগনেচার / ভার্সন) ফেরত দেয়, P53-র নকল আর পৌঁছায় না। নতুন `isWebViewPackage()` মেথড।
- `Bcore/.../BPackageManagerService.java`: GMS প্যাকেজের মতো WebView/Trichrome প্যাকেজগুলোও ইনস্টলড-অ্যাপের তালিকা থেকে লুকানো হয়েছে (৩ জায়গা), যাতে UI-তে চালু করার মতো অ্যাপ হিসেবে না দেখায়।
- `Bcore/.../WebViewUserAgentHook.java` (`applyProxyOverride`): `sProxyOverrideAttempted` ফ্ল্যাগ এখন শুধু সফল হলেই true হয় — আগে প্রোভাইডার লোড ফেল করলেও ফ্ল্যাগ true হয়ে যেত, ফলে একই প্রসেসে পরে সফলভাবে বানানো WebView আর প্রক্সি ওভাররাইড পেত না।
- `app/.../AppsFragment.kt`: `showLoading()` / `hideLoading()` এখন `requireActivity()`-এর বদলে `(activity as? LoadingActivity)?` ব্যবহার করে (ডিটাচড থাকলে কিছুই করে না, ক্র্যাশ করে না); `installApk()`-এ স্পিনার শুধু `isAdded` হলে, ইনস্টল সবসময় চলে।
- `app/.../MainActivity.kt`: `apkPathResult` আর `fragmentList[userId]`-কে বিশ্বাস করে না — `supportFragmentManager.findFragmentByTag("f$userId")` দিয়ে ওই পেজের আসল অ্যাটাচড ফ্র্যাগমেন্ট খুঁজে তাকে দেয়। অ্যাটাচড ফ্র্যাগমেন্ট না থাকলে অ্যাক্টিভিটি নিজেই `AppsViewModel` দিয়ে ইনস্টল চালায় (স্পিনার + টোস্ট সহ) — বেছে নেওয়া APK আর চুপচাপ হারায় না।
- `app/.../AppLogger.kt` (ডায়াগনস্টিক, ফিক্স নয়): "Application process started" লাইনে এখন প্রসেসের নামও লেখা হয় (`/proc/self/cmdline` থেকে) — পরের বার দেরিতে খুললে নতুন লগেই দেখা যাবে কোন প্রসেস দেরি করছে।

## ফোনে যাচাই করার তালিকা
1. সবুজ extract-triggered GitHub Actions বিল্ড (upload-triggered রানের সবুজ বিল্ড প্রমাণ নয়)।
2. Mako খুলে আগে ঘুরত থাকা WebView সেকশনগুলোতে ঢোকো — লোড হতে হবে, "poor network" আসবে না; API সেকশন আগের মতো চলে; নতুন Diagnostics-এ নতুন কোনো WebView ERROR নেই।
3. CloneLab-এ একটা APK বেছে ইনস্টল করো — ক্র্যাশ নেই, ইনস্টল শেষ হয় (টোস্ট আসে)।
4. CloneLab খোলার সময়টা লক্ষ্য করো — দ্রুত মনে হলে জানাও (এই প্যাচে দেরির ফিক্স নেই, শুধু ডায়াগনস্টিক)।

## Patch 87 — Chamet ক্র্যাশ ঠিক (GMS ডেটা ডিরেক্টরি) + NetworkCallback হুক বসা (2026-12-06)

## কেন — Diagnostics #17-র প্রমাণ
- Chamet user 0-তে (FI/Elisa প্রোফাইল) 12:23:58 ইনস্টল, 12:24:00 লঞ্চ, 12:24:05 init — তারপর 12:24:44-এ FATAL: `java.lang.RuntimeException: No data directory found for package com.google.android.gms` (Thread-12, GMS বিজ্ঞাপন SDK `internal.ads.zzbce` → `getSharedPreferences` → `getDataDir`)। পুরোনো :356 NPE আর নেই — এটা নতুন, আলাদা ক্র্যাশ।
- **মূল কারণ ১ (GMS ডেটা ডিরেক্টরি — `BActivityThread.java`):** ভার্চুয়াল PackageManager-এ GMS-এর নকল রেকর্ড আছে (P53), তাই GMS package context তৈরি হয় — কিন্তু ভার্চুয়াল ফাইলসিস্টেমে GMS-এর কোনো ডেটা ডিরেক্টরি নেই, তাই `ContextImpl.getDataDir` ছুড়ে মারে। P72-র `getDataDir` হুক শুধু afterCall — original throw করলে সে কিছু করে না, exception যেমন ছিল তেমনই যায়। ক্র্যাশের আগে SDK ৭ বার `com.google.android.gms.appid.xml` ফাইলটা খুঁজেছে (EMPTY) — সেটা আলাদা অনুপস্থিত ফাইল, ক্র্যাশের কারণ নয়।
- **মূল কারণ ২ (NetworkCallback হুক — একই ফাইল):** `Pine.ConnectivityManager.callbacks` #17-তে 15 বার ERROR — `Class.forName("android.net.NetworkCallback")` থেকে `ClassNotFoundException`, হুক কখনো বসে না। ক্লাসের নাম ঠিক (API 21 থেকে public API); আর একই প্রসেসে একই loader দিয়ে `ContextImpl` আর `SocketChannelImpl` ঠিকই resolve হয় (#17), আর `VMClassLoaderHook` শুধু Xposed নাম ফিল্টার করে — তাই দোষটা এই ক্লাসের ক্ষেত্রে এই loader-এর। P59 probe-র উত্তর #17 থেকে জানা যায়নি — HookAudit value 48 অক্ষরে কাটে, probe-র chain + control কোনোদিন ফিট হয়নি।

## কী বদলানো হয়েছে
- `Bcore/.../BActivityThread.java` (`hookPatch72ContextGetter`): `getDataDir`-এ beforeCall rescue — context-এর package P53-র নকল প্যাকেজ (`com.google.android.gms` / `com.android.vending`) হলে original চালানোর আগেই ভার্চুয়াল ডেটা ডিরেক্টরি (`BEnvironment.getDataDir`, দরকারে তৈরি করে) ফেরত দেওয়া হয়। ফেরত দেওয়া পথ আসল (real) ভার্চুয়াল পথ — নকল `/data/user/0/<pkg>` পথ নয়, কারণ বিদেশি প্যাকেজের জন্য কোনো IOCore redirect নেই। চলমান অ্যাপের নিজের package-এ P72-র আচরণ হুবহু আগের মতো; `getDataDir` ঠিক হওয়ায় `getPreferencesDir` → `getSharedPreferencesPath` চেইনটাও ঠিক হয়। Rescue প্রথমবার ফায়ার করলে একটা `Patch87.GmsDataDir` LiveTrace লাইন আসে (প্রতি প্রসেসে একবার)।
- একই ফাইলে `installPatch55NetworkCallbackHooks`: ক্লাস এখন তিনভাবে খোঁজা হয় — (1) caller loader (আগের মতো), (2) boot loader (`ConnectivityManager.class.getClassLoader()` — boot ক্লাসের ক্ষেত্রে null), (3) `ConnectivityManager.getDeclaredMethods()`-এর প্যারামিটার টাইপ থেকে (forName ছাড়াই)। তিনটেই ব্যর্থ হলে আগের মতো SKIPPED (ক্লাস বানানো হয় না)। হুকের চুক্তি বদলায়নি: beforeCall শুধু, শুধু রেজিস্ট্রেশনের ঘটনা লগ হয়, callback অবজেক্ট কখনো wrap করা হয় না। P59 probe এখন শুধু সব পথ ব্যর্থ হলে চলে, আর 48 অক্ষরের cap-এ ফিট করে — loader এক অক্ষরে (P=Path, B=Boot, D=DelegateLast), যেমন `P87:PB c=Y v=none`।
- **আগের সবকিছু অক্ষত:** P71–P86 হুক লজিক, P82–P84 provider/UID লজিক, P85/P86 GAID/FID, P73/P86 StatFs, P86 আনইনস্টল — কিছুই ছোঁয়া হয়নি। এই প্যাচে শুধু ওপরের দুটো জায়গা বদলেছে।

## ফোনে যাচাই করার তালিকা
1. Chamet খুলে 12:24:44 পেরিয়ে চলে — কোনো FATAL নেই, বিজ্ঞাপন SDK init শেষ হয়।
2. `Patch87.GmsDataDir` LiveTrace লাইন আসে (rescue ফায়ার করেছে)।
3. `net.ConnectivityManager.callbacks` রো আর SKIPPED নয় — OK, আর `Pine.ConnectivityManager.callbacks` ERROR লাইন আর নেই।
4. Regression: Mako খোলে, লগইন রিকোয়েস্ট সার্ভারে পৌঁছায় (BASEURL + NEXT), Mako→vcam গেট আগের মতো খোলা, GAID/FID দুটোতেই "stored profile value" আগের মতো।

## Patch 86 — প্রোফাইলের মান আসলেই কার্যকর হওয়া (GAID/FID/স্টোরেজ + আনইনস্টলে প্রোফাইল মুছে যাওয়া বন্ধ) (2026-12-06)

## কেন — Diagnostics #3/#4-র প্রমাণ
- P85 ইনস্টল ছিল, নতুন প্রোফাইল বানানো হয়েছিল, প্রোফাইল স্ক্রিনে মান auto-fill হচ্ছিল, Generate-ও ফিল্ড ভরছিল — তবু Diagnostics-এ কোথাও "stored profile value" আসেনি; দুই user-এ (user 0 V2310/IN, user 1 Pixel 7a/SA) GAID (`da5b8718-fe0a-3713-8b60-7486a8db6cc7`) আর FID (`eslI5pt8...`) হুবহু একই derivation চলছিল। save পথ ঠিক ছিল — বাগ hook-এর সময়ে (timing) ছিল।
- **মূল কারণ ১ (GAID/FID — `BActivityThread.java`):** সব Pine হুক বসে `handleBindApplication`-এ (~:540–740), আর প্রোফাইল holder-এ ওঠে তার পরে, `onBeforeCreateApplication` (~:763) → `BlackBoxLoader.applyUserProfile` থেকে। P71/P85-র GAID আর P72/P73-র FID হুক install-এর সময় একবার মান বের করে `MethodReplacement.returnConstant(...)` দিয়ে জমিয়ে (freeze) রাখত — তখন holder খালি (`sUserId` 0, Android ID null), তাই derivation হতো `MD5("android-id:0:com.clonelab.app")` — সব user, সব ফোনে এক। holder-এ stored মান ওঠার পরে তা আর কোনোদিন পড়া হতো না।
- **মূল কারণ ২ (স্টোরেজ — একই ফাইল):** P73 StatFs প্রোফাইল (`derivePatch73StatvfsProfile`, install-এ `:1951`) আর P80 FileSpace প্রোফাইল (`:2543`) — একই install-time freeze; তাই মোট স্টোরেজ সবসময় 128 GiB দেখাত, সব প্রোফাইলে এক।
- **মূল কারণ ৩ (আনইনস্টল — `AppsRepository.kt`):** clone আনইনস্টল করলে (`keepData=false`) `clearProfileSettings` blank Settings সেভ করত, আর blank-removes নিয়মে প্রোফাইলের সব stored কী (GAID/FID সহ) মুছে যেত — একটা অ্যাপ আনইনস্টল করলেই ওই user-এর সব অ্যাপের পরিচয় মুছে যেত। প্রোফাইল user-এর, আনইনস্টল করা অ্যাপের নয়।

## কী বদলানো হয়েছে
- `Bcore/.../BActivityThread.java` (`installPatch71GaidHook`): `returnConstant`-এর বদলে `MethodHook.beforeCall` — প্রতিটা কলে holder থেকে মান বের করা হয় (stored GAID আগে, না থাকলে P71 derivation)। প্রথম সার্ভ করা মান বদলালে HookHealth `fake.GaidId` রো-তে লেখা হয় ("stored profile value" না "P71 derivation") — ফাইল প্রতি কলে নতুন করে লেখা হয় না।
- একই ফাইলে `installPatch72FirebaseHook`: modern (`FirebaseInstallations.getId`) আর legacy (`FirebaseInstanceId.getId`) — দুটোতেই call-time resolution; completed Task প্রতি কলেই নতুন করে বানানো হয়। `fake.FirebaseId` রো-তেও প্রথম সার্ভ করা মানের সোর্স লেখা হয়।
- একই ফাইলে P73 StatFs: `afterCall`-এ প্রতি কলে প্রোফাইল নতুন করে derive করা হয়; native push-ও প্রথম কলে (বা প্রোফাইল পরিচয় বদলালে) আবার পাঠানো হয় — Java আর native মোট একমত থাকে।
- একই ফাইলে P80 FileSpace (`applyPatch80FileSpaceOverride`): প্রতি কলে প্রোফাইল নতুন করে derive করা হয়; install-time প্রোফাইলটা এখন শুধু তিনটা মেথড চেনার মার্কার।
- `app/.../AppsRepository.kt`: আনইনস্টল পথ থেকে `clearProfileSettings` কল তুলে দেওয়া হয়েছে, আর মেথডটাই মুছে ফেলা হয়েছে। আনইনস্টলে এখন শুধু ওই অ্যাপের backup ডেটা মুছে আর `profile_id` নতুন করে বানানো হয়; প্রোফাইলের পরিচয় (Android ID, GAID, FID...) অটুট থাকে। নতুন পরিচয় চাইলে প্রোফাইল স্ক্রিনে Reset + Save।
- `MethodReplacement` import তুলে দেওয়া হয়েছে (আর কোথাও ব্যবহার নেই) — শুধু পরিষ্কার, আচরণ বদলায় না।

## ফোনে যাচাই করার তালিকা
1. নতুন প্রোফাইল + দেশ বাছা → GAID আর Firebase ID ফিল্ডে মান ভরা থাকে, আর দুই প্রোফাইলের মান আলাদা।
2. পুরোনো প্রোফাইলে Generate → Save → Mako পুরোপুরি বন্ধ করে আবার খোলা → Diagnostics-এ `fake.GaidId` আর `fake.FirebaseId` দুটোতেই "stored profile value"।
3. Mako খোলে, লগইন রিকোয়েস্ট সার্ভারে পৌঁছায় (BASEURL + NEXT), Mako→vcam গেট আগের মতো খোলা।
4. একটা clone আনইনস্টল করে (keepData ছাড়া) আবার ইনস্টল করলে প্রোফাইলের মান আগের মতোই থাকে।
5. স্টোরেজের মোট এখন প্রোফাইলের Android ID থেকে আসে — দুই প্রোফাইলের Android ID আলাদা হলে মোট আলাদা হতে পারে (128 বা 256 GiB); আগের মতো সব প্রোফাইলে একই 128 GiB নয়।

## Patch 85 — প্রতি প্রোফাইলে আলাদা GAID + Firebase ID (দুটো প্রোফাইল এক ডিভাইস হিসেবে চেনা যাওয়া বন্ধ করা) (2026-12-06)

## কেন — Diagnostics #12 বনাম export "2"-র প্রমাণ
- দুটো আলাদা প্রোফাইল/ফোন (vivo/IN প্রোফাইল বনাম OnePlus/US প্রোফাইল — Android ID, IMEI, মডেল, দেশ সব আলাদা) — তবু GAID হুবহু এক: `da5b8718-fe0a-3713-8b60-7486a8db6`, আর Firebase ID-ও এক (`eslI5pt8...`)। সার্ভার একই GAID+FID দুটো "আলাদা ডিভাইস" থেকে দেখলে প্রোফাইল দুটোকে এক ডিভাইস হিসেবে চিনে ফেলতে পারে।
- **মেকানিজম (কোড পড়ে যাচাই):** P71-র GAID আর P72-র FID — দুটোই `VirtualUserSettings.effectiveAndroidId()` থেকে বের করা হয়। প্রোফাইলে Android ID সেভ করা থাকলেও clone প্রসেসে holder-এ সেটা না থাকলে fallback একটাই MD5 (`"android-id:" + userId + ":" + hostPkg`) — user 0 আর একই host প্যাকেজ হলে দুই ফোনেই এক মান। তাই derivation প্রোফাইল-নিরপেক্ষ; stored মান ছাড়া ঠিক করা যায় না।
- **আসল GAID/FID যায়নি — ফেক দেওয়া হচ্ছে ঠিকই।** সমস্যা শুধু ফেকটা দুই প্রোফাইলে এক — linkability, লিক নয়।

## কী বদলানো হয়েছে
- `Bcore/.../VirtualUserSettings.java`: P73-র stored FID-র হুবহু আদলে stored GAID holder — `sGaid` + `setGaid`/`getGaid`, `isValidGaid` (UUID আকার, 36 অক্ষর, all-zero নয়), `generateRandomGaid` (`UUID.randomUUID().toString()`, lowercase), `regenerateGaid`, আর `clear()`-এ `sGaid = null`। নতুন import একটাই: `java.util.UUID`।
- `Bcore/.../BActivityThread.java` (`installPatch71GaidHook`): stored GAID থাকলে আর valid হলে সেটাই ফেরত দেয়; না থাকলে আগের P71 derivation হুবহু বহাল। HookHealth-এ নতুন `fake.GaidId` রো — stored না derived, কোন সোর্স থেকে GAID এলো।
- `Bcore/.../HookHealth.java`: EXPECTED তালিকায় `fake.GaidId` রো যোগ (P73-র `fake.FirebaseId`-র মতো)।
- `app/.../BlackBoxLoader.kt` (`applyUserProfile`): clone start-এ stored GAID holder-এ তোলা হয় (FID-র পাশেই, একই প্যাটার্ন)।
- `app/.../VirtualProfileStore.kt`: `Settings`-এ `gaid` ফিল্ড (`"${key}_gaid"` কী) — read/save, FID-র মতোই blank-removes নিয়ম। `createFresh`/`clearProfileSettings`-এ কিছু বদলাতে হয়নি — `gaid` ডিফল্ট null বলে blank Settings-এ আপনা থেকেই clear হয়।
- `app/.../UserProfileActivity.kt`: Firebase ID রো-র পাশে GAID রো — মান দেখায় (editable), Generate বাটন (শুধু GAID বদলায়), দেশ বাছলে খালি থাকলে auto-generate, Reset-এ খালি হয়, Save-এ validation (খালি = derivation, ভরা হলে valid UUID হতে হবে), Save-এ persist। Firebase ID রো আগেই editable ছিল (EditText) — যাচাই করা হয়েছে, বদলাতে হয়নি।
- `app/.../activity_user_profile.xml` + `values/strings.xml`: GAID রো (label/hint/EditText maxLength 36/Generate) আর ৪টা নতুন স্ট্রিং (`user_profile_gaid`, `user_profile_gaid_hint`, `user_profile_gaid_hint_short`, `user_profile_invalid_gaid`) — কোনো apostrophe নেই।

## জানা সীমা — চুপ করে ধরে নেওয়া হয়নি
- **পুরোনো প্রোফাইলের মান নিজে থেকে বদলাবে না (ইচ্ছে করে)।** যেসব প্রোফাইলে stored GAID/FID নেই, সেগুলো আগের derivation-ই পাবে — unlink করতে প্রতিটা প্রোফাইলে একবার Generate চাপতে হবে (GAID Generate + Firebase ID Generate)। নতুন প্রোফাইলে দেশ বাছলেই দুটোই auto-generate হয়ে stored হবে।
- **FID auto-generation P73-তেই ছিল।** দেশ বাছলে খালি FID ফিল্ডে random FID বসত (`fillEmptyIdentityFields`) — P85 ওই একই লাইনে GAID যোগ করেছে মাত্র। পুরোনো প্রোফাইলে FID খালি থাকলে পরের দেশ-পিকে auto-fill হবে; ভরা থাকলে (আগের pick-এ ভরা) ছোঁয়া হবে না — Generate-ই উপায়।
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + ফোনে fresh Diagnostics এক্সপোর্ট।** এই VM-এ JDK/Android SDK/NDK নেই।
- **Diagnostics-র Persona check-এর "REAL — Firebase ID / GAID: no hook exists" লাইন দুটো পুরোনো টেক্সট** (P71/P72-র হুক আছে, HookHealth-এ OK) — এই প্যাচে ওই টেক্সট ছোঁয়া হয়নি, scope-র বাইরে।

## Patch 85 টেস্ট করার তালিকা (ফোনে)
1. সবুজ extract-triggered GitHub Actions বিল্ড (upload-triggered রানের সবুজ বিল্ড প্রমাণ নয়)।
2. নতুন প্রোফাইল বানিয়ে দেশ বাছো — GAID আর Firebase ID ফিল্ড দুটোতেই মান auto-ভরা থাকবে; দুটো প্রোফাইলের GAID/FID আলাদা হতে হবে।
3. পুরোনো প্রোফাইলে GAID → Generate আর Firebase ID → Generate চাপো — শুধু ওই মান বদলাবে, বাকি সব (Android ID, IMEI, মডেল) একই থাকবে।
4. Mako খুলে ~১৫ সেকেন্ড পর Diagnostics: HookHealth-এ `fake.GaidHook` OK + `fake.GaidId` রো-তে "stored profile value"; `Patch71.Gaid` install লাইনে নতুন GAID।
5. Regression চেক: Mako আগের মতো খোলে, লগইন রিকোয়েস্ট সার্ভারে পৌঁছায় (BASEURL + NEXT); Mako→vcam গেট আগের মতো খোলা (query/insert ok=OK)।

## Patch 84 — shared-storage কলে সবসময় host uid (vcam ভিডিও সেটের documents ব্লক) (2026-12-06)

## কেন — Diagnostics #14/#15-র প্রমাণ
- P83-র গেট খোলা — Mako-র `activevideo/current` query ok=OK, `diagnostics/events` insert ok=OK, কোনো "Denied caller" নেই। কিন্তু ভিডিও সেট হয় না, তাই `openFile` লাইন আসে না। #15-তে একই ভিডিও (469300) আবার বাছা হয়েছে (13:35:17): documents query ok=FAIL → `ContentProviderStub.query` ERROR `java.lang.SecurityException: Calling uid: 10812 doesn't match source uid: 10002` → `ContentProviderStub.openTypedAssetFile` ERROR (একই)। #15-তে "has no access" লাইন আর একটাও নেই — অর্থাৎ Photos/videos অনুমতি ফিরিয়ে দেওয়া হয়েছে, MediaStore-র বাধা গেছে; **uid mismatch-টাই এখন ভিডিও সেটের একমাত্র বাধা।**
- **মেকানিজম (কোড পড়ে যাচাই):** আসল সিস্টেম provider (ফোনের MediaStore / documents provider) system প্রসেসে চলে — সেখানে Binder hook নেই, তাই তার `enforceCallingUid()` আসল caller uid (host uid 10812) দেখে। AttributionSource-এ 10002 (কলারের virtual uid) থাকলে ঠিক এই SecurityException। #12-তে একই ভিডিওর documents query ok=OK হয়েছিল (P81, অনুমতি দেওয়া) — delegate পথের stub কোড P81→P83 হুবহু এক, তাই #14/#15-তে 10002 কেন এলো তা কোড পড়ে ধরা যায়নি। সেই জন্য ফিক্সটা acquisition পথে নয়, **stub-এর ভেতরে** — কোন wrapper stub-টা বানিয়েছে তা আর matter করে না।
- **ছোঁয়া হয়নি (ইচ্ছে করে):** `ContentProviderDelegate.update`-এ documents authority-গুলোকে `SystemProviderStub`-এর দিকে ঘোরানো হয়নি — ওটা শুধু delegate পথ ঠিক করত, আর ব্যর্থ stub-টা delegate-র ছিল কিনা তা অপ্রমাণিত। stub-লেভেল ফিক্স দুই পথই ঢাকে। `NativeCore.getCallingUid` (P83 hook), `IActivityManagerProxy`-র wrapper কল, `SystemProviderStub` (আগেই host uid), vcam অ্যাপ, কোনো allow-list, কোনো authority তালিকা — কিছুই ছোঁয়া হয়নি।

## কী বদলানো হয়েছে
- `Bcore/src/main/java/top/niunaijun/blackbox/fake/service/context/providers/ContentProviderStub.java` (`fixProviderArgs` — একটাই ফাইল): uid বাছার আগে args থেকে প্রথম `android.net.Uri` খোঁজা হয় (একই ফাইলের `traceProviderCall`/`firstUri`-র মতো — position-independent, কারণ arg layout Android ভার্সনভেদে বদলায়)। Uri-র authority shared-storage তালিকায় থাকলে (`media`, `downloads`, `com.android.externalstorage.documents`, `com.android.providers.media.documents`, `com.android.providers.downloads.documents` — আগের `isSharedStorageAuthority()`, নতুন কিছু নয়) uid জোর করে `BlackBoxCore.getHostUid()`। নইলে P83-র নীতি হুবহু বহাল (`mCallerBUid > 0` হলে সেটা, নইলে UDC+ হলে host uid, নইলে কলারের BUid)। Uri না থাকা কল (`call()`) P83-র নীতিতেই পড়ে, আগের মতো। `args[0]` callingPkg বদল (`mAppPkg`) আগের মতোই।
- vcam provider-এর authority (`com.bestforme.vcam.activevideo`, `com.bestforme.vcam.diagnostics`) shared-storage তালিকায় নেই — তাই Mako→vcam পথে P83-র caller-BUid নীতি অটুট থাকে (framework চেক পাস + `enforceCaller` ALLOW)।

## জানা সীমা — চুপ করে ধরে নেওয়া হয়নি
- **ফিক্সটা সঠিক জায়গায়, কিন্তু ফোন-প্রমাণ ছাড়া নিশ্চিত নয়।** যা প্রমাণিত: (1) ব্যর্থ কলগুলো `ContentProviderStub.invoke`-এর ভেতর দিয়ে গেছে (HookAudit ERROR লাইন) — আর `fixProviderArgs` ওই invoke-এর শুরুতেই চলে, তাই নতুন নীতি ঠিক এই কলগুলোতেই লাগবে; (2) `isSharedStorageAuthority()`-র তালিকায় কোনো virtual provider authority নেই (grep করে যাচাই — vcam authority-গুলো CloneLab গাছে নেই, ওগুলো vcam APK-র manifest-এ); (3) `Uri.getAuthority()` null হলে `"media".equals(null)` false ফেরে — NPE নেই; (4) `firstUri` আর `Uri` import একই ফাইলে আগেই আছে। যা প্রমাণিত নয়: P84 বিল্ডে documents query আসলেই ok=OK হয় কিনা, ভিডিও সেট হয়ে `openFile` লাইন আসে কিনা — সেটা শুধু P84 export-ই বলবে।
- **ইনস্টল করলেই CloneLab-এর host "Photos and videos" অনুমতি RESET হয়।** P83-র টেস্টে এটাই কামড়েছিল (host uid 10808 → 10812, নতুন ইনস্টল)। P84 ইনস্টলের পর ভিডিও বাছার আগে অনুমতি আবার দিতে হবে — নইলে MediaStore fallback "has no access"-এ আটকাবে।
- **ভিডিও সেট হলেও injector-এর পরের ধাপ এখনো অপরীক্ষিত।** `openFile` এলেই শুধু প্রমাণ হবে ভিডিও পড়া যাচ্ছে — Camera2 injector-এর downstream বাগগুলো (1280x720 hardcode, read-only Image plane, encoder Surface, per-pixel YUV, Agora content:// URI, audio Java-only, MediaPlayer leak) আলাদা ধাপ, এখনো ঠিক করা হয়নি।

## Patch 84 টেস্ট করার তালিকা (ফোনে)
1. সবুজ extract-triggered GitHub Actions বিল্ড (upload-triggered রানের সবুজ বিল্ড প্রমাণ নয়)।
2. **আগে CloneLab-কে "Photos and videos" অনুমতি দাও** (Settings → Apps → CloneLab → Permissions) — ইনস্টলে রিসেট হয়।
3. vcam খুলে ভিডিও বাছো — "ভিডিও প্রস্তুত।" স্ট্যাটাস আসা পর্যন্ত (SAF কপি `source=documents`-এ SUCCESS)।
4. Mako (user 0) খুলে ~১৫ সেকেন্ড অপেক্ষা, তারপর সাথে সাথে Diagnostics এক্সপোর্ট।
5. সিদ্ধান্তমূলক প্রমাণ: `ContentProvider.query` — `content://com.bestforme.vcam.activevideo/current` ok=OK; `ContentProvider.insert` — `com.bestforme.vcam.diagnostics/events` ok=OK; আর নতুনটা — `activevideo/current`-এর একটা `ContentProvider.openFile` লাইন (প্রমাণ: ভিডিও সেট আছে আর পড়া যাচ্ছে)।
6. Regression চেক: Mako আগের মতো খোলে, লগইন রিকোয়েস্ট সার্ভারে পৌঁছায় (BASEURL `https://api.matchu.app/mako/` + NEXT); SAF ভিডিও কপি `source=documents`-এ কাজ করে।

## Patch 83 — vcam provider: প্রতি কলে আসল কলারের virtual uid (per-call caller identity) (2026-12-06)

## কেন — Diagnostics #13-র প্রমাণ
- P82 অর্ধেক কাজ করেছিল: ফ্রেমওয়ার্কের AttributionSource চেক পাস করে ("doesn't match source uid" আর কোথাও নেই), Mako-র `diagnostics/events` insert ok=OK (x72 + x11)। কিন্তু `activevideo/current` query এখনো FAIL — এবার vcam-এর নিজের `enforceCaller` আটকায়: `Denied caller actualBinderUid=10002 ... packagesForSameUid=[com.bestforme.vcam]` (allow-তালিকায় `com.matchu.machat:10001` আছে)। Mako fakeUid=10001, vcam fakeUid=10002।
- **মেকানিজম (কোড পড়ে যাচাই):** P82 যে `callingBUid` ব্যবহার করত সেটা প্রসেস শুরুর সময়ের স্থির মান — প্রসেসকে যে শুরু করেছে তার uid। সাধারণ ব্যবহারে (ব্যবহারকারী vcam খুলে, তারপর Mako) vcam প্রসেসটা vcam নিজেই চালু করেছে, তাই hook করা `Binder.getCallingUid()` সব কলারকে vcam (10002) হিসেবে দেখায় — provider আসল কলারকে (Mako 10001) চিনতেই পারে না। P82 শুধু তখনই কাজ করত যখন provider প্রসেসটা কলার অ্যাপই চালু করেছে (#12-র অবস্থা)।
- **আসল কলার চেনার উপায় (কোড পড়ে যাচাই):** `Binder.getCallingPid()` কোথাও hook করা নেই (আসল Linux pid), আর মূল প্রসেসের `BProcessManagerService` প্রতিটা চলমান virtual প্রসেসের আসল pid জানে (`findProcessByPid`) — pid দিয়ে তার virtual uid (appId) বের করা যায়।

## কী বদলানো হয়েছে
- `Bcore/src/main/java/top/niunaijun/blackbox/core/NativeCore.java` (`getCallingUid` — JNI hook-এর Java দিক): host uid দেখলে এখন প্রতি কলে আসল কলার বের করে — `Binder.getCallingPid()` → `getBUidByPid()` → pid-টা virtual প্রসেসের হলে তার buid ফেরত। lookup ব্যর্থ হলে (virtual অ্যাপ নয়, যেমন হোস্ট প্রসেস নিজে — তার AttributionSource-এ আসলেই host uid থাকে) fallback আসল uid-ই, starter uid নয়। কখনো throw করে না — যেকোনো ব্যর্থতায় fallback।
- `Bcore/src/main/aidl/.../am/IBActivityManagerService.aidl` (নতুন ফাইল — আগে zip-এ ছিল না): শেষে `int getBUidByPid(int pid);` যোগ — আগের transaction code বদলায়নি।
- `Bcore/src/main/java/.../am/BActivityManagerService.java` (নতুন ফাইল): `getBUidByPid` বাস্তবায়ন — `findProcessByPid` → `record.buid`, না পেলে -1। শুধু memory lookup, কলারের দিকে কোনো callback নেই।
- `Bcore/src/main/java/.../fake/frameworks/BActivityManager.java` (নতুন ফাইল): client-side `getBUidByPid` (RemoteException হলে -1)।
- `Bcore/src/main/java/.../providers/ContentProviderStub.java`: P82-র `mProviderCallingBUid` ফিল্ড এখন `mCallerBUid` — 3-arg wrapper দিয়ে কলারের নিজের BUid আসে; `fixProviderArgs()` virtual provider-এর ক্ষেত্রে সেটাই AttributionSource-এ বসায়। 2-arg wrapper (ContentProviderDelegate — আসল সিস্টেম provider) আগের নীতি বহাল (UDC+ host uid)।
- `Bcore/src/main/java/.../fake/service/IActivityManagerProxy.java` (`GetContentProvider`, virtual-provider শাখা): P82-র hoist (`providerCallingBUid`) তুলে দেওয়া হয়েছে — wrapper-এ এখন `BActivityThread.getBUid()` (কলার প্রসেসের নিজের uid) পাস হয়।
- ছোঁয়া হয়নি: `SystemProviderStub` (আসল সিস্টেম provider — সবসময় host uid), `ContextCompat.fix()` (Context-এর নিজের AttributionSource — host-passthrough আর stub বাইপাস করা পথে host uid-ই ঠিক), `BinderHook.cpp`/`BoxCore.cpp` (native দিক বদলায়নি — hook আগের মতো `NativeCore.getCallingUid`-কে ডাকে), vcam অ্যাপ, Mako, কোনো provider authority তালিকা।

## জানা সীমা — চুপ করে ধরে নেওয়া হয়নি
- এই ফিক্স ধরে নেয় `Binder.getCallingPid()` আসল pid দেয় — কোড-পড়ায় তাই (কোথাও hook নেই, grep করে যাচাই)। আর AMS lookup মূল প্রসেসের memory থেকে পড়ে — provider প্রসেস থেকে একটা Binder round-trip লাগে প্রতি `getCallingUid()` কলে (host uid দেখলেই); cache নেই — pid reuse-এর stale মানের ঝুঁকি নেওয়া হয়নি।
- Hook-এর ভেতর থেকে AMS-কে ডাকা: recursion নেই — hook শুধু virtual প্রসেসে বসে (NativeCore.init শুধু BActivityThread.bindApplication থেকে ডাকে), মূল প্রসেসে hook নেই, আর `getBUidByPid` handler শুধু memory lookup করে (কলারের দিকে callback নেই, `Binder.getCallingUid()` ডাকে না)।
- Transaction-এর বাইরে `getCallingUid()` ডাকলে `getCallingPid()` নিজের pid দেয় → নিজের buid ফেরত (আগে P82-তে starter uid আসত)। vcam নিজে নিজের provider-কে in-process ডাকে না (ActiveVideoStore সরাসরি File I/O করে), তাই এতে কিছু ভাঙার কথা নয় — ফোন-প্রমাণ ছাড়া ধারণা।
- pid-চেক (`enforceCallingPid`) আগের মতোই আসল pid দুই পাশে — uid বদলে pid বদলায়নি।
- **#9-এ একই কল কেন পাস করেছিল, তা এখনো অজানা।** P83-র ফিক্স ওই রহস্যের ওপর নির্ভর করে না (দুই পাশ এখন আসল কলারের uid পড়ে)।

## Patch 83 টেস্ট করার তালিকা (ফোনে)
1. সবুজ extract-triggered GitHub Actions বিল্ড (upload-triggered রানের সবুজ বিল্ড প্রমাণ নয়)।
2. P83 বিল্ড ফোনে রেখে Mako (user 0) খুলে ~১৫ সেকেন্ড অপেক্ষা, তারপর সাথে সাথে Diagnostics এক্সপোর্ট।
3. সিদ্ধান্তমূলক প্রমাণ: `ContentProvider.query` — `content://com.bestforme.vcam.activevideo/current` ok=OK (আর কোনো SecurityException নেই); `ContentProvider.insert` — `com.bestforme.vcam.diagnostics/events` ok=OK; আর একটা `ContentProvider.openFile` লাইন `activevideo/current`-এর জন্য।
4. Regression চেক: Mako আগের মতো খোলে, লগইন রিকোয়েস্ট সার্ভারে পৌঁছায় (BASEURL `https://api.matchu.app/mako/` + NEXT); settings/media পথ আগের মতো চলে (SAF ভিডিও কপি `source=documents`-এ কাজ করে)।

## Patch 82 — vcam provider UID-ব্লক ফিক্স: virtual provider-এর AttributionSource uid এখন provider প্রসেসের callingBUid (2026-12-06)

## কেন — Diagnostics #12-র প্রমাণ
- Mako-র `content://com.bestforme.vcam.activevideo/current` query আর `content://com.bestforme.vcam.diagnostics/events` insert FAIL হচ্ছিল: `java.lang.SecurityException: Calling uid: 10003 doesn't match source uid: 10808` (Mako fakeUid=10003, CloneLab host UID=10808)। ভিডিও সেট ছিল (P81 + Photos/videos অনুমতিতে SAF কপি `source=documents`-এ কাজ করে), কিন্তু Mako পড়তে পারছিল না — `ContentProvider.openFile` লাইন এখনো আসেনি। vcam provider-এর নিজের `enforceCaller` দোষী নয় — ফ্রেমওয়ার্ক provider-এর `query()`-তে পৌঁছানোর আগেই ছুঁড়ে দেয়।
- **মেকানিজম (কোড + AOSP পড়ে যাচাই, অনুমান নয়):** AOSP `AttributionSource.enforceCallingUid()` — AttributionSource Binder দিয়ে provider প্রসেসে পৌঁছে unparcel হওয়ার সময় চলে — `Binder.getCallingUid() != attributionSource.uid` হলে ঠিক এই SecurityException। আর virtual provider প্রসেসে `Binder.getCallingUid()` JNI hook করা (`BinderHook.cpp` → `NativeCore.getCallingUid` → `BActivityThread.getCallingBUid()` → `AppConfig.callingBUid`) — অর্থাৎ ওই প্রসেসকে যে শুরু করেছে তার ভার্চুয়াল uid (এখানে Mako-র 10003), আসল host uid নয়। অথচ stub (UDC+ শাখা) AttributionSource-এ host uid (10808) বসাচ্ছিল — 10003 ≠ 10808, তাই ব্লক। আসল সিস্টেম provider-এর (system_server) ক্ষেত্রে উল্টো: সেখানে hook নেই, `Binder.getCallingUid()` আসলেই host uid — তাই ওখানে host uid-ই ঠিক।
- **#9-এ কেন কাজ করেছিল, তা অপ্রমাণিতই থাকে।** `ContentProviderStub.java` P79 আর P81-এ হুবহু এক (diff করে যাচাই), তাই কোড বদলায়নি — পার্থক্য সম্ভবত হোস্ট ফোনের Android ভার্সন (#12 iQOO Android 16)। তবে এই ফিক্স #9-এর রহস্যের ওপর নির্ভর করে না: দুই পাশ একই `ProcessRecord.callingBUid` পড়ে, তাই গঠনগতভাবেই মেলে।

## কী বদলানো হয়েছে
- `Bcore/src/main/java/top/niunaijun/blackbox/fake/service/context/providers/ContentProviderStub.java`:
  - নতুন ফিল্ড `mProviderCallingBUid` (0 = অজানা) + 3-arg `wrapper(IInterface, String, int)` overload; আগের 2-arg `wrapper` 0 দিয়ে delegate করে — `BContentProvider` ইন্টারফেস, `SystemProviderStub`, `ContentProviderDelegate` ছোঁয়া হয়নি।
  - `fixProviderArgs()`-এর uid নীতি: `mProviderCallingBUid > 0` হলে সেটাই; নইলে আগের মতো (UDC+ host uid, তার আগে caller-এর BUid)। অর্থাৎ virtual provider-এর ক্ষেত্রে AttributionSource uid = provider প্রসেসের callingBUid; আসল সিস্টেম provider-এর ক্ষেত্রে আগের মতো host uid।
- `Bcore/src/main/java/top/niunaijun/blackbox/fake/service/IActivityManagerProxy.java` (`GetContentProvider`, virtual-provider শাখা): stub বানানোর সময় `appConfig.callingBUid` পাস করা হয় (`initProcess` → `ProcessRecord.getClientConfig()` থেকে — একই `callingBUid` provider প্রসেসের ভেতরে hook-ও ফেরত দেয়)।
- ছোঁয়া হয়নি: `SystemProviderStub` (আসল সিস্টেম provider — সবসময় host uid, আগের মতো), `ContextCompat.fix()` (Context-এর নিজের AttributionSource — host-passthrough আর stub বাইপাস করা পথে host uid-ই ঠিক), vcam অ্যাপ, Mako, কোনো provider authority তালিকা।

## জানা সীমা — চুপ করে ধরে নেওয়া হয়নি
- এই ফিক্স ধরে নেয় provider প্রসেসের hook করা `Binder.getCallingUid()` `callingBUid` ফেরত দেয় — কোড-পড়ায় তাই (`NativeCore.getCallingUid`: orig == hostUid হলেই `getCallingBUid()`, আর সব virtual অ্যাপের আসল uid-ই host uid)। provider প্রসেস attach হওয়ার আগের ক্ষণিকে `getAppConfig() == null` হলে hook host uid ফেরত দেয় — তখন চেক আবার ফেল করবে, কিন্তু provider publish হওয়ার আগেই কোনো কল আসে না, তাই ওই উইন্ডোতে কল পৌঁছায় না।
- `enforceCallingUid`-এর পর `enforceCallingPid` চলে — pid দুই পাশেই আসল Linux pid (`Process.myPid()` কোথাও hook করা নেই, grep করে যাচাই), তাই pid মিলবে বলে ধরা হয়েছে; ফোন-প্রমাণ ছাড়া নিশ্চিত নয় — P82 export-এ query এখনো FAIL করলে পরের এরর pid-এর নাম বলবে।
- #9-এ একই কল কেন পাস করেছিল, তা এখনো অজানা (কোড একই — উপরে দেখো)। P82-র ফিক্স ওই রহস্যের ওপর নির্ভর করে না।

## Patch 82 টেস্ট করার তালিকা (ফোনে)
1. সবুজ extract-triggered GitHub Actions বিল্ড (upload-triggered রানের সবুজ বিল্ড প্রমাণ নয়)।
2. P82 বিল্ড ফোনে রেখে Mako (user 0) খুলে ~১৫ সেকেন্ড অপেক্ষা, তারপর সাথে সাথে Diagnostics এক্সপোর্ট।
3. সিদ্ধান্তমূলক প্রমাণ: `ContentProvider.query` — `content://com.bestforme.vcam.activevideo/current` ok=OK (আর কোনো SecurityException নেই); `ContentProvider.insert` — `com.bestforme.vcam.diagnostics/events` ok=OK; আর একটা `ContentProvider.openFile` লাইন `activevideo/current`-এর জন্য।
4. Regression চেক: Mako আগের মতো খোলে, লগইন রিকোয়েস্ট সার্ভারে পৌঁছায় (BASEURL `https://api.matchu.app/mako/` + NEXT); settings/media পথ আগের মতো চলে (SAF ভিডিও কপি `source=documents`-এ কাজ করে)।

## Patch 80 — File.getFreeSpace()/getTotalSpace()/getUsableSpace() এখন প্রোফাইল স্টোরেজ মান ফেরত দেয় (2026-12-05)

## কেন — P73-র পরেও আসল host totals আসছিল
- P73 `android.system.Os.statvfs`-এ Pine হুক বসিয়ে `android.os.StatFs`-র ছিদ্র বন্ধ করেছিল, কিন্তু `java.io.File`-র তিনটে মেথড এখনো আসল host totals ফেরত দিচ্ছিল। **রাউটিং সংশোধন (কোড পড়ে যাচাই, অনুমান নয় — ব্রিফের "Libcore.os / BlockGuardOs" লাইনটা ভুল ছিল):** AOSP ojluni `File.java` তিনটে মেথডকেই `FileSystem.getSpace(this, SPACE_*)`-এ পাঠায়, অর্থাৎ `UnixFileSystem.getSpace` → নেটিভ `getSpace0` (libjavacore) → bionic `statvfs(3)` সরাসরি। ওরা কখনো `android.system.Os.statvfs`-এর ভেতর দিয়ে যায় না — তাই P73-র হুক ওদের দেখতেই পায় না। নেটিভ GOT হুকও ধরতে পারে না (শুধু `/data/` lib প্যাচ করে, `/apex` libcore কখনো নয় — `NativeIOHook.cpp`)। একমাত্র হুক পয়েন্ট এই তিনটে Java মেথড নিজেই। (P72-র নিজের কমেন্টেও একই কথা লেখা আছে: এই মেথডগুলোর পেছনে `getSpace0` নেটিভ।)

## কী বদলানো হয়েছে — ডাবল হুক নয়, P72-র হুকেরই সম্প্রসারণ
- **দ্বিতীয় `Pine.hook` বসানো হয়নি — ইচ্ছা করে।** P72 এই তিনটে মেথডে আগেই Pine হুক বসিয়েছে (beforeCall thisObject-swap, যাতে নেটিভ `getSpace0` আসল পথে চলে)। একই মেথডে দ্বিতীয় `Pine.hook`-এর এই কোডবেসে কোনো নজির নেই, আর Pine-র chaining আচরণ গাছ থেকে যাচাই করা যায় না (pine-core এখানে vendored নেই)। তাই P80 P72-র হুকটাই বাড়িয়েছে: **একই MethodHook-এ P72-র beforeCall swap + P80-র afterCall result override** — ইনস্টল অর্ডার (P73 আগে, P72 পরে) কোনো অর্ধেককে কখনো unhook করতে পারে না।
- `Bcore/src/main/java/top/niunaijun/blackbox/app/BActivityThread.java`:
  - নতুন `applyPatch80FileSpaceOverride()` (Patch 80 সেকশন): scope-এ থাকা পথে একই কল থেকে একটা fresh jittered {free, avail} জোড়া নিয়ে মান বসায় — `getTotalSpace()` = totalBlocks×4096 (কখনো jitter নয়), `getFreeSpace()` = freeBlocks×4096, `getUsableSpace()` = availBlocks×4096 (avail = free − ১% reserved, একই জোড়া থেকে)। মানের উৎস P73-রটাই (`Patch73StatvfsProfile` + `jitteredPatch73FreeBlocks`) — দ্বিতীয় কোনো source of truth বানানো হয়নি; প্রোফাইলটা `installPatch72DataPathHooks`-এ একই seed থেকে আবার derive করা হয় (derivation deterministic — P73-র প্রোফাইলের সাথে total/base-free হুবহু মেলে), আর নেটিভে নতুন করে push করা হয়নি (P73 আগেই push করেছে)।
  - **প্রি-সোয়াপ পথ:** afterCall চলার সময় P72-র beforeCall `thisObject`-কে আসল CloneLab পথের File-এ বদলে ফেলতে পারে — scope টেস্ট তাই caller-এর দেখা পথেই চলে, P72-র নিজের reverse map (`fakePathFor`) দিয়ে ফিরিয়ে এনে। সোয়াপ হওয়া File ঠিক যে fake পথটা অ্যাপ দিয়েছিল সেটাতেই ফেরে; সোয়াপ না-হওয়া File নিজেই থাকে। আসল পথ কখনো লগ হয় না (প্রতি কলে কোনো LiveTrace লাইনই লেখা হয় না)।
  - **জিরো-গার্ড:** `Os.statvfs` খারাপ পথে throw করে (তাই P73-র hasThrowable গার্ডই যথেষ্ট), কিন্তু File-র মেথডগুলো 0 ফেরত দেয়, কখনো throw করে না (JDK চুক্তি: মান পাওয়া না গেলে 0L)। তাই আসল result 0 হলে সেটা "পথ নেই" মানে করে unforged পেরিয়ে যায় — নইলে in-scope-এ থাকা অস্তিত্বহীন ডিরেক্টরি 0-র বদলে ~৪৮ GiB দেখাত, API চুক্তি ভাঙত, আর নিজেই ধরা পড়ার মতো anomaly হতো।
  - `hookPatch72FileMethod`-এ নতুন overload (profile + kind সহ): তিনটে space মেথড এই overload দিয়ে বসে, বাকি বারোটা File মেথড আগের মতো null profile নিয়ে P72-শুধু আচরণ রাখে। Fail-open আগের মতো: পুরো afterCall try/catch-এ, hasThrowable আগে, `setResult` শুধু try-র ভেতরে।
  - ক্লোন শুরুতে একটাই `Patch80.FileSpace` LiveTrace লাইন (`installed total=128GiB free=38.0% (3/3)` — মান ৪৮ অক্ষরের cap-এর ভেতরে); প্রতি কলে কোনো লাইন নেই।
  - P73-র হুক, নেটিভ statvfs হুক, JNI push — কিছুই ছোঁয়া হয়নি। `java.io.File`-র অন্য কোনো মেথড (exists, mkdir, list, delete, length ইত্যাদি) ছোঁয়া হয়নি — P72-র data-path redirect ওদের ওপর নির্ভর করে।
- `Bcore/src/main/java/top/niunaijun/blackbox/app/HookHealth.java`: EXPECTED-এ "Data path" গ্রুপে তিনটে নতুন row — `fake.FileSpace.getFreeSpace` / `fake.FileSpace.getTotalSpace` / `fake.FileSpace.getUsableSpace`। P72-র `fake.DataPath.File.*` key গুলো reuse করা হয়নি ইচ্ছা করে: P72 ওই key-গুলোতে OK লেখে, আর পরে লিখলে P80-র status মুছে যেত — P80-র install failure লুকিয়ে যেত।
- `Bcore/src/main/java/top/niunaijun/blackbox/app/LiveTrace.java`: header-এ `Patch80.FileSpace` ব্যাখ্যার এক লাইন (রাউটিং, scope, জিরো-গার্ড, agreement band)।

## Agreement guarantee (জানা সীমা — চুপ করে ধরে নেওয়া হয়নি)
- total প্রতিটা read-এ একদম এক (totalBlocks×4096, কখনো jitter নয়)।
- একটাই read-এর {free, avail} জোড়া নিজের ভেতরে consistent (avail ≤ free — একই jittered জোড়া থেকে)।
- কিন্তু দুটো আলাদা read-এর মধ্যে free/avail [baseFree−1%, baseFree+1%] band-এ ঘোরে — তাই দুটো read-এর মান ২% পর্যন্ত (১২৮ GiB-তে ২.৬ GiB) আলাদা হতে পারে, আর পরের `getUsableSpace()` আগের `getFreeSpace()`-এর চেয়ে ১% পর্যন্ত বড় হতে পারে (cross-read usable ≤ free গ্যারান্টি নেই)। এটা P73-র Java↔native agreement-এরই আগের থেকে মেনে নেওয়া band — নতুন কিছু নয়, শুধু এখানে লিখে রাখা হলো।

## Patch 80 টেস্ট করার তালিকা (ফোনে)
1. সবুজ extract-triggered GitHub Actions বিল্ড (upload-triggered রানের সবুজ বিল্ড প্রমাণ নয়)।
2. P80 বিল্ড ফোনে রেখে fresh Mako (বা যেকোনো ক্লোন অ্যাপ) খুলে ~১৫ সেকেন্ড অপেক্ষা, তারপর সাথে সাথে Diagnostics এক্সপোর্ট।
3. Hook Health-এ তিনটে নতুন row `fake.FileSpace.getFreeSpace` / `.getTotalSpace` / `.getUsableSpace` OK (আর পুরোনো `fake.DataPath.File.*` তিনটেও আগের মতো OK — দুটো সেটই একই হুকের দুই অর্ধেক)।
4. LiveTrace-এ একটাই `Patch80.FileSpace` install লাইন (`installed total=...GiB free=...% (3/3)`); প্রতি কলে কোনো Patch80 লাইন নেই।
5. Mako লগইন স্ক্রিনে যায় কিনা (আগের মতো — P80 file I/O বদলায় না, শুধু তিনটে space মান)।
6. সিদ্ধান্তমূলক প্রমাণ (Diagnostics export-এর PROFILE FAKE CHECK / অ্যাপের নিজের storage পড়া): ক্লোনের ভেতরে `new File(getFilesDir().getPath()).getTotalSpace()` প্রোফাইল total (১২৮ বা ২৫৬ GiB) দেখায়, host-র আসল total নয়; `getFreeSpace()` / `getUsableSpace()` একই total-এর ভেতরে jitter করা মান দেখায়; আর অস্তিত্বহীন in-scope পথে `getFreeSpace()` 0 ফেরত দেয় (জিরো-গার্ড)।

## Patch 79 — P78-র use-after-free regression ফিক্স: RelocateInfo-র ফিল্ড এখন আসল std::string (2026-12-05)

## কী ভেঙেছিল — Diagnostics #31-র প্রমাণ
- P78 বসানোর পর Mako আর লগইন স্ক্রিনে যায় না: fresh Mako-তে `libflutter.so fstatat64` + `libflutter.so lstat64` patchlib লাইন আসে (dynSymCount কাজ করছে — প্রমাণিত), কিন্তু native redirect মৃত: fake data পথে fstatat64 → ENOENT, mkdirat → EACCES (x227 কল), আর logcat-এ পরিষ্কার throw: `PathAccessException: Creation failed, path = '/data/user/0/com.matchu.machat' (OS Error: Permission denied, errno = 13)` — `GetStorage._init:49 ← MkStore.init:16 ← main:72`। CREATE-PATH ফায়ার করে; CREATE-RET / OPEN-DONE / MKSTORE / RUNAPP / SPLASH কখনো ফায়ার করে না।
- **আসল কারণ (কোড নিজে পড়ে যাচাই, অনুমান নয়):** `IO.h`-তে `struct RelocateInfo { const char *targetPath; const char *relocatePath; };` — RAW pointer, std::string নয়। `IO.cpp`-র `IO::addRule` শুধু pointer দুটো store করে (`info.targetPath = targetPath;` — কোনো copy নেই)। আর P78-র `BoxCore.cpp`-র `addIORule` `IO::addRule(...)`-র ঠিক পরেই দুটো `ReleaseStringUTFChars` বসিয়েছিল, কমেন্টে দাবি করে "IO::addRule copies both strings into RelocateInfo (std::string assignment)" — এই দাবি **মিথ্যা**। Release করতেই rule-গুলো যে মেমোরির দিকে তাকিয়ে ছিল, সেটা free হয়ে যায় → use-after-free → `redirectPath`-এর `strstr(__path, info.targetPath)` আর কখনো match করে না → প্রতিটা পথ untranslated পেরিয়ে যায় → redirect মৃত। P78-র NOT_DONE-তে লেখা ছিল "যাচাই করা হয়েছে (`IO.cpp`-তে `std::string` assignment)" — সেটাও ভুল ছিল; `IO.cpp`-তে কোনো std::string ছিলই না।
- P78-র `g_relocateMutex` নির্দোষ — ছোঁয়া হয়নি। `dynSymCount` ফিক্স প্রমাণিতভাবে কাজ করছে — ছোঁয়া হয়নি। GSTOR rename + OPEN-DONE কাজ করছে — ছোঁয়া হয়নি।

## কী বদলানো হয়েছে — অপশন (b) PROPER, কারণ call-site মাত্র দুটো
- `RelocateInfo`-র দুই ফিল্ড পড়ে এমন জায়গা গোটা কোডবেসে (working copy + base দুটোতেই grep) মাত্র দুটো: `IO.cpp`-র `redirectPath` (strstr + `replace` কল) আর `IO::addRule` (assignment)। কোনো জায়গা ফিল্ডগুলোর address নেয় না, pointer store করে না। `replace()`-র signature `const char*` — তাই `.c_str()` দিলেই হয়। এই কারণে (b) নিরাপদ; (a) minimal (leak ফিরিয়ে আনা) দরকার পড়েনি।
- `Bcore/src/main/cpp/IO.h` (base থেকে নেওয়া, working copy-তে ছিল না — নতুন ফাইল হিসেবে delta-তে যাচ্ছে): `#include <string>` যোগ, দুই ফিল্ড `const char*` → `std::string`। এখন `addRule`-র assignment আসলেই string copy করে, তাই JNI buffer release করা নিরাপদ। কেন buffer কখনো release করা যাবে না (যদি field আবার raw pointer হয়) — সেই সতর্কতা কমেন্টে লেখা আছে।
- `Bcore/src/main/cpp/IO.cpp`: `redirectPath`-এ দুটো জায়গায় `info.targetPath.c_str()` / `info.relocatePath.c_str()`; `addRule`-তে Patch 79 কমেন্ট — assignment এখন copy করে, এটাই `addIORule`-র release-কে নিরাপদ করে।
- `Bcore/src/main/cpp/BoxCore.cpp`: `addIORule`-র ভুল কমেন্ট বদলে সত্যিটা লেখা — buffer release নিরাপদ **শুধু** RelocateInfo string-এর কপি রাখে বলেই; ভবিষ্যতে কেউ field আবার raw pointer করলে release করা যাবে না। Release কল দুটো যেমন ছিল তেমনই আছে (এখন নিরাপদ)। এর বাইরে `BoxCore.cpp` / `IO.cpp` / `IO.h`-তে আর কিছু বদলানো হয়নি।
- নতুন কোনো হুক নেই, তাই HookHealth-এ নতুন row নেই — EXPECTED list ছোঁয়া হয়নি।
- কোঅর্ডিনেটর-স্তরের বাড়তি ফিক্স (অডিটের F2): `dynSymCount()`-র DT_GNU_HASH chain walk-এ guard বসানো — corrupt chain-এ terminator bit না এলে `idx` ~1M পর্যন্ত হেঁটে chains array-র ~4 MB পরের মেমোরি পড়ত (ছোট lib-এর mapping পেরিয়ে install thread-এ SIGSEGV হতো)। এখন আগে বের করা dynsym count দিয়ে বাঁধা (`count != 0` হলে `idx >= count` মানেই corrupt)। `count == 0` হলে পুরোনো step cap-ই থাকে — residual risk NOT_DONE-এ।
- x227-র সমাধান (অডিট প্রমাণিত, ফিক্স লাগেনি): x227 আসলে `NativeIO.mundane` aggregate bucket-এর fold count — একটাই mkdirat হয়েছিল, বাকি 226টা ছিল আগের ১ সেকেন্ডের উইন্ডোতে চাপা পড়া অন্য mundane কল (font storm)। Dart retry নয় (mkdirat-entry লাইন একটাই), re-entrancy loop নয় (`ensureRedirectedParents` wrapper-কে re-enter করে না)।
- ডক নিট: LiveTrace-এর RACE CAVEAT-এ "10/10" → "11/11"; `NativeIO.mkdirat` লাইনের xN যে পুরো mundane bucket-এর count (mkdirat কলের নয়) — সেই বাক্যটা header-এ যোগ করা; `traceMkdirEntry`/`traceDataPathEntry`-র ভুল errno কমেন্ট ঠিক করা।

## Patch 79 টেস্ট করার তালিকা (ফোনে)
1. সবুজ extract-triggered GitHub Actions বিল্ড (upload-triggered রানের সবুজ বিল্ড প্রমাণ নয়)।
2. P79 বিল্ড ফোনে রেখে fresh Mako খুলে ~১৫ সেকেন্ড অপেক্ষা, তারপর সাথে সাথে Diagnostics এক্সপোর্ট।
3. Mako লগইন স্ক্রিনে যায় কিনা — এটাই সিদ্ধান্তমূলক প্রমাণ।
4. সহায়ক প্রমাণ: `libflutter.so fstatat64` + `libflutter.so lstat64` patchlib লাইন (P78-তেও ছিল), আর এবার CREATE-RET + OPEN-DONE ফায়ার করে কিনা — CREATE-RET ফায়ার করলেই redirect আবার বেঁচে আছে।
5. Mako-র `Network not stable` toast না থাকা, আর `GetStorage` PathAccessException আর না আসা।
6. redirectTarget লাইনগুলো আবার পরিষ্কার কিনা — #31-তে redirect করা পথগুলোতে অদ্ভুত অক্ষর (garble) ঢুকেছিল (dangling rule buffer-এর চিহ্ন); P79-তে সেটা আর থাকার কথা নয়।

## Patch 78 — Mako black screen ফিক্স: GOT scan-এর ভুল সীমা (STRSZ) সারানো + fstatat64/lstat64 slot libflutter-এ বসানো (2026-12-05)

## কেন — Diagnostics #30-র smoking gun
- P77-র marker-গুলো stall-টা পিন করেছে: MAIN-ENTRY → AFTER-ORIENT → AFTER-UIMODE → AFTER-CRYPTO → GSTOR-DIR-OK → GSTOR-EXISTS-YES (25.203) → `NativeIO.mkdirat-entry /data/user/0/com.matchu.machat` (25.206) → redirectTarget EEXIST (25.209)। তারপর TOTAL Dart silence — MAIN-AFTER-MKSTORE নেই, RUNAPP নেই, SPLASH-BUILD নেই, gate ইভেন্ট নেই, flutter error নেই, storage ফাইলের কোনো stat/open/read নেই।
- **stall-টা `File.createSync(recursive: true)` — SYNCHRONOUS, কোনো continuation-এর ভেতরে আটকে থাকার জায়গা নেই** (Blutter asm নিজে পড়ে যাচাই: `_getFile` 0x6a44ec, `existsSync` GDT +0xd64 0x6a4548, `tbz w0, #4, #0x6a4578` 0x6a4554, fall-through 0x6a4558–0x6a4574 `createSync(recursive: true)` GDT -0xacf, 0x6a4578 return site; createSync-এর পরে কোনো AwaitStub নেই)। এটা শুধু return করতে পারে বা throw করতে পারে। Throw করলে কোনো FATAL/flutter exception হয় না — শুধু একটা logcat "Unhandled exception" লাইন — আর #30-তে Mako process-এর একটাও logcat লাইন নেই, তাই ওই লাইনের অনুপস্থিতি কিছুই প্রমাণ করে না।
- **Smoking gun:** #30-র গোটা export-এ `NativeIO.patchlib` লাইন মাত্র ৩টা — `libyx_alog.so mkdir`, `libCNamaSDK.so mkdir`, `libflutter.so mkdirat`। `libflutter.so fstatat64` নেই, `libflutter.so lstat64` নেই — ওই GOT slot-গুলো libflutter-এ কখনো পড়েনি। Dart SDK-র `Directory::Exists` একটাই `fstatat64(AT_FDCWD, path, &st, 0)` — unhooked অবস্থায় সেটা fake পথ `/data/user/0/com.matchu.machat` (host-এ নেই) দেখে ENOENT ফেরত দেয় → Exists false → mkdirat EEXIST-এর re-check-ও false → Create false → `_File.createSync` synchronously `FileSystemException("Creation failed")` throw করে → main()-এর 0x9e1700 await-এ unhandled async error → black screen। এটাই H1 (favoured); H2 (createSync সফল, তারপর `File.open` await কখনো শেষ হয় না) determinism দিয়ে প্রায় বাতিল — pre-check আর re-check একই native পথ নেয়।
- **আসল কারণ (কোড-পড়া + ফোনের আসল libflutter.so দিয়ে প্রমাণিত, অনুমান নয়):** `NativeIOHook.cpp`-র relocation scan-এ symbol index-এর সীমা ভুল টেবিলের সাইজ দিয়ে মাপা হতো:
  ```cpp
  uint64_t symOff = symIdx * sizeof(ElfW(Sym));  // 24
  if (strsz == 0 || symOff >= strsz) continue;    // STRSZ = STRING table-র সাইজ!
  ```
  symtab-র offset (symIdx×24)-কে string-table-র সাইজের সাথে তুলনা করা হয়েছে। ফোনের libflutter.so-তে (size 11747864, #30-র extract লাইনের সাথে মিলে) DT_STRSZ = 9227, তাই index ≥ 385-এর সব symbol নীরবে skip হতো — কোনো লগ নেই, কোনো HookHealth failure নেই, count শুধু কম থাকে। `readelf --dyn-syms` দিয়ে যাচাই:
  | symbol | index | symOff | ফল |
  |---|---|---|---|
  | mkdirat | 175 | 4200 | পাস — তাই patchlib-এ `libflutter.so mkdirat` আছে, mkdirat-entry ফায়ার করে |
  | openat | 181 | 4344 | পাস — base.gs-র open leg আগে থেকেই ঢাকা (openat64 libflutter import-ই করে না; LP64-তে openat64 → openat) |
  | fstatat64 | 417 | 10008 | SKIP — Dart-এর re-check unhooked |
  | lstat64 | 423 | 10152 | SKIP |
  | fstat64 | 399 | 9576 | SKIP |
  | getifaddrs | 408 | 9792 | SKIP (তাই coverage netlink=0-ও এরই লক্ষণ: sendmsg 405, sendto 413, recvmsg 403 সব SKIP) |
  | readlinkat 424, unlink 434 | — | — | SKIP |
  | socket 350, connect 344, getaddrinfo 348, ioctl 132 | — | — | পাস (তাই dns=2, conn=2 এসেছে) |
  দুটো জায়গায় একই ভুল ছিল: `hookCallback` scan (মূল GOT patcher) আর `scanLoaderSymbolsInLibdl` (libdl-র `__loader_dlopen` খোঁজা)। Wrapper-গুলো (`my_fstatat64`, `my_lstat64`, `my_openat`) নিজেরা ঠিকই redirect করে — ওদের কোড পড়ে যাচাই করা হয়েছে — শুধু slot-ই কখনো বসেনি। `my_mkdirat` ফিরেছে সেটাও প্রমাণিত (দুটো JNI round-trip সম্পূর্ণ, এই পথে কোনো lock নেই, tail আটকাতে পারে না) — তাই mkdirat wrapper / ensureRedirectedParents / P76 ছোঁয়া হয়নি।
- **P77 marker-নামের সংশোধন (INVERTED ছিল):** 0x6a4558 আসলে existsSync==FALSE শাখা (create পথ — fresh install-এ ফায়ার করেছে, ফাইল তখন ছিল না), 0x6a4578 আসলে existsSync==TRUE শাখার target + দুই শাখার common return site। P77-র GSTOR-EXISTS-YES/NO নাম দুটোই উল্টো ছিল — P78-এ rename করা হয়েছে (নিচে দেখুন)।

## ঠিকানা যাচাই (নতুন + rename করা মার্কার, Blutter asm থেকে নিজে পড়ে যাচাই করা)
| মার্কার | ঠিকানা | asm প্রমাণ |
|---|---|---|
| GSTOR-CREATE-PATH (আগে GSTOR-EXISTS-YES) | 0x6a4558 | `_getFile`-এ tbz (0x6a4554)-এর fall-through — existsSync FALSE → `createSync(recursive: true)` (r2=true, GDT -0xacf) |
| GSTOR-CREATE-RET (আগে GSTOR-EXISTS-NO) | 0x6a4578 | দুই শাখার common return site (`ldur x0, [fp, #-0x10]; b ReturnAsyncStub`) — fresh install-এ ফায়ার করলেই createSync ফিরেছে (discriminator (a)) |
| GSTOR-OPEN-DONE (নতুন) | 0x6a5658 | `_getRandomFile`-এ File.open await-এর AwaitStub (0x6a5654)-এর পরের প্রথম নির্দেশ (`mov x2, x0`, তারপর field_13 store) — ফায়ার করলেই File.open(mode: append) শেষ হয়েছে (discriminator (b)) |
- createSync-এর পরের chain (Worker A যাচাই): `File::Create` `<docsDir>/base.gs` খোলে `openat64(O_RDONLY|O_CREAT|O_CLOEXEC)` + fstat64(fd) দিয়ে; তারপর `_getRandomFile` (0x6a55b8) `File.open(mode: append)` করে IOService দিয়ে (fstatat64 + openat64(O_RDWR|O_CREAT) + lseek64) → AwaitStub 0x6a5654 → 0x6a5658-এ field_13 store; তারপর `_init` (0x93b04c) `lengthSync()` → খালি হলে flush() নইলে `_readFile()`। এই chain-এর প্রতিটা native কল এখন redirect-ঢাকা: fstatat64 (ফিক্স), openat (আগে থেকেই), fstat64(fd) (fd-ভিত্তিক, redirect লাগে না)।
- Install count বদলেছে: startup marker এখন **১১টা** (১০ P77 + ১ GSTOR-OPEN-DONE) — install লাইন এখন `"[MAKO-GATE] 11/11 startup markers installed"`; ৩১টা login-gate হুক অপরিবর্তিত (31/31); মোট proven address 41 → 42।

## কী বদলানো হয়েছে (file:line)
- **`Bcore/src/main/cpp/Hook/NativeIOHook.cpp` (মূল ফিক্স):**
  - নতুন `dynSymCount(symtab, strtab, gnuHash, sysvHash)` helper — .dynsym entry সংখ্যা বের করে: (a) .dynsym→.dynstr layout দূরত্ব (upper bound — libflutter: 618, আসল 553; gap-এ .gnu.version/.gnu.version_r/.gnu.hash থাকে, region-টা mapped file bytes, তাই index এর ভেতরে থাকলে শুধু garbage নাম পড়তে পারে, fault নয়; st_name < strsz চেক + g_entries নাম-মিল GOT write-এর আগে দাঁড়িয়ে থাকে), (b) DT_HASH nchain (exact, থাকলে), (c) DT_GNU_HASH bucket/chain walk (libflutter-এ exact: 553 == 553 .dynsym entry, readelf দিয়ে যাচাই; trailing undefined symbol undercount করতে পারে বলে এটা শুধু layout bound বাড়ায়, কমায় না)। কিছুই বের না হলে 0 ফেরত দেয় — caller তখন পুরোনো strsz guard-ই রাখে (P77-র চেয়ে খারাপ কখনো নয়)।
  - `hookCallback` scan + `scanLoaderSymbolsInLibdl` — দুটোতেই DT_GNU_HASH/DT_HASH tag পড়া হয়, `symCount` বের করা হয়, আর ভুল guard-টা বদলে `symIdx >= symCount` করা হয়েছে (fallback-এ পুরোনো guard)। এই একটা বদলেই libflutter-এ fstatat64/lstat64/fstat64/getifaddrs/sendmsg/sendto/recvmsg/readlinkat/unlink slot বসে।
  - নতুন `isDataPath()` + `traceDataPathEntry()` (entry trace — `traceMkdirEntry`-র মতো নিজের per-(api,path) key, mundane bucket-এ ফেলা হয় না; path-চেক traceGate-র আগে, তাই hot open/stat পথে non-data ফাইলে খরচ শুধু দুটো strncmp) + `traceFstatat64DataPath()` (post-call, result + errno — `traceSensitivePath` /data/user/0/...-তে নীরব থাকে, তাই re-check কোনো export-এ দেখা যেত না; শুধু redirected data path বা /data/user|/data/data পথে লাইন দেয়)।
  - `my_fstatat64`: resolve-র পরে entry trace (`NativeIO.fstatat64-entry`, resolved absolute পথে) + real call-এর পরে data-path post-call লাইন (`NativeIO.fstatat64`, result + errno)। `traceSensitivePath` আগের মতোই আছে (/proc ইত্যাদির জন্য)।
  - `my_openat`: একদম শুরুতে data-path entry trace (`NativeIO.openat-entry`) — base.gs open একটাই কল, post-call `traceOpen` লাইন mundane bucket-এ fold হয়ে যেতে পারে, তাই entry লাইনই প্রমাণ করে open চেষ্টা হয়েছিল। `my_mkdirat` / `ensureRedirectedParents` / P76 ছোঁয়া হয়নি।
- **`Bcore/src/main/cpp/IO.cpp` (latent race ফিক্স, ছোট + নিরাপদ):** `relocate_rule` (`std::list`) এখন `g_relocateMutex` দিয়ে গার্ড করা — `redirectPath` (প্রতি wrapped native call-এ পড়ে) আর `addRule` (Java setup থেকে `NativeCore.addIORule`) দুটোতেই lock। Deadlock যাচাই: কোনো পক্ষই এই lock ধরে অন্য কোনো lock নেয় না — `redirectPath` শুধু strstr/replace/malloc করে, `addRule` শুধু string copy + push_back করে, আর mkdirat পথ আজ কোনো lock নেয় না — এখনো নেয় না, শুধু `redirectPath`-এর ভেতরে এই একটা lock নিয়ে ছেড়ে দেয়, nested call নেই। `#include <mutex>` যোগ করা হয়েছে।
- **`Bcore/src/main/cpp/BoxCore.cpp`:**
  - `addIORule`-র GetStringUTFChars leak সারানো — দুটো buffer-ই এখন `ReleaseStringUTFChars` দিয়ে ছাড়া হয় (`IO::addRule` দুটো string-ই `RelocateInfo`-তে copy করে, তাই call-এর পরেই ছাড়া নিরাপদ)।
  - নতুন HookHealth verdict `native.NativeIOHook.fstatat64` (`recordNativeSymbolHealth`, symbol "fstatat64") — coverage লাইনের fstatat=N (fstatat+fstatat64 slot sum) আর patchlib লাইন `"libflutter.so fstatat64"`-ই per-lib প্রমাণ।
- **`Bcore/src/main/cpp/Hook/MakoGateHook.cpp` / `.h`:**
  - GSTOR marker rename: `kGstorExistsYes` → `kGstorCreatePath` (0x6a4558), `kGstorExistsNo` → `kGstorCreateRet` (0x6a4578); callback/wrapper/Trace API/HookHealth key সব rename (`GSTOR-CREATE-PATH` / `GSTOR-CREATE-RET`)।
  - নতুন marker GSTOR-OPEN-DONE (0x6a5658, `doGstorOpenDone` / `onGstorOpenDone`, HookHealth `mako.Gate.GSTOR-OPEN-DONE`)।
  - `kStartupSites[]` ১০ → ১১; install লাইন + HookHealth verdict + ALOGD এখন 11/11 (`okCount == 11`, partial লাইনে "/11")। ৩১টা gate হুক অপরিবর্তিত। `.h`-এ "41 proven addresses" → 42, "31 of the 41" → "31 of the 42"।
  - GSTOR ঠিকানার কমেন্ট ব্লক সংশোধন (inversion-এর প্রমাণসহ) + 0x6a5658-র বিবরণ।
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/HookHealth.java`:** EXPECTED row — GSTOR-EXISTS-YES/NO বাদ, GSTOR-CREATE-PATH / GSTOR-CREATE-RET / GSTOR-OPEN-DONE যোগ (মোট marker row ১১); নতুন row `native.NativeIOHook.fstatat64` + live refresh key `NATIVE_IO_HOOK_FSTATAT64_KEY` (`refreshNativeIOHookLocked`-এ `refreshNativeIOHookKeyLocked(..., "fstatat64")`)। না-ফায়ার করা marker আগের মতোই "not attempted yet" থাকে — সেটাই diagnosis।
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/LiveTrace.java`:** header ডকে P77 অনুচ্ছেদের GSTOR বাক্য সংশোধন (উল্টো বিবরণ বদলে CREATE-PATH/CREATE-RET) + P78 অনুচ্ছেদ (guard বাগ, fstatat64/openat-entry লাইন, decision table)।
- **MakoGate ছাড়া আর কোনো আচরণ বদলায়নি:** BuildID + snapshot-hash যাচাই একই, 10 s delay একই, 5000-line cap একই, P72/P73 হুক একই, mkdirat wrapper একই।

## ফোনে যাচাই (প্রমাণের ধাপ) + decision table
1. Extract-triggered GitHub Actions বিল্ড সবুজ হতে হবে (upload-triggered রান প্রমাণ নয়)।
2. Mako fresh install করে খুলুন, ~১৫ সেকেন্ড অপেক্ষা করুন, তারপরপরই Diagnostics export নিন।
3. প্রথমে দেখুন: `"[MAKO-GATE] 11/11 startup markers installed"` (verify-র ~০.১–০.৫ সেকেন্ড পরে) → ~১০ সেকেন্ড পরে `"[MAKO-GATE] 31/31 hooks installed"`। 11/11 লাইন না থাকলে startup মার্কার বসেইনি — সেটাই প্রথম সমস্যা।
4. **নির্ণায়ক চেক — Mako লগইন স্ক্রিনে পৌঁছেছে কিনা।** পৌঁছালে ফিক্স কাজ করেছে।
5. LiveTrace-এ দেখুন: `NativeIO.patchlib` লাইনে **`libflutter.so fstatat64`** আর **`libflutter.so lstat64`** — দুটো থাকলেই slot libflutter-এ পড়েছে প্রমাণিত। `NativeIO.fstatat64` লাইনে `/data/user/0/com.matchu.machat -> .../blackbox/data/user/0/com.matchu.machat` (ok, errno ছাড়া) — re-check সফল। `NativeIO.openat-entry` লাইনে base.gs-র open চেষ্টা। Hook Health-এ `native.NativeIOHook.fstatat64` OK ("fstatat64 slots patched: N total", N ≥ 1) + `native.NativeIOHook.lstat64` OK; coverage লাইনে fstatat=N আগের 0 থেকে বেড়েছে।
6. Marker decision table (fresh install):
   - GSTOR-CREATE-PATH ফায়ার করেছে, GSTOR-CREATE-RET করেনি → **createSync throw করেছে (H1) — ফিক্স বসেনি।** তখন `NativeIO.fstatat64` লাইনের errno দেখুন (ENOENT থাকলে slot এখনো পড়েনি বা redirect হয়নি)।
   - CREATE-RET ফায়ার করেছে, GSTOR-OPEN-DONE করেনি → **H2 — File.open await কখনো শেষ হয়নি** (পরের প্যাচের টার্গেট)।
   - দুটোই ফায়ার করেছে → stall তার পরে (`_init`-এর lengthSync/flush/`_readFile`)।
   - CREATE-RET + OPEN-DONE + MAIN-AFTER-MKSTORE + RUNAPP + SPLASH-BUILD → প্রথম frame হয়েছে, লগইন স্ক্রিন আসা উচিত।

## Patch 77 — Mako black screen-এর stall পিন করা: MEASUREMENT ONLY, ফিক্স নয় (2026-12-05)

## কেন — Diagnostics #28
- P76-র পরেও Mako BLACK — profile-স্বাধীন (user 1 PROFILE-SKIPPED-ও black), FATAL 0, flutter exception 0, Mako.Gate ইভেন্ট 0, Toast 0, SurfaceView লাইন 0।
- stall-টা libapp.so load-এর পরে, কোনো Dart activity-র আগে: #48 (P71, known-good) libapp verify-র ~০.৬ সেকেন্ড পরেই Dart activity-তে ফেটে পড়ে (DNS, connect, access sweep, Adjust/Netease, sensor, Toast); #28 কখনো করে না। divergence শুরু হয় verify-র ~০.৬ সেকেন্ড পরে — অর্থাৎ Dart `main()`-এর pre-runApp phase বা isolate/engine startup-এর ভেতরে।
- P76-র GetStorage crash ফিক্স কাজ করেছে: #28:729-এ GOT-হুক করা mkdir/mkdirat data dir-এ ফায়ার করে `EEXIST` ফেরত দিয়েছে, coverage mkdir=1 (install #5)। P76-র সব বদল কোড-পড়ে hang-এর কারণ হিসেবে বাতিল। P72 data-path fake-ই প্রধান সন্দেহের অঞ্চল (#27-র crash প্রমাণ করেছে Dart-এর প্রথম file op-ই fake পথে যায়), কিন্তু ঠিক কোন await আটকে আছে তা প্রমাণিত নয় — তাই measurement, ফিক্স নয়।
- Mako `main()` (Blutter asm, `whisper/main.dart`, `::main` 0x9e15e0) runApp-এর আগে ক্রমানুসারে await করে: `SystemChrome.setPreferredOrientations`, `SystemChrome.setEnabledSystemUIMode`, `CryptoWorker.init` (Isolate.spawn), `MkStore.init` (GetStorage.init ×2)। MkStore.init-এর পর runApp পর্যন্ত সব sync/fire-and-forget। splash WHITE (Container colour all-1.0 + app icon) — প্রথম frame-এর পরে আটকালে সাদা দেখাত, কালো নয় — কালো মানে প্রথম frame-ই হয়নি।
- `flutter_callback_cache.json` ENOENT BENIGN (fresh install, #27-তেও ছিল যেখানে Dart তার পরে এগিয়েছিল)।

## ঠিকানা যাচাই (সবগুলো Blutter asm থেকে নিজে পড়ে যাচাই করা)
| মার্কার | ঠিকানা | asm প্রমাণ |
|---|---|---|
| MAIN-ENTRY | 0x9e15e0 | `::main` EnterFrame (`// ** addr: 0x9e15e0`) |
| MAIN-AFTER-ORIENT | 0x9e1660 | setPreferredOrientations-এর AwaitStub (0x9e165c)-এর পরের প্রথম নির্দেশ — `bl setEnabledSystemUIMode` |
| MAIN-AFTER-UIMODE | 0x9e1670 | setEnabledSystemUIMode-এর AwaitStub (0x9e166c)-এর পরের প্রথম নির্দেশ |
| MAIN-AFTER-CRYPTO | 0x9e16d0 | CryptoWorker.init-এর AwaitStub (0x9e16cc)-এর পরের প্রথম নির্দেশ |
| MAIN-AFTER-MKSTORE | 0x9e1704 | MkStore.init-এর AwaitStub (0x9e1700)-এর পরের প্রথম নির্দেশ — `bl FaceVerify::configure` |
| MAIN-RUNAPP | 0x9e1780 | `bl runApp` call site |
| SPLASH-BUILD | 0xb64150 | `_SplashScreenState.build` EnterFrame (`// ** addr: 0xb64150`) — control: প্রথম frame হলেই ফায়ার করে |
| GSTOR-DIR-OK | 0x6a45cc | `_fileDb`-তে `_getImplicitDir`-এর AwaitStub (0x6a45c8)-এর পরের প্রথম নির্দেশ |
| GSTOR-CREATE-PATH | 0x6a4558 | `_getFile`-এ `tbz w0, #4, #0x6a4578` (0x6a4554)-এর fall-through — existsSync==FALSE, createSync(recursive: true) পথ [P78 সংশোধন: P77-এ GSTOR-EXISTS-YES / exists==true লেখা ছিল — উল্টো ছিল] |
| GSTOR-CREATE-RET | 0x6a4578 | দুই শাখার common return site — `_getFile` ফিরেছে; fresh install-এ ফায়ার করলেই createSync ফিরেছে [P78 সংশোধন: P77-এ GSTOR-EXISTS-NO / exists==false, সরাসরি return লেখা ছিল — উল্টো ছিল] |
| GSTOR-OPEN-DONE | 0x6a5658 | [P78 নতুন] `_getRandomFile`-এ File.open await-এর পরের প্রথম নির্দেশ — File.open শেষ হয়েছে |
- **সংশোধন (একটা ঠিকানা বদলেছে, drop করা হয়নি):** ব্রিফে GSTOR-DIR-OK 0x6a45c8 দেওয়া ছিল — কিন্তু 0x6a45c8 আসলে `bl AwaitStub` নিজেই। ওটায় হুক বসালে await ENTER করার সময় ফায়ার করত — `_getImplicitDir` ফেরার আগে — যা ব্রিফের উদ্দেশ্য ("platform channel কখনো reply করেনি" বনাম "create কখনো ফেরেনি" আলাদা করা) পূরণ করত না। P71-র UID-AWAIT নজির অনুযায়ী (0x718494 = AwaitStub 0x718490-এর পরের প্রথম নির্দেশ) return site 0x6a45cc ব্যবহার করা হয়েছে। কোড-কমেন্ট, LiveTrace header আর NOT_DONE.md-তে এই সংশোধন লেখা আছে।
- কোনো মার্কার drop করা হয়নি — ১০টার ১০টাই asm-এ যাচাই হয়েছে।

## সবচেয়ে বড় সিদ্ধান্ত — install split (ব্রিফের "31 → 41 সব জায়গায়" নির্দেশ মানা হয়নি, কারণ সহ)
- ব্রিফ বলেছিল 10 s P66 delay থাকবে, আর install-count literal 31 → নতুন total (41) হবে সব জায়গায়। এই দুটো নির্দেশ একসাথে মানা যায় না: `main()` চলে libapp verify-র ~০.৬ সেকেন্ড পরে — 10 s delay-এ install করলে main() শেষ হওয়ার অনেক পরে হুক বসত, ১০টা মার্কারের একটাও কখনো ফায়ার করতে পারত না। delay-সহ 41-count প্যাচ হতো মৃত কোড।
- তাই install দুই ভাগে: **১০টা startup মার্কার verify-র পরপরই বসে** (`installStartupMarkers`, একই BuildID/snapshot যাচাই + একই shadowhook-init preamble), আর **৩১টা login-gate হুক আগের মতোই 10 s delay-র পরে বসে** (অপরিবর্তিত, এখনো 31/31)। একটাই 41/41 লাইন কখনো সত্য হতো না — দুই গ্রুপ দুই সময়ে বসে — তাই count আলাদা রাখা হয়েছে: `"[MAKO-GATE] 10/10 startup markers installed"` (immediate) + `"[MAKO-GATE] 31/31 hooks installed"` (~১০ সেকেন্ড পরে)।
- Early install P63-র প্রশ্নটা আবার তোলে (isolate startup-এর সময় install করলে মাঝে মাঝে splash-এ hang)। কিন্তু P66-র নিজের বিশ্লেষণেই torn-instruction mechanism বাতিল (একটাই atomic 4-byte store), callback-গুলো সবচেয়ে হালকা (একটা emit, register read নেই), আর বিকল্পটা (delayed install) নিশ্চিতভাবে মৃত মার্কার। P77-তে splash-এ hang হলে early install-ই সন্দেহভাজন — install লাইনের timestamp দেখে জানা যাবে।
- Race caveat (export পড়ার নিয়ম): ফায়ার করা মার্কার নির্ণায়ক; না-ফায়ার করা মার্কার নির্ণায়ক শুধু তখনই, যখন `"10/10 startup markers installed"` লাইনের timestamp main()-এর run-এর (~verify-র ০.৬ সেকেন্ড পরে) আগে। install main()-এর পরে পড়লে আগের মার্কারের অনুপস্থিতি কিছুই প্রমাণ করে না (দেরিতে install)। এই race ছোট করতে watcher poll 500 ms → 100 ms করা হয়েছে (10 মিনিট timeout একই: 6000 × 100 ms); ৩১টা gate হুকের 10 s delay অপরিবর্তিত।

## কী বদলানো হয়েছে (file:line)
- **`Bcore/src/main/cpp/Hook/MakoGateHook.cpp`:**
  - নতুন ১০ ঠিকানার constant (`kMainEntry` 0x9e15e0 … `kGstorExistsNo` 0x6a4578) + Patch 77 কমেন্ট ব্লক (stall প্রমাণ, GSTOR-DIR-OK সংশোধন, install split-এর কারণ)।
  - নতুন ১০টা entry-only marker callback (`doMainEntry` … `doGstorExistsNo`) — P68/P69/P70/P71 নজির: `(void) ctx;` + একটা `emitMakoTrace`, register read নেই, decode নেই; sample key null (প্রতিটা fire লেখা হয়)। প্রতিটা marker প্রথম fire-এ নিজের HookHealth row-ও একবার লেখে (`recordMarkerHealthOnce`, atomic flag — প্রতি marker প্রতি process-এ একটাই JNI up-call)।
  - নতুন ১০টা `on*` wrapper (errno save/restore + try/catch, আগের wrapper-গুলোর মতো)।
  - নতুন `kStartupSites[]` + `installStartupMarkers(base)` — 10/10 install লাইন + HookHealth `mako.Gate.startup` verdict (OK "10/10 startup markers installed" / FAILED "failed: ...")।
  - `watcherMain`: verify-র পরপরই `installStartupMarkers(base)` ডাকা হয়, তারপর আগের মতো 10 s sleep, তারপর `installHooks(base)` (৩১টা, অপরিবর্তিত — 31/31 লাইন, reason আর ALOGD একই)।
  - `kWatcherPollMs` 500 → 100, `kWatcherTries` 1200 → 6000 (timeout ১০ মিনিট একই)।
- **`Bcore/src/main/cpp/Hook/MakoGateHook.h`:** "31 proven addresses" → 41 মোট (৩১ delayed + ১০ early); Patch 77 অনুচ্ছেদ (১০ ঠিকানা + decision table + install split); P66 অনুচ্ছেদে 31/31 লাইনের ব্যাখ্যা (delayed install-এর সময়)।
- **`Bcore/src/main/cpp/Hook/NativeIOHook.cpp`:**
  - `traceMkdirEntry()` (নতুন) + `my_mkdir` / `my_mkdirat`-এর একদম শুরুতে ডাক — tryRedirect/ensureRedirectedParents-এর আগে। নিজের per-(api,path) key (`NativeIO.mkdir-entry|…` / `NativeIO.mkdirat-entry|…`), shared `NativeIO.mundane` 1/sec bucket-এ ফেলা হয় না — একটা Dart mkdirat-ও সবসময় একটা লাইন দেয়। post-call `traceOpen` লাইন আগের মতোই আছে।
  - Per-library patch logging: `recordPatchLib()` (mkdir/mkdirat/lstat64/fstatat64 slot patch হলে `"<basename> <symbol>"` — যেমন `libflutter.so mkdirat` — bounded vector-এ রাখে, ১২৮ max, dedup) + `emitPatchLibTrace()` / `emitPatchLibIfNew()` (scan-এর পরে `doInstallLocked` থেকে flush — LiveTrace api `NativeIO.patchlib`, null key, coverage cap-এর বাইরে)। Recording `dl_iterate_phdr` callback-এর ভেতরে — শুধু strcmp + push_back, JNI/file I/O নেই; flush scan-এর বাইরে। ALOGD বাতিল: #28-এ একটাও `NativeIOHook:` logcat লাইন নেই — ALOGD export-এ পৌঁছাত না।
- **`Bcore/src/main/cpp/BoxCore.cpp`:** দুই নতুন HookHealth verdict — `native.NativeIOHook.mkdir-entry` আর `native.NativeIOHook.patchlib` (OK = real resolved, FAILED = dlsym NULL; non-ARM-এ SKIPPED)।
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/HookHealth.java`:** ১৩ নতুন EXPECTED row — `mako.Gate.startup` + ১০ marker key (`mako.Gate.MAIN-ENTRY` … `mako.Gate.GSTOR-EXISTS-NO`) + `native.NativeIOHook.mkdir-entry` + `native.NativeIOHook.patchlib`। না-ফায়ার করা marker "not attempted yet"-ই থাকে — সেটাই diagnosis (install লাইনের timestamp-এর সাথে পড়তে হবে)।
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/LiveTrace.java`:** header ডকে Patch 77 — দুই install লাইন, ১০ মার্কার + decision table, race caveat; coverage অনুচ্ছেদে mkdir-entry + patchlib লাইনের ব্যাখ্যা।
- **MakoGate ছাড়া আর কোনো আচরণ বদলায়নি:** BuildID + snapshot-hash যাচাই একই, 10 s delay একই, 5000-line cap একই, P72/P73 হুক একই।

## ফোনে যাচাই (প্রমাণের ধাপ) + decision table
1. Extract-triggered GitHub Actions বিল্ড সবুজ হতে হবে (upload-triggered রান প্রমাণ নয়)।
2. Mako fresh install করে খুলুন, ~১৫ সেকেন্ড অপেক্ষা করুন, তারপরপরই Diagnostics export নিন (দেরি করলে ring buffer থেকে মুহূর্তটা হারিয়ে যাবে)।
3. প্রথমে দুই install লাইনের timestamp দেখুন: `"[MAKO-GATE] libapp.so build verified …"` → তারপর `"[MAKO-GATE] 10/10 startup markers installed"` (verify-র ~০.১–০.৫ সেকেন্ড পরে হওয়া উচিত) → ~১০ সেকেন্ড পরে `"[MAKO-GATE] 31/31 hooks installed"`। 10/10 লাইন না থাকলে startup মার্কার বসেইনি — সেটাই প্রথম সমস্যা।
4. তারপর marker sequence পড়ুন — **শেষ যে marker ফায়ার করেছে, সেটাই stall point:**
   - MAIN-ENTRY কখনো ফায়ার করেনি (আর 10/10 লাইন main()-এর আগেই ছিল) → isolate কখনো main()-এ ঢোকেনি।
   - MAIN-AFTER-ORIENT ফায়ার করেছে, MAIN-AFTER-UIMODE করেনি → stall `setPreferredOrientations` await-এ।
   - MAIN-AFTER-UIMODE ফায়ার করেছে, MAIN-AFTER-CRYPTO করেনি → stall `setEnabledSystemUIMode` await-এ।
   - MAIN-AFTER-CRYPTO ফায়ার করেছে, MAIN-AFTER-MKSTORE করেনি → stall `CryptoWorker.init` (Isolate.spawn) বা `MkStore.init` — GSTOR লাইন দেখুন: GSTOR-DIR-OK ফায়ার করলে `_getImplicitDir` ফিরেছে, stall তার পরে (`_getPath`/create); GSTOR-DIR-OK না ফায়ার করলে platform channel reply-ই আসেনি; GSTOR-CREATE-PATH ফায়ার করলে `_getFile` create পথ নিয়েছে, GSTOR-CREATE-RET ফায়ার করলে `_getFile` ফিরেছে (P78-এ নাম সংশোধন — P77-র GSTOR-EXISTS-YES/NO উল্টো ছিল)।
   - MAIN-AFTER-MKSTORE ফায়ার করেছে, MAIN-RUNAPP করেনি → stall sync stretch-এ (`FaceVerify.configure` / `Get.put` / `ThemeService.load`)।
   - MAIN-RUNAPP ফায়ার করেছে, SPLASH-BUILD করেনি → runApp চলেছে কিন্তু প্রথম frame হয়নি।
   - SPLASH-BUILD ফায়ার করেছে → প্রথম frame তৈরি হয়েছিল — black-screen রিপোর্টটা আবার যাচাই করতে হবে (হয়তো splash-এর পরের screen-এ stall)।
5. `NativeIO.patchlib` লাইনে `libflutter.so mkdirat` / `libflutter.so lstat64` আছে কিনা দেখুন — থাকলে slot libflutter-এ পড়েছে প্রমাণিত; না থাকলে + mkdir=0 হলে slot কখনো libflutter-এ পড়েনি। `NativeIO.mkdirat-entry` লাইনে Dart-এর mkdirat কলটা (fake পথ) দেখা যাবে।
6. Hook Health-এ `mako.Gate.startup` OK + ফায়ার করা marker-গুলোর row OK থাকবে; না-ফায়ার করা marker "not attempted yet"।

## প্রমাণের অবস্থা (সৎভাবে)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + ফোনে fresh Diagnostics এক্সপোর্ট।** এই VM-এ JDK/Android SDK/NDK নেই।
- **এই প্যাচ black screen সারায় না — শুধু মাপে।** দাবি শুধু "কোড লেখা, স্ক্যান করা, zip যাচাই করা" — "কাজ করে" নয়। কোন marker ফায়ার করে, সেটাই পরের ফিক্সের সিদ্ধান্ত দেবে।

## Patch 76 — Mako black screen ফিক্স: redirected mkdirat-এর missing parent বানানো + fstatat/lstat64 যাচাই (2026-12-05)

## কেন — Diagnostics #27
- Mako-র Dart `main()` 15:14:33.522-এ মরে `PathNotFoundException` — `GetStorage._init` `/data/user/0/com.matchu.machat` (P72-র FAKE data dir) বানাতে গিয়ে `ENOENT` — কোনো UI তৈরির আগেই; SurfaceView 15:14:44.830-এ disconnect, একটা frame-ও আঁকেনি; FATAL 0।
- ব্রিফের ধারণা ভুল ছিল: `my_mkdir`/`my_mkdirat`-এ কোনো LiveTrace লাইনই ছিল না, তাই "#27-এ native mkdir লাইন নেই" দিয়ে হুক ফায়ার করেছে কিনা বোঝা যায় না।
- নির্ণায়ক errno: redirect না হলে fake পথে `mkdirat` দিত `EACCES` (parent `/data/user/0` আছে, clone UID-র write নেই)। দেখা errno 2 (`ENOENT`) — মানে হুক ফায়ার করেছিল, redirect হয়েছিল, তারপর ভেতরে ফেল করেছে। দুটো উপ-কারণ: (i) redirected real parent (`.../blackbox/data/user/0`) নেই — 15:14:26-র "install" আসলে update হলে `CreateUserExecutor` চলে না; (ii) redirected mkdirat `EEXIST` দিল, Dart আবার `Exists()` দিয়ে fake পথ stat করে `ENOENT` পেল — stat হুক redirect না করলে।
- Dart VM Android-এ `Directory::Create` = `mkdirat(AT_FDCWD, path, 0777)` — একটাই single-level কল, তাই real parent না থাকলে fatal।

## কী বদলানো হয়েছে (file:line)
- **`Bcore/src/main/cpp/Hook/NativeIOHook.cpp`:**
  - `ensureRedirectedParents()` (:747) — নতুন free ফাংশন (anonymous namespace-র ভেতরে, কোনো qualified member ডেফিনিশন নয়): redirect হওয়া পথের missing parent-গুলো `real_mkdirat` দিয়ে বানায়, fail-open, errno save/restore করে। শুধু redirect হওয়া পথেই ডাকা হয় — host `/data/user/0`-র নিচে কিছু বানানো হয় না।
  - `my_mkdir` (:774) আর `my_mkdirat` (:797): redirect হলে (`redir != path`) আসল কলের আগে `ensureRedirectedParents(redir)`; দুটোতেই এখন `traceOpen("NativeIO.mkdir" / "NativeIO.mkdirat", ...)` লাইন আছে (fake→real, result) — পরের export-এ হুক ফায়ার করেছে কিনা দেখা যাবে। errno এখন `savedErrno` দিয়ে ধরা হয় (my_open-এর মতো)।
  - `my_lstat64` (:1011) + `real_lstat64` (:481) + টেবিল এন্ট্রি (:2315) — নতুন GOT হুক। `readelf --dyn-syms libflutter.so` দেখিয়েছে libflutter `lstat64` import করে, কিন্তু টেবিলে শুধু `lstat` ছিল — fake পথে `lstat64` host পথ পড়ত (`ENOENT`)।
  - `my_dlopen` (:2245) আর `my_android_dlopen_ext` (:2264): সফল load-এ ফাইলের নাম এক লাইন ALOGD — পরের বার libflutter load patched slot দিয়ে গেছে কিনা logcat-এ প্রমাণ থাকবে।
  - coverage লাইন (:2825-2892): `mkdir=N` (mkdir+mkdirat slots) আর `fstatat=N` (fstatat+fstatat64 slots) যোগ — svfs আর gif-এর মাঝে, P52/P55/P72-র নিয়মে; buf 128→160। HookHealth install-key লাইন (`coverageStatus` aggregate) -এও দুটো count যোগ — ওখানে 256-byte buf, 120-char preview cap নেই, তাই পুরো মান সবসময় থাকে।
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/BActivityThread.java` — `installPatch72DataPathHooks` (:2318):** probe পাস করার পর প্রতি clone start-এ `new File(paths.realDataDir).mkdirs()` — update-এ `CreateUserExecutor` না চলার ফাঁক বন্ধ করে (sub-case (i)-র belt-and-braces)। শুধু clone-র নিজের blackbox tree; fake getter-গুলো অপরিবর্তিত — অ্যাপ এখনো শুধু `/data/user/0/<pkg>/...` দেখে। Fail-silent: বানাতে না পারলেও হুক বসে, native parent-creation দ্বিতীয় প্রতিরক্ষা।
- **`Bcore/src/main/cpp/BoxCore.cpp` (:364, :371):** নতুন দুই HookHealth verdict — `native.NativeIOHook.mkdirat` ("mkdirat" representative symbol) আর `native.NativeIOHook.lstat64` (OK = real resolved, FAILED = dlsym NULL; non-ARM-এ SKIPPED)।
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/HookHealth.java` (:200-201, :400, :403, :804-805):** দুই নতুন EXPECTED row + live refresh (`mkdirat`, `lstat64` symbol দিয়ে `coverageStatus` থেকে)।
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/LiveTrace.java`:** coverage লাইনের header ডক আপডেট (mkdir/fstatat যোগ)।
- **MakoGateHook.cpp ছোঁয়া হয়নি — P75-র মতো byte-identical।** 31/31 হুক অপরিবর্তিত।

## readelf ফলাফল — `~/workspace/mako-apk/lib/libflutter.so` (arm64)
- import করে: `mkdirat@LIBC`, `fstatat64@LIBC`, `stat@LIBC`, `fstat@LIBC`, `fstat64@LIBC`, `lstat64@LIBC`। plain `fstatat` import করে না।
- **fstatat verdict (sub-case (ii)):** `fstatat64` আগে থেকেই GOT-হুক করা আর redirect করে (`my_fstatat64`, টেবিল :2206 — P75-তে ছিল; এই প্যাচে কোড-পড়ে যাচাই করা হয়েছে, নতুন করে যোগ করা হয়নি)। Dart-এর `Exists()` যে symbol-ই ডাকুক (`fstatat64`, যেটা libflutter আসলে import করে), সেটা redirect হয় — তাই mkdirat `EEXIST` দিলেও re-check fake পথে `ENOENT` দেবে না। `stat`/`lstat` আগেই redirect করত; শুধু `lstat64` বাদ ছিল — এই প্যাচে যোগ করা হয়েছে।

## dlopen trigger — কেন watcher-এ rescan যোগ করা হয়নি (item 5, skip)
- প্রমাণ কোড + export দুটো থেকেই: (1) `isDlopenOnlyLibPath` (:2437) + :2609-2612 — install-time scan-এ `/apex/com.android.art/`-র `libart.so`/`libnativeloader.so`-তে শুধু `dlopen`/`android_dlopen_ext` patch হয়; (2) `my_dlopen`/:2149 আর `my_android_dlopen_ext`/:2165 সফল load-এর পর `NativeIOHook::install()` ডাকে → `doInstallLocked` (:2782) → `dl_iterate_phdr` (:2801) — libflutter তখন load হয়ে গেছে; (3) কমেন্ট :2432-2436 — `System.loadLibrary`-র আসল dlopen libart/libnativeloader-তেই হয়, এই পথের জন্যই dlopen-only patch বানানো; (4) Diagnostics #48-এ installs 13→20 বেড়েছে লগইনের সময় (10:41:37–10:41:38), startup-র অনেক পরে — `rescanIOHook`-এর দুই call site (loadXposed :4398, onAfterApplicationOnCreate :4571) তখন অনেক আগেই চলে গেছে, named-hook add/remove startup-time কাজ — তাই ওই rescan-গুলো dlopen-triggered হতেই হবে। libflutter একই `System.loadLibrary` পথে load হয়, তাই একই slot ফায়ার করে। আর load-টা main thread-এ `System.loadLibrary("flutter")`-তে হয়, Dart isolate তার পরে শুরু হয় — rescan synchronous, mkdirat-এর আগেই libflutter patched থাকে।
- তাই MakoGate watcher-এ `NativeIOHook::install()` যোগ করা হয়নি (500 ms poll-এর race-ও থাকত)। বদলে `my_dlopen`/`my_android_dlopen_ext`-এ filename ALOGD যোগ করা হয়েছে — পরের export/logcat-এ সরাসরি দেখা যাবে flutter load patched slot দিয়ে গেছে কিনা।

## ফোনে যাচাই (প্রমাণের ধাপ)
1. Extract-triggered GitHub Actions বিল্ড সবুজ হতে হবে (upload-triggered রান প্রমাণ নয়)।
2. Mako fresh install করে খুলুন: login screen-এ পৌঁছাতে হবে, black screen নয়; logcat-এ `PathNotFoundException` থাকবে না।
3. Fresh Diagnostics export-এ নির্ণায়ক লাইন: `NativeIO.mkdirat` fake→real (`/data/user/0/com.matchu.machat` → `.../blackbox/data/user/0/com.matchu.machat`) — প্রথম launch-এ একবার।
4. Coverage লাইনে `mkdir=N` (N>0) আর Hook Health-এ `native.NativeIOHook.mkdirat` OK, `native.NativeIOHook.lstat64` OK; install-key লাইনে `mkdir=` আর `fstatat=` count।
5. Repeat launch-ও খুলতে হবে (real dir এখন আছে — mkdirat `EEXIST` + fstatat64 re-check পথ)।

## Patch 75 — P74 বিল্ড ফেলের ফিক্স: setStatvfsProfile anonymous namespace-র ভেতরে লেখা ছিল (2026-12-05)

## কেন — P74-র build log (logs_128502279690.zip)
- native build `:Bcore:externalNativeBuildDebug`-এ ফেল করেছে, সব error একটাই কারণ: `NativeIOHook.cpp:1951:20: error: cannot define or redeclare 'setStatvfsProfile' here because namespace '' does not enclose namespace 'NativeIOHook'` (২৮টা error লাইন, সব একই — একাধিক ABI-তে repeat)।
- কারণ: `NativeIOHook.cpp`-র লাইন ৯৯-এ `namespace {` (anonymous namespace) খোলে, বন্ধ হয় লাইন ২৮২২-এ — আর P73-র `setStatvfsProfile` ডেফিনিশন লাইন ১৯৫১-এ ওই anonymous namespace-র ভেতরে লেখা হয়েছিল, `NativeIOHook::` qualifier দিয়ে। C++-এ অন্য namespace-র ভেতর থেকে কোনো class-এর member define করা যায় না। ফাইলের বাকি সব `NativeIOHook::` ডেফিনিশন (install, initTrace, traceReady...) ঠিকই namespace বন্ধ হওয়ার পরে global scope-এ আছে — শুধু এই একটাই ভুল জায়গায় ছিল।

## কী বদলানো হয়েছে (file:line)
- **`Bcore/src/main/cpp/Hook/NativeIOHook.cpp`:** `setStatvfsProfile` ডেফিনিশন (কমেন্ট সহ) anonymous namespace-র ভেতর থেকে সরিয়ে `} // namespace`-র ঠিক পরে, `install()`-এর আগে বসানো হয়েছে — ফাইলের বাকি member ডেফিনিশনের মতোই global scope-এ। ফাংশনের বডি একদম এক (atomics-এ store, validation একই) — anonymous namespace-র member global scope থেকে দেখা যায়, তাই `s_statvfsTotalBlocks`/`s_statvfsBaseFreeBlocks` এখনো access করা যায় (install()-ও একইভাবে `doInstallLocked`/`g_installMutex` access করে)।
- আর কিছু বদলানো হয়নি — P74-র CursorFactory ফিক্স আর P73-র তিনটে আইটেম যেমন ছিল তেমনই আছে।
- যাচাই: namespace বন্ধ হওয়ার আগে আর কোনো `NativeIOHook::` ডেফিনিশন নেই (শুধু ২টা কমেন্ট); brace/paren/bracket balance 0/0/0; BoxCore.cpp-র JNI call (`NativeIOHook::setStatvfsProfile`) আর header-র declaration অপরিবর্তিত।

## Patch 74 — P73 বিল্ড ফেলের ফিক্স: CursorFactory import ভুল ছিল (2026-12-05)

## কেন — P73-র build log (logs_128494463961.zip)
- extract-triggered run `:Bcore:compileDebugJavaWithJavac`-এ ফেল করেছে, ঠিক ৩টা error — তিনটাই একটাই কারণ।
- `BActivityThread.java:19: error: cannot find symbol` — `import android.database.CursorFactory;` — `android.database` package-এ `CursorFactory` নামে কোনো class নেই। `CursorFactory` আসলে `android.database.sqlite.SQLiteDatabase`-র ভেতরের nested interface (`SQLiteDatabase.CursorFactory`)। P72-র data-path SQLite হুক (openDatabase overloads) এই ভুল import লিখেছিল, আর P73 সেটা অপরিবর্তিত নিয়েছিল — তাই P72-র বিল্ডও একই জায়গায় ফেল করত।
- বাকি ২টা error একই কারণে: লাইন ২৫৬৭ আর ২৫৮২-তে `CursorFactory.class` resolve হয়নি।

## কী বদলানো হয়েছে (file:line)
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/BActivityThread.java`:** ৩ লাইন —
  - লাইন ১৯: ভুল `import android.database.CursorFactory;` মুছে ফেলা।
  - লাইন ২৫৬৭ আর ২৫৮২: `CursorFactory.class` → `SQLiteDatabase.CursorFactory.class` (SQLiteDatabase আগেই import করা ছিল, লাইন ২১)।
- আর কিছু বদলানো হয়নি — P73-র তিনটে আইটেম (FID, StatFs, common-packages) যেমন ছিল তেমনই আছে।
- যাচাই: `DatabaseErrorHandler` (`android.database.DatabaseErrorHandler`) আসল class — ঠিক আছে। `MatrixCursor` import-ও আসল। Kotlin ↔ Java cross-reference সব মেলে (FID/common-packages method, layout ID, strings)। Build log-এ এই ৩টা ছাড়া আর কোনো error ছিল না।

## Patch 73 — Firebase ID বদলানো যায়, storage Java==native + প্রতিবার নতুন free, host package-র বদলে common-packages তালিকা (2026-12-05)

## কেন — Patch 72-র তিনটে ফাঁক, ব্যবহারকারীর সিদ্ধান্ত অনুযায়ী
- **Firebase ID (সিদ্ধান্ত ২ — "যেটা ভালো হয় করো"):** P72-তে FID Android ID থেকে derive হতো — ব্যবহারকারী নিজে বদলাতে পারত না। এই প্যাচে FID প্রতি virtual user-এর stored setting — প্রোফাইল স্ক্রিন থেকে Generate চাপলেই নতুন random valid FID; stored মান না থাকলে P72-র derivation-ই ফলে (আগের ব্যবহারকারীরা আগের FID-ই পাবে, কিছু বদলাবে না)।
- **Storage (সিদ্ধান্ত ৩+৪ — free space কখনো fixed নয়, প্রতিবার নতুন মান):** P72-তে native statvfs fake totals দিত (128 GiB, 48.6 GiB free — সব প্রোফাইলে একই) কিন্তু Java `android.os.StatFs` host totals দেখাত — Java আর native মিলত না। এই প্যাচে Java StatFs-ও একই fake totals দেখে, আর free space আর fixed নয় — প্রতি read-এ নতুন মান (base free 35–60% + ±1% jitter)।
- **Host packages (সিদ্ধান্ত ৫ — empty/null ফেরত দেওয়া যাবে না):** P72-তে R25 ফিক্সে host package-র জন্য null ফেরত দেওয়া হতো — কিন্তু সবসময় null-ও একটা signal। এই প্যাচে প্রোফাইল সেটআপে ২২টা common package-র তালিকা auto-populate হয়, আর ওই package-গুলোর জন্য plausible fake PackageInfo ফেরত দেওয়া হয় (P53 fake-গুলো আগে)।

## কী বদলানো হয়েছে (file:line)
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/BActivityThread.java`:**
  - `installPatch72FirebaseHook` (লাইন 1488) এখন প্রথমে stored FID পড়ে (`VirtualUserSettings.getFirebaseId()`, লাইন 1494) — stored মান থাকলে সেটাই, না থাকলে P72-র `derivePatch72Fid()` (SHA-256("fid:"+androidId))। HookHealth-এ `fake.FirebaseId` রো-তে stored না derived, সেটা reason-এ লেখা থাকে। Firebase নেই এমন অ্যাপে আগের মতোই SKIPPED।
  - নতুন `installPatch73StatFsHook()` (লাইন 1926), `handleBindApplication`-এ P72 Firebase ব্লকের পরে call (লাইন 659) — Pine afterCall হুক `android.system.Os.statvfs(String)`-এ। সব ১১টা StatFs getter এই একটা method দিয়ে যায় (ctor/restat → doStat → Os.statvfs — AOSP source থেকে পড়ে যাচাই করা), তাই একটা হুকেই সব Java caller কভার হয়। Original আগে চলে (খারাপ path এখনো throw করে, real f_fsid/f_flag/f_namemax fake struct-এ copy হয়), তারপর in-scope path-এ fake StructStatVfs ফেরত দেওয়া হয়। Native-এর মতোই scope (clone data dir, /data, emulated storage); scope-র বাইরে original-ই ফেরে, কিছু লগ হয় না।
  - নতুন `derivePatch73StatvfsProfile()` (লাইন 1751): seed `UUID.nameUUIDFromBytes("statfs:" + effectiveAndroidId())` (P71 "gaid:" / P72 "fid:"-র মতোই) — total 128 বা 256 GiB (seed byte 0), base free 35–60% (seed byte 1), avail = free − 1%। `jitteredPatch73FreeBlocks()` (লাইন 1796): প্রতি read-এ fresh ±1% jitter। install-এর সময় `NativeCore.setStatvfsProfile(totalBlocks, baseFreeBlocks)` দিয়ে একই profile native hook-এ push করা হয় (লাইন 1931) — তাই Java আর native একই total আর base free দেখে, free-তে শুধু ±1% band-এর ভেতরে তফাত।
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/VirtualUserSettings.java`:** নতুন FID holder — `sFirebaseId`, `setFirebaseId`/`getFirebaseId` (লাইন 240/244), `isValidFirebaseId` (লাইন 257, `^[cdef][\w-]{21}$`), `generateRandomFirebaseId` (লাইন 286, SecureRandom 16 byte + 0x70 header + base64url), `regenerateFirebaseId` (লাইন 301)। নতুন common-packages holder — `defaultCommonPackages()` (লাইন 861, ২২টা), `setCommonPackages`/`effectiveCommonPackages`/`isCommonPackage` (লাইন 871/886/894), `regenerateCommonPackages` (লাইন 909)।
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/FakeSystemPackages.java`:** `fakeUidForPackage` (লাইন 134, 10000 + hash%40000), `isCommonPackage` (লাইন 146), `getCommonFakePackageInfo` (লাইন 166 — deterministic versionCode 10000 + hash%90000, P54-র hash rule; fake ApplicationInfo-তে একই uid, যাতে getPackageInfo/getApplicationInfo/getPackageUid একমত থাকে)।
- **`Bcore/src/main/java/top/niunaijun/blackbox/fake/service/IPackageManagerProxy.java`:** GetPackageInfo (লাইন 268), GetPackageUid (লাইন 323), GetApplicationInfo (লাইন 470) — ক্রম: virtual record → P53 fake → host-visible fall-through → list-gated generic fake → null। তালিকায় নেই এমন package আবার null/-1 ফেরে (P54-র unconditional catch-all এখন list-gated — NOT_DONE দেখুন)। ResolveContentProvider অপরিবর্তিত (virtual miss-এ null)।
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/ProfileFakeCheck.java`:** self-check-এ ২টা নতুন package (com.android.chrome, com.whatsapp) — decision chain হুকের মতোই।
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/HookHealth.java`:** ৩টা নতুন EXPECTED রো — `fake.FirebaseId` (লাইন 221), `fake.StatFsHook` (লাইন 232), `fake.CommonPackages` (লাইন 141)।
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/LiveTrace.java`:** `# Patch73.StatFs` doc লাইন + `NativeIO.statvfs` doc আপডেট (randomized total + jitter) + P72 paragraph-এ FID stored-value আর statvfs-র্যান্ডমাইজেশনের নোট + `# Patch 73 (clone-hiding): COMMON PACKAGES` doc লাইন।
- **`Bcore/src/main/cpp/Hook/NativeIOHook.cpp` / `.h`:** `setStatvfsProfile` (cpp লাইন 1951, h লাইন 95) — JNI থেকে পাওয়া profile atomic-এ রাখে; `fillProfileStatvfs` (লাইন 1980) নতুন করে লেখা — P72-র fixed 128 GiB/38% বদলে pushed profile + xorshift64* ±1% jitter প্রতি read-এ; push না আসা পর্যন্ত P72 fallback (128 GiB, 38%) — leak নয়, fake-ই থাকে। `traceStatvfs` এখন আসল total/free/avail মান ছাপে।
- **`Bcore/src/main/cpp/BoxCore.cpp`:** JNI `setStatvfsProfile` (লাইন 569) + `gMethods` entry `{"setStatvfsProfile", "(JJ)V", ...}` (লাইন 582)।
- **`Bcore/src/main/java/top/niunaijun/blackbox/core/NativeCore.java`:** `setStatvfsProfile(long,long)` declaration (লাইন 186)।
- **`app/src/main/java/com/clonelab/app/data/profile/VirtualProfileStore.kt`:** `Settings.firebaseId` (`${key}_firebase_id`, লাইন 167/300) + `Settings.commonPackages` (`${key}_common_packages`, comma-separated, লাইন 189/346) + `regenerateCommonPackages`।
- **`app/src/main/java/com/clonelab/app/view/main/BlackBoxLoader.kt`:** `applyUserProfile`-এ stored FID আর common-packages list `VirtualUserSettings`-এ load করা হয় (clone start-এ seed) + HookHealth/LiveTrace লাইন।
- **`app/src/main/java/com/clonelab/app/view/profile/UserProfileActivity.kt` + `activity_user_profile.xml` + `strings.xml`:** প্রোফাইল স্ক্রিনে Firebase ID রো (Android ID রো-র পরে) + Generate বোতাম, আর common-packages সেকশন + Generate বোতাম। Save-এ FID validate হয় (`isValidFirebaseId`, ভুল হলে `user_profile_invalid_firebase_id` টোস্ট); Reset করলে FID খালি হয়; খালি FID থাকলে `fillEmptyIdentityFields` নতুন generate করে। নতুন ৪টা স্ট্রিং (লাইন 142–145), ০ unescaped apostrophe।

## Patch 73 টেস্ট করার তালিকা (ফোনে)
1. বিল্ড সবুজ (extract-triggered রান) + Mako খোলে, crash নেই।
2. Hook Health-এ `fake.FirebaseId` OK (reason-এ stored না derived), `fake.StatFsHook` OK, `fake.CommonPackages` OK ("22 common packages for user N")।
3. Live Trace-এ `Patch73.StatFs` install লাইন (total=<N>GiB free=<x.y>%) + per-call লাইন, `Patch73.CommonPackages` লাইন।
4. প্রোফাইল স্ক্রিনে Firebase ID Generate চাপলে নতুন FID আসে (২২ অক্ষর, c/d/e/f দিয়ে শুরু) — আর Diagnostics-এ `Patch72.Firebase` লাইনের প্রথম ৮ অক্ষর বদলে যায়।
5. Mako-তে storage দুবার পড়লে free space-র মান দুবারই আলাদা হয় (ছোট তফাত, ±1%-এর ভেতরে) — আর Java (StatFs) আর native (statvfs) লাইনে একই total দেখায়।
6. Mako-তে `com.android.chrome` / `com.whatsapp` getPackageInfo করলে null নয়, fake version আসে (PROFILE FAKE CHECK-এও দেখা যায়)।

## Patch 72 — ক্লোন লুকানো: data path, Firebase ID, statvfs, R25, R28 (2026-12-05)

## কেন — পাঁচটা লিক, একসঙ্গে
- **Data path (সবচেয়ে বড় লিক):** অ্যাপ `Context.getDataDir()` / `getFilesDir()` / `getCacheDir()` / `getDatabasePath()` / `getCodeCacheDir()` ডাকলেই পথে `com.clonelab.app` আর `blackbox` দেখা যায় — Diagnostics #25/#26-র real-vs-profile তুলনায় এটাই একমাত্র বড় লিক ছিল (persona 19/19 MATCH, বাকি সব প্রোফাইল থেকে)। এই প্যাচ ১০টা Context getter-কে আসল-দেখতে পথ `/data/user/0/<pkg>/...` ফেরত দিতে বাধ্য করে, আর আসল file I/O চালু রাখতে ১৫টা `java.io.File` method আর ৩টা `SQLiteDatabase.openDatabase` overload-কে fake পথ থেকে real পথে ফেরায়। **সৎ সীমা:** `getApplicationInfo().dataDir` (আর `deviceProtectedDataDir` / `credential*DataDir` / `nativeLibraryDir` / `sourceDir`) এখনো real পথ দেখায় — field read Pine দিয়ে হুক করা যায় না (NOT_DONE দেখুন)।
- **Firebase ID (FID):** FID এখন fake করা হয় না (NOT_DONE.md লাইন ১৯৮-এ ইচ্ছা করে fake না করার সিদ্ধান্ত লেখা ছিল — "fake FID-র valid server token নেই") — অ্যাপ প্রতিটা clone install-এ নতুন random FID পায়, প্রোফাইলের সঙ্গে বাঁধা নয়। এই প্যাচ সেই সিদ্ধান্ত বদলে P71-র GAID-ধরনে deterministic per-user FID দেয় (Android ID থেকে, 22 অক্ষর, সঠিক alphabet) — যাতে Firebase backend (Analytics, Crashlytics, Remote Config, FCM) স্থিতিশীল per-user মান দেখে।
- **statvfs:** অ্যাপ `statvfs()` ডাকলে host-এর আসল storage totals পায় (কত ডিস্ক, কত ফাঁকা)। এই প্যাচ native GOT হুক দিয়ে profile-based totals দেয় — 128 GiB মোট, ~47 GiB ফাঁকা।
- **R25 (full-project review):** virtual installed list-এ নেই এমন package-এর জন্য BlackBox host PackageManager-এ fall-through করে আসল host record ফেরত দিত। এই প্যাচ clone-side proxy-তেই সেটা বন্ধ করে।
- **R28 (review):** `getFakeUid()` thread init-এর আগে আসল host UID ফেরত দিত। এই প্যাচ fake UID-কে clone start-এর সবচেয়ে আগের জায়গায় cache করে।

## কী বদলানো হয়েছে (file:line)
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/BActivityThread.java` — ৫টা জিনিস:**
  - নতুন import: `android.database.CursorFactory`, `android.database.DatabaseErrorHandler`, `android.database.sqlite.SQLiteDatabase` (data-path SQLite হুকের জন্য)।
  - `handleBindApplication`-এ P71 GAID ব্লকের পরে নতুন try/catch — `installPatch72FirebaseHook(packageContext.getClassLoader())` (guest loader, P71-র মতোই)।
  - তারপরে আরেকটা try/catch — `installPatch72DataPathHooks(packageName, applicationInfo.dataDir)`।
  - নতুন method `installPatch72FirebaseHook(ClassLoader)`: guest loader দিয়ে `FirebaseInstallations` resolve করে `getId()`-এ Pine `MethodReplacement.returnConstant(completedTask)` বসায় — completed Task বানায় `Tasks.forResult(fid)` দিয়ে (না পেলে `TaskCompletionSource` fallback, সব reflection — Bcore-এ play-services dependency নেই)। FID বানায় `derivePatch72Fid()`: `"fid:" + effectiveAndroidId()` থেকে SHA-256, প্রথম byte-এ `0x70` header বসিয়ে base64url 22 অক্ষর (সঠিক FID format `^[cdef][\w-]{21}$` — plain base64url শুধু ~৬% ক্ষেত্রে valid হতো, header-ফিক্সে ৫০০/৫০০)। legacy `FirebaseInstanceId.getId()`-ও একইভাবে হুক করা হয় (Mako-তে class নেই, তাই সেখানে SKIPPED)। `ClassNotFoundException` হলে SKIPPED (অ্যাপে Firebase নেই) — failure নয়। HookHealth `fake.FirebaseHook` / `fake.FirebaseIidHook`, LiveTrace `Patch72.Firebase` / `Patch72.FirebaseIid` (শুধু প্রথম ৮ অক্ষর লগ হয়, পুরো FID কখনো নয়)।
  - নতুন method `installPatch72DataPathHooks(String, String)`: (A) `android.app.ContextImpl`-এর ১০টা getter-এ Pine afterCall হুক (getDataDir, getFilesDir, getCacheDir, getDatabasePath, getCodeCacheDir, getNoBackupFilesDir, getDir, getExternalFilesDir, getExternalCacheDir, getObbDir) — original আগে চলে, ফেরত File-কে fake-পথ File দিয়ে বদলে দেওয়া হয় (`/data/user/<hostUid>/<pkg>/` + একই relative suffix); (B) `java.io.File`-এর ১৫টা method-এ beforeCall হুক — `thisObject`-কে real-পথ File দিয়ে swap করে (exists, isDirectory, isFile, mkdir, list, createNewFile, lastModified, setReadable/Writable/Executable, setLastModified, setReadOnly, getFreeSpace/Total/UsableSpace); (C) `SQLiteDatabase.openDatabase`-এর ৩টা overload-এ String-arg rewrite। reverse redirect নতুন নয় — `IOCore.enableRedirect` আগে থেকেই `/data/user/<hostUid>/<pkg>` → real data dir ম্যাপ করে (Java + native দুই side); install-এ probe করে (`redirectPath(fake + "/probe")` == `real + "/probe"` না হলে fail-closed)। **ApplicationInfo.dataDir বদলানো হয়নি — ইচ্ছা করে:** `IOCore.enableRedirect` ওটাকেই redirect target হিসেবে ব্যবহার করে, framework ওটা থেকে mDataDir বানায় — বদলালে BlackBox-র নিজের file access ভেঙে যেত। তাই শুধু Context getter হুক করা হয়েছে; dataDir field-ই বাকি লিক।
  - নতুন field `private static volatile int sFakeUid = -1;` + accessor `getFakeUid()` + `initProcess()`-এ `sFakeUid = appConfig.buid;` (R28 ফিক্স — identity পাওয়া যায় এমন সবচেয়ে আগের জায়গা) + HookAudit লাইন `BActivityThread.initProcess / FAKE / fakeUid=<uid>`। **appId ব্যবহার করা হয়েছে, full per-user UID নয়:** Process.myUid() ক্লোনে appId-ই রিপোর্ট করে, আর ApplicationInfo.uid-ও appId — তিনজন একমত থাকে; full-UID হলে user > 0-এ ApplicationInfo.uid-এর সঙ্গে মিলত না।
- **`Bcore/src/main/java/top/niunaijun/blackbox/fake/service/IPackageManagerProxy.java` — R25 ফিক্স:**
  - `GetPackageUid` আবার লেখা — virtual list থেকেই উত্তর দেয় (packageInfo.applicationInfo.uid), না পেলে -1 (আগে যেকোনো package-এ host-PM ডেকে আসল host UID ফেরত দিত — সবচেয়ে বড় লিক)।
  - `GetPackageInfo` / `GetApplicationInfo`-এ host-package guard — host package হলে null ফেরত (Slog.d "R25 deny ...")।
  - `GetApplicationInfo`-এ P53 fake-first (vending/gms-এর fake আগে, WebView বাদ — framework আসল WebView APK ওই record দিয়ে লোড করে, fake করলে WebView ভাঙবে)।
  - `ResolveContentProvider` virtual miss-এ null ফেরত দেয়, host-PM আর ডাকা হয় না।
  - **সংশোধিত premise:** fall-through `BPackageManagerService` / `PackageManagerCompat`-এ নয় (ওরা virtual miss-এ আগেই null দেয়) — আসল fall-through সব clone-side `IPackageManagerProxy`-তে। P53/P54 GetPackageInfo logic ছোঁয়া হয়নি।
- **`Bcore/src/main/java/top/niunaijun/blackbox/fake/service/libcore/OsStub.java` — R28 ফিক্স:** `getFakeUid()` এখন `BActivityThread.getFakeUid()` cache পড়ে; cache ≤ 0 হলে তবেই host UID fallback (আগে bind-এর আগে সবসময় host UID ফিরত)।
- **`Bcore/src/main/cpp/Hook/NativeIOHook.cpp` + `NativeIOHook.h` + `Bcore/src/main/cpp/BoxCore.cpp` — statvfs ফিক্স:**
  - GOT হুক `my_statvfs` + `my_statvfs64` (NativeIOHook.cpp pattern-ই): real call আগে চলে (error behaviour একই থাকে), তারপর শুধু in-scope পথে ৬টা size field + ২টা block size বদলে দেওয়া হয় — মোট 128 GiB (f_blocks=33,554,432 @ 4096), f_bfree=12,750,684 (48.6 GiB, ৩৮%), f_bavail=12,415,140 (47.4 GiB, free থেকে ১% reserved বাদ), f_files=8,388,608, f_ffree=f_favail=6,291,456 (৭৫%)। f_fsid/f_flag/f_namemax real-ই থাকে। In-scope: নিজের data dir (`/data/data/`, `/data/user[/_de]/`), ঠিক `/data`, emulated storage (`/storage/`, `/sdcard`)। বাকি সব পথ real totals পায়, কিছু লগ হয় না। **সংখ্যা documented constant — profile-এ storage-size field নেই, নতুন schema বানানো হয়নি।**
  - নতুন LiveTrace source `NATIVE-FAKE` (header-এ ব্যাখ্যা) + `NativeIO.statvfs` লাইন (1/sec per path) + coverage লাইনে `svfs=N` (statvfs + statvfs64 slot-এর যোগফল)। BoxCore-এ HookHealth row `native.NativeIOHook.statvfs` (OK + ২টা SKIPPED শাখা)।
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/HookHealth.java`:** ২৯টা নতুন EXPECTED row — `fake.DataPath.*` ২৬টা ("Data path" গ্রুপ), `fake.FirebaseHook` + `fake.FirebaseIidHook` ২টা, `native.NativeIOHook.statvfs` ১টা।
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/LiveTrace.java` — HEADER-এ:** NATIVE-FAKE source ব্যাখ্যা + `NativeIO.statvfs` / coverage `svfs=N` ডক লাইন + Patch 72 অনুচ্ছেদ (৫টা আইটেম + CANNOT তালিকা)। Java logic ছোঁয়া হয়নি।

## নতুন লগ লাইন (ফরম্যাট + উদাহরণ)
- **Data path (Java, সব অ্যাপে):** Hook Health-এ `fake.DataPath.Context.getDataDir` … `fake.DataPath.SQLiteDatabase.openDatabase` — ২৬টা row, প্রতিটা OK / FAILED (reason-সহ); Live Trace-এ একটা `[Patch72.DataPath] installed fake=/data/user/0/<pkg> real=<real path>` লাইন (api `Patch72.DataPath`)।
- **Firebase (Java, সব অ্যাপে):** Hook Health-এ `fake.FirebaseHook` OK (reason-এ শুধু fid-এর প্রথম ৮ অক্ষর), `fake.FirebaseIidHook` SKIPPED (Mako-তে — class নেই); Live Trace-এ `[Patch72.Firebase] installed fid=<8 chars>...`।
- **statvfs (native):** `[NativeIO.statvfs] total=128GiB free=48.6GiB avail=47.4GiB` (source `NATIVE-FAKE`); coverage লাইনে `svfs=N`।
- **R28:** `[BActivityThread.initProcess] fakeUid=<uid>` (source FAKE) — handleBindApplication-এর আগের লাইনেই আসতে হবে।

## এক্সপোর্ট পড়ার সিদ্ধান্ত-তালিকা — Patch 72 যাচাই (ফোনে)
- **Data path:** ২৬টা `fake.DataPath.*` row-ই OK; `getDataDir()/getFilesDir()/getCacheDir()/getDatabasePath()/getCodeCacheDir()/getNoBackupFilesDir` সব `/data/user/0/<pkg>/...` ফেরত দেয়, কোথাও `blackbox` / `com.clonelab.app` নেই; fake পথে File কাজ করে (mkdir/createNewFile/exists/listFiles, read/write round-trip); SQLite DB খোলে আর restart-এর পরও থাকে; WebView লোড হয়। **negative চেক:** `getApplicationInfo().dataDir` এখনো real পথ দেখাবে — এটাই এই class-এর একমাত্র বাকি লিক (জানা gap, failure নয়)।
- **Firebase:** `fake.FirebaseHook` OK, `fake.FirebaseIidHook` SKIPPED (Mako-তে); user বদলালে fid prefix বদলায়, একই user-এ restart-এর পর একই থাকে; Mako লগইন পর্যন্ত যায়। FCM/token এখনো issue হয় কিনা (আর token-এ fake FID যায় কিনা) — ফোনে দেখতে হবে, প্রমাণ নেই।
- **statvfs:** `NativeIO.statvfs` লাইনে `total=128GiB free=48.6GiB avail=47.4GiB`, coverage-এ `svfs=N` > 0, HookHealth `native.NativeIOHook.statvfs` OK; `statvfs("/system")`-এ কোনো লাইন নেই, real totals ফেরে। **Java StatFs এখনো host totals দেখাবে (জানা gap, failure নয়)।**
- **R25/R28:** `BActivityThread.initProcess` FAKE `fakeUid=<uid>` লাইন একই process-এর handleBindApplication লাইনের আগে আসে; নিজের package-এ getPackageUid == Process.myUid() (fake), ফোন-only package-এ NameNotFoundException; normal ব্যবহারে কোনো R25-deny Slog লাইন নেই; vending/gms-এর getPackageInfo/getApplicationInfo দুটোই P53 fake মেলে; WebView-এর getApplicationInfo এখনো host record ফেরত দেয় (জানা exception) আর WebView লোড হয়।

## যা প্রমাণিত নয় — সৎভাবে
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + ফোনে Mako খুলে splash পেরিয়ে লগইন পর্যন্ত যাওয়া (কোনো crash ছাড়া) + fresh Diagnostics এক্সপোর্ট।** Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **নতুন ৫টা আইটেমের কোনোটাই ফোনে যাচাই হয়নি।** সব কোড-পড়া যাচাই (Java ৩টা ফাইল javalang-এ parse OK, C++ brace/paren balance মিলেছে) — ফোন-প্রমাণ নয়। নতুন হুক বসতে ব্যর্থ হলে (FAILED) ফোনের লাইনেই কারণ থাকবে।
- **P71 GAID হুক, ৩১টা MakoGate হুক, Chamet :356 null-guard, core_siblings redirect, LinkProperties — ছোঁয়া হয়নি।** শুধু addition + R25/R28-র দুটো targeted ফিক্স।

## Patch 71 — ROOT CAUSE + FIX: GAID fetch-কে ক্লোনের ভেতরেই উত্তর দেওয়া (Pine hook) + ৬টা নতুন মাপার মার্কার (2026-12-05)

## কেন — মূল কারণ (audit + Diagnostics #47 একসঙ্গে)
- **মূল কারণ এবার প্রমাণিত:** Mako-র লগইন interceptor `AppInterceptor.onRequest` প্রথমে `DeviceHelper.platformUid` (GAID fetch) ডাকে। platformUid → advertising_id plugin → `AdvertisingIdClient.getAdvertisingIdInfo(Context)`। **ক্লোনের ভেতরে এই কল মিলিসেকেন্ডে fail করে:** GMS availability gate (`GooglePlayServicesUtilLight.isGooglePlayServicesAvailable`) gms/vending-এর PackageInfo **signature flag-সহ** পড়ে — আর CloneLab-র fake PackageInfo-তে signature NULL (FakeSystemPackages.java:53-54, ইচ্ছা করে) — তাই `GoogleSignatureVerifier` fail করে, availability = **9 (SERVICE_INVALID)** → `IOException("Google Play services not available")`, কোনো bind-এর আগেই। plugin error-টা ফেরত পাঠায় → platformUid AwaitStub-এ (0x718490) throw করে → onRequest সেটা ধরে (0xeb86a0 catch ব্লক) → baseUrl না বসিয়েই `handler.next()` ডাকে → Dio baseUrl="" + relative path দিয়ে URI বানাতে গিয়ে `ArgumentError: No host specified in URI` throw করে → `Api.proceed`-এর catch-all সেটাকে `ApiException(-1, "Network not stable...")` বানায় → toast। **MochiCloner-এ কেন চলে:** ওর ক্লোন আসলেই ইনস্টল করা অ্যাপ (নিজের UID/process/data dir) — `getPackageInfo(gms/vending)` আসল record আসল Google signature-সহ ফেরত দেয়, gate পাস করে, GAID ফেরে, লগইন চলে। প্রোফাইল এখানে কোনো ভূমিকা রাখে না (persona 19/19 MATCH, Profile Skip-এও একই সমস্যা) — ভুল মান নয়, **কোনো return-ই না** — এটাই সমস্যা।
- **Patch 70-র try/catch "বাতিল" দাবি সংশোধন — সৎভাবে।** P70 বলেছিল onRequest-এ try/catch নেই (asm-পড়া)। ওটা ভুল ছিল: Blutter exception table ছাপে না, তাই "catch নেই" asm থেকে প্রমাণ করা যায়ই না। Patch 71 audit-এ নতুন প্রমাণ মিলেছে: onRequest-এর ভেতরে **0xeb86a0–0xeb86f0** একটা 0x50-বাইট ব্লক আছে (`sub SP, fp, #0x150`, GDT dynamic call, `LogUtil._isDebug` late-init) যেটা 0xeb86f4 → next()-এ fall-through করে, কোনো branch ওদিকে যায় না, আর normal control flow-তে statically unreachable — ঠিক catch-and-continue handler-এর আকৃতি। তাই P70-র দাবি প্রত্যাহার করা হলো — এই প্যাচের 0xeb86a0 হুক ফোনে সিদ্ধান্ত দেবে।
- **MochiCloner-র সঙ্গে তুলনা (APK analysis + public docs থেকে, অনুমান নয়):** MochiCloner repacker — নতুন random package name, loader dex, libpine/liblsplant/libioredirect/libjyhook ক্লোনের নিজের real process-এর ভেতরে, আসল GMS + আসল AdvertisingId service। CloneLab BlackBox fork — ক্লোন CloneLab-র নিজের process-এর ভেতরে virtual UID/user-এ চলে, framework কল BlackBox fake-এ উত্তর দেয়, GMS virtual। **GAID পথই নির্ণায়ক পার্থক্য:** repacker-এ প্রতিটা লিংক আসল system path, তাই GAID fetch ফেরে (বা documented exception throw করে); CloneLab-এ bind virtual service registry পেরোতে হয় আর আসল `com.google.android.gms` virtual package হিসেবে ইনস্টল করা নেই — তাই `onServiceConnected` কখনো ফায়ার করে না। অফিসিয়াল সাইটে (mochicloner.com) IMEI Change-এর কোনো উল্লেখ নেই — "Device Camouflage" (Premium) শুধু canned fingerprint DB থেকে মডেল বদলায়, লগইনের জন্য লাগে না। Xposed module-ও লগইনের জন্য লাগে না।

## প্রমাণ (যাচাই করা — কোড/dex/asm থেকে, অনুমান নয়)
- **Mako-র dex থেকে (classes3.dex, androguard):** `AdvertisingIdClient$Info` constructor `<init>(String, boolean)` আছে; `AdvertisingIdClient.getAdvertisingIdInfo(Context)->Info` static method আছে — ফিক্সের দরকারি signature দুটোই Mako-র bundled GMS-এ হুবহু মিলেছে।
- **Pine API থেকে (pine-core):** `MethodReplacement.returnConstant(result)` পুরো method বদলে constant ফেরত দেয়; `MethodHook.beforeCall`-এ result/exception বসালে original call হয় না; `Pine.hook(Member, MethodHook)` ২-arg overload `canInitDeclaringClass=true` দিয়ে ৩-arg-কে ডাকে। তাই `Pine.hook(getId, MethodReplacement.returnConstant(info))` ফিক্সের মেকানিজম।
- **GAID মান:** প্রোফাইলে per-user GAID নেই (PersonaConsistency.java:1829 — "no hook exists; every user reports the same host value")। ফিক্স GAID বানায় `UUID.nameUUIDFromBytes(("gaid:" + androidId).getBytes(UTF_8))` দিয়ে — deterministic type-3 UUID, per virtual user স্থিতিশীল, valid UUID format, কখনো "0000-0000" নয় (Mako platformUid "0000-0000" থাকলে আবার fetch করে)।
- **ClassLoader:** guest (app) ClassLoader `handleBindApplication`-এ `packageContext.getClassLoader()` দিয়ে পাওয়া যায় (লাইন 701-এ `HotfixManager.inject`-এ একইভাবে ব্যবহৃত)। `getAppClassLoader()` ব্যবহার করা হয়নি — install call site-এ (লাইন 519) `mInitialApplication` null (সেট হয় :716-এ), তাই ওটা HOST loader-এ fallback করে। GMS class app dex-এ থাকে, host loader-এ নয়।
- **AppSystemEnv host-package passthrough ফিক্স হিসেবে বাতিল:** `DEFAULT_HOST_PACKAGES` ইচ্ছা করে খালি (`AppSystemEnv.java:57-63` — host-এ পাঠালে caller-কে host package name হিসেবে দেখে, signature/identity verification ব্যর্থ হবেই)। Pine-hook ফিক্স এই পথ পুরো bypass করে।
- **৬টা নতুন মাপার ঠিকানা Blutter asm থেকে যাচাই করা (coordinator):** 0x7196e0 (`** addr: 0x7196e0`, AdvertisingId::id entry; `MethodChannel.invokeMethod("getAdvertisingId")` 0x719714, AwaitStub 0x719734, no timeout, no catch); 0x718494 (`cmp w0, NULL` — AwaitStub call 0x718490-র ঠিক পরের instruction; GAID Future value ফিরলেই ফায়ার করে); 0xeb86a0 (`sub SP, fp, #0x150` — catch ব্লকের শুরু); 0xeb856c (encrypt call site, `bl #0xeb871c`); 0xeb8588 (baseUrl() call site, `bl #0x9e7b50`); 0xeb859c (baseUrl=() call site, `bl #0x6b76c4`)।

## কী বদলানো হয়েছে (file:line)
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/BActivityThread.java` — FIX:**
  - নতুন import: `top.canyie.pine.callback.MethodReplacement`, `java.lang.reflect.Constructor`, `java.util.UUID`।
  - `handleBindApplication`-এ Patch 61 ব্লকের ঠিক পরে নতুন try/catch ব্লক — `installPatch71GaidHook(packageContext.getClassLoader())` ডাকে (guest loader)। method নিজে HookHealth লাইন রেকর্ড করে (OK / SKIPPED / FAILED), তাই wrapper success-এ কিছু রেকর্ড করে না — শুধু method-এর বাইরে throw হলে FAILED।
  - নতুন method `installPatch71GaidHook(ClassLoader guestLoader)`: guest loader দিয়ে `AdvertisingIdClient` (initialize=false) আর `AdvertisingIdClient$Info` (initialize=true) resolve করে, `getAdvertisingIdInfo(Context)` method নেয়, `Info.<init>(String, boolean)` দিয়ে `new Info(<per-user GAID>, false)` বানায়, আর `Pine.hook(getId, MethodReplacement.returnConstant(info))` বসায় — original কখনো চলে না, signature gate আর virtual-GMS bind দুটোই bypass হয়। `ClassNotFoundException` হলে SKIPPED (অ্যাপে GMS নেই — Mako নয়, বা GMS-ছাড়া build) — failure নয়। অন্য যেকোনো failure FAILED + Slog + HookAudit ERROR লাইন।
  - নতুন helper `derivePatch71Gaid()`: `VirtualUserSettings.effectiveAndroidId()` (stable per-user 16-hex Android ID — profile value, বা MD5 fallback) থেকে deterministic type-3 UUID বানায়।
  - **সব অ্যাপের জন্য ইনস্টল, Mako-only নয়:** GAID চায় এমন যেকোনো অ্যাপ এখন host-এর আসল GAID (cross-user correlator — persona check-এ আগেই ধরা) বা error-এর বদলে স্থিতিশীল per-user মান পায়। GAID কখনো ডাকে না এমন অ্যাপে হুক ফায়ারই করে না — কোনো প্রভাব নেই।
- **`Bcore/src/main/cpp/Hook/MakoGateHook.cpp` — ৬টা নতুন entry-only মার্কার (২৫ → ৩১):**
  - নতুন constant: `kCatchSite 0xeb86a0`, `kUidAwaitRet 0x718494`, `kEncryptCallSite 0xeb856c`, `kBaseUrlCallSite 0xeb8588`, `kBaseUrlSetSite 0xeb859c`, `kAdvertisingIdEntry 0x7196e0`।
  - ছয়টা নতুন marker body (`doCatch`, `doUidAwaitRet`, `doEncryptCall`, `doBaseUrlCallSite`, `doBaseUrlSet`, `doAdvertisingId`) — প্রতিটা `(void) ctx;` + একটা `emitMakoTrace`, **কোনো register পড়ে না, কোনো decode ডাকে না** (P68/P69/P70 precedent; P67-ধরনের crash আর হওয়ার কথা নয়)।
  - ছয়টা wrapper (`onCatch`, `onUidAwaitRet`, `onEncryptCall`, `onBaseUrlCallSite`, `onBaseUrlSet`, `onAdvertisingId`) — try/catch, errno save/restore।
  - `kSites[]`-এ ৬টা নতুন entry (NEXT entry-র পরে) — মোট ২৫ + ৬ = **৩১**। count literal ২৫ → ৩১ সব জায়গায় (`if (okCount == 31)`, `\"31/31 hooks installed\"`, HookHealth reason `\"31/31 intercepts installed\"`, দুই ALOGD, partial শাখার `/31`)। Header কমেন্টে Patch 71 অনুচ্ছেদ (try/catch সংশোধন + ROOT CAUSE + সিদ্ধান্ত-তালিকা), P68 অনুচ্ছেদের count-দাবি \"count stays 25 since P70\" → \"count stays 31 since P71\"।
  - **ছোঁয়া হয়নি:** P66-র ১০ সেকেন্ড delay (`kInstallDelayMs=10000`), ২৫টা P70 হুক (onRequest এখনো marker-only — decode ফেরানো হয়নি), `kReqBaseUrlOff = 0x48` / `kReqPathOff = 0x5c` (#46-তে ফোনে প্রমাণিত), P65 ডিকোডিং, 5000-লাইনের cap তিনটে, mincore hardening।
- **`Bcore/src/main/cpp/Hook/MakoGateHook.h` — শুধু ডক:** \"25 proven addresses\" → \"31 proven addresses\"; Patch 71 অনুচ্ছেদ (ROOT CAUSE chain + ৬ ঠিকানা + success signature); decision গাইডে P70 try/catch দাবির **সংশোধন** (Blutter exception table ছাপে না — "catch নেই" প্রমাণ করা যায়নি; 0xeb86a0 ব্লকই handler-আকৃতির প্রমাণ)।
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/HookHealth.java`:** নতুন EXPECTED row `fake.GaidHook` ("System properties / native" গ্রুপে — per-user GAID হুকের OK / SKIPPED / FAILED লাইন); Mako gate কমেন্টে \"25 intercepts installed\" → \"31 intercepts installed\"।
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/LiveTrace.java` — HEADER-এ:** `\"25/25 hooks installed\"` → `\"31/31 hooks installed\"`; BASE-* লাইনে Patch 71 বাক্য (try/catch সংশোধন + ৬ ঠিকানা + GAID ফিক্স নোট + success / fix-did-not-land signature)। Java logic ছোঁয়া হয়নি।

## নতুন লগ লাইন (ফরম্যাট + উদাহরণ)
- **GAID হুক (Java, সব অ্যাপে):** Hook Health-এ `fake.GaidHook` OK, reason `Pine hook installed on AdvertisingIdClient.getAdvertisingIdInfo (returns per-user GAID gaid=<uuid>, GMS never called)`; Live Trace-এ `[Patch71.Gaid] installed gaid=<uuid>` (api `Patch71.Gaid`)। GMS নেই এমন অ্যাপে SKIPPED (`AdvertisingIdClient not found in this app...`) — failure নয়।
- **CATCH (0xeb86a0):** `[MAKO-BASE] CATCH onRequest catch-path entered (0xeb86a0)` (api `Mako.Gate.BASE-CATCH`) — handler পথ চললেই ফায়ার করে; ফিক্স কাজ করলে আসবে না।
- **UID-AWAIT (0x718494):** `[MAKO-BASE] UID-AWAIT platformUid GAID await returned (0x718494)` (api `Mako.Gate.BASE-UID-AWAIT`) — GAID Future value ফিরলেই ফায়ার করে।
- **ENCRYPT-CALL (0xeb856c):** `[MAKO-BASE] ENCRYPT-CALL encrypt called (0xeb856c)` (api `Mako.Gate.BASE-ENCRYPT-CALL`)।
- **BASEURL-CALLSITE (0xeb8588):** `[MAKO-BASE] BASEURL-CALLSITE baseUrl() called (0xeb8588)` (api `Mako.Gate.BASE-BASEURL-CALLSITE`)।
- **BASEURL-SET (0xeb859c):** `[MAKO-BASE] BASEURL-SET baseUrl=() called (0xeb859c)` (api `Mako.Gate.BASE-BASEURL-SET`)।
- **ADID (0x7196e0):** `[MAKO-BASE] ADID AdvertisingId::id called (0x7196e0)` (api `Mako.Gate.BASE-ADID`) — GAID fetch চেষ্টা হলেই ফায়ার করে।
- **Install লাইন বদলেছে:** `[MAKO-GATE] 31/31 hooks installed` (আগে 25/25)। Hook Health-এ `mako.Gate.hooks` OK, reason `\"31/31 intercepts installed\"`।

## এক্সপোর্ট পড়ার সিদ্ধান্ত-তালিকা — ফিক্স কাজ করলে (success signature)
- **ADID → UID-AWAIT → UID-RET → GET-MODEL / GET-TZ / GET-TZID / GET-OSVER / GET-HDRS → ENCRYPT-CALL → BASEURL-CALLSITE → BASEURL-SET → BASEURL-CALL → BASEURL (`https://api.matchu.app/mako/`) → NEXT → REQ `baseUrl=https://api.matchu.app/mako/`** — আর **CATCH ×0, login request-এ কোনো PROCEED-COLLAPSE নেই, toast নেই**। এটাই ফিক্সের প্রমাণ।
- **ফিক্স কাজ করেনি (fix-did-not-land signature):** ADID ফায়ার করেছে, কিন্তু UID-AWAIT ×0, UID-RET ×0, **CATCH ফায়ার করেছে**, NEXT ফায়ার করেছে, collapse — মানে catch hypothesis সত্য, কিন্তু GAID হুক বসেনি (Hook Health-এ `fake.GaidHook` FAILED/SKIPPED দেখুন — কোনটা, আর কেন)।
- **CATCH ফায়ার করেও BASEURL-CALLSITE / BASEURL-SET ফায়ার করলে** — call-site হুকগুলো কাজ করছে, কিন্তু entry হুক (ENCRYPT / BASEURL-CALL) ভাঙা — flow ঠিক আছে, হুক ভাঙা।
- **ADID-ই ফায়ার না করলে** — GAID fetch ওই request-এ চেষ্টাই হয়নি (static cache / SharedPreferences `device_id` থেকে platformUid ফিরেছে) — তখন UID-RET-ই দেখুন; ফিক্স ওই request-এ প্রাসঙ্গিক নয়।

## যা প্রমাণিত নয় — সৎভাবে
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + ফোনে Mako splash পেরিয়ে খোলা (crash ছাড়া) + toast-এর পরপরই নেওয়া fresh Diagnostics এক্সপোর্ট।** Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **GAID হুকের ফোন-প্রমাণ বাকি।** Pine `MethodReplacement.returnConstant` আর guest-loader resolution কোড-পড়া যাচাই — ফোনে `fake.GaidHook` OK + `Patch71.Gaid` লাইন + login success-ই প্রমাণ। হুক বসতে ব্যর্থ হলে (FAILED) ফোনের লাইনেই কারণ থাকবে।
- **catch ব্লক (0xeb86a0) এখনো hypothesis — ফোনে CATCH লাইনই সিদ্ধান্ত দেবে।** 0xeb86a0 ব্লকের আকৃতি handler-এর মতো — এটা asm-পড়া প্রমাণ, ফোন-প্রমাণ নয়। CATCH ফায়ার করলে hypothesis সত্য; NEXT ফায়ার করে CATCH ×0 হলে hypothesis মরে।
- **GAID fetch-এর 10 সেকেন্ড bind-stall পথ (real cloned GMS থাকলে) এই ফিক্সে প্রাসঙ্গিক নয়** — হুক original method-কে ডাকেই না, তাই bind কখনো চেষ্টা হয় না। MicroG ইনস্টল থাকলেও হুক GAID দেয় — MicroG-র GAID ব্যবহার হয় না।
- **Dart HttpClient DNS divergence — পরের blocker, এই প্যাচের scope নয়।** #47-তে ping request-গুলো (`https://api.<hash>.com/vchat/ping`, `_pingDio`, interceptor ছাড়া) Dart-এ `SocketException: Failed host lookup` দেয়, অথচ native getaddrinfo একই host resolve করে। লগইন gate ঠিক হলে এটা পরের ধাপের audit।

## এই প্যাচ যা স্পষ্ট করে বলে
- এখানে কম্পাইল করা হয়নি — প্রমাণ শুধু পরের সবুজ **extract-triggered** GitHub Actions বিল্ড + ফোনে Mako খুলে splash পেরিয়ে লগইন পর্যন্ত যাওয়া (কোনো crash ছাড়া) + লগইন attempt-এর পরপরই নেওয়া fresh Diagnostics এক্সপোর্ট, যেখানে login request-এ **কোনো PROCEED-COLLAPSE নেই** আর `[MAKO-BASE]` লাইনগুলো উপরের success signature মেলায়।

## Patch 71 টেস্ট করার তালিকা (ফোনে)
1. **সঠিক রানের APK ইনস্টল করতে হবে:** extract-triggered রান সবুজ হলে তার Artifact `CloneLab-debug-apk` ডাউনলোড করে ইনস্টল করবেন (upload-triggered রান পুরোনো কোড বানায় — P46-র শিক্ষা)। Mirror-সমস্যা (আগেরবারের 502-র মতো) হলে \"Re-run failed jobs\" চাপবেন — কোডের এরর নয়।
2. Mako খুলুন — **splash (লোগো + ঘুরন্ত চাকা) পেরিয়ে লগইন স্ক্রিন আসতে হবে, কোনো crash ছাড়া।** GAID হুক বসার পর crash হলে সঙ্গে সঙ্গে জানাবেন (কোন অ্যাপ খুলতে গিয়ে, কত সেকেন্ড পর)।
3. Hook Health-এ `fake.GaidHook` OK আছে কিনা দেখুন (reason-এ gaid=<uuid> থাকবে) — FAILED হলে reason-টা জানাবেন; SKIPPED হলে কোন অ্যাপে (Mako-তে SKIPPED হওয়ার কথা নয়)।
4. Live Trace-এ `[MAKO-GATE] libapp.so verified, waiting 10s before installing hooks (Patch 66 startup-delay)` লাইন খুঁজুন, তার ~১০ সেকেন্ড পরে `[MAKO-GATE] 31/31 hooks installed` — দুটোই থাকতে হবে। না থাকলে (যেমন 30/31) failed-এর নামটা জানাবেন।
5. **FIRST request-টা ধরতে Mako fresh install করুন (বা CloneLab-এ Mako-র data clear করুন), তারপর লগইন চাপার আগে ~১০ সেকেন্ড অপেক্ষা করুন** (launch-এর পর), তারপর Email login (বা Skip) চাপুন — **এবার toast আসার কথা নয়; লগইন এগোবে (বা সার্ভার-সাড়া আসবে)।** লগইন attempt-এর **পরপরই** Diagnostics export নিন। Repeat request-এর getter sequence diagnostic নয় — প্রথম login attempt-টাই আসল।
6. Live Trace-এ PROCEED-COLLAPSE লাইন আছে কিনা দেখুন — **না থাকলেই ফিক্স কাজ করেছে।** থাকলে তার ঠিক আগের `[MAKO-BASE]` লাইনগুলো পড়ুন (ADID / UID-AWAIT / CATCH / BASEURL-CALLSITE / BASEURL-SET কোনগুলো এল) আর উপরের সিদ্ধান্ত-তালিকা দিয়ে মেলান। কোন লাইনগুলো এল আর কোনগুলো এল না, সেটা জানাবেন।

## Patch 70 — platformUid ফিরেছে কিনা + onRequest শেষ হয়েছে কিনা: ৩টা entry-only মার্কার (2026-12-05)

## কেন
- **Diagnostics #46 প্রমাণ করেছে onRequest চলছে, platformUid ডাকা হচ্ছে, কিন্তু তারপর আর কিছুই চলছে না।** Mako failing login request-গুলোতে `AppInterceptor.onRequest` (0xeb7ebc) চলেছে, `DeviceHelper.platformUid` (GAID fetch, entry 0x718404) ডাকা হয়েছে — কিন্তু platformModel / getTimeZone / getTimeZoneIdentifier / getOsVersion / apiHeaders / encrypt / `Api.baseUrl()` **একবারও চলেনি**, আর request-এর baseUrl সত্যিই খালি → Dart \"No host specified in URI\" → toast। **এই প্যাচ দুটো প্রশ্নের উত্তর মাপে: (১) platformUid কি ফিরেছে (RETURN করেছে)? (২) onRequest কি শেষ হয়েছে (handler.next() ডেকেছে)?**
- **try/catch অনুমান বাতিল — asm থেকে প্রমাণিত।** onRequest-এ কোনো try/catch নেই, কোনো early return নেই, কোনো `ret` নেই (0xeb7ebc–0xeb901c) — একমাত্র exit `0xeb8704`-এ `b #0xf4de14`, next()-এর পরে। তাই platformUid throw করলে onRequest-এর Future error-এ শেষ হয় আর next() কখনো চলে না — আর request URI construction পর্যন্ত পৌঁছানো মানেই onRequest next() দিয়ে স্বাভাবিকভাবে শেষ হয়েছে, যার জন্য encrypt (0xeb856c) আর baseUrl() (0xeb8588) পেরিয়ে যাওয়া লাগে। এই প্যাচে try/catch ঘিরে কিছু বানানো হয়নি — ওটা নেই বলেই।

## প্রমাণ (asm থেকে যাচাই করা — Worker A, Blutter `// ** addr:` লাইন)
- **platformUid ASYNC — plain `ret` একটাও নেই।** ঠিক দুটো exit site, দুটোই `b #0xf4de14 ; ReturnAsyncNotFutureStub`:
  - **`0x718438` — cached fast path** (x0 = আগেরবার সংরক্ষিত uid)।
  - **`0x71851c` — main/fresh path** (x0 = static field 0x1d68 থেকে আবার লোড করা uid String, `0x718508`-এ `SpUtils::writeToBase`-এর পরে)।
  - `AdvertisingId::id` (0x718484) throw করলে বা তার Future AwaitStub-এ (0x718490) error হলে দুটো site-এর **কোনোটাই ফায়ার করবে না** — entry-ছাড়া-return-ই throw-এর সংকেত। এই function-এ কোনো catch block নেই। `0x7183f8`-এর `ret` আগের function-এর — হুক করা হয়নি।
- **handler.next() call site — ঠিক একটা: `0xeb86fc`** (`bl #0xeb745c ; RequestInterceptorHandler::next`, x1 = handler, x2 = options)। onRequest-এ কোনো `resolve()`/`reject()` site নেই। `0xeb86f4`-এর next() preamble-এ শুধু fall-through-এই পৌঁছানো যায়; 0xeb86a0–0xeb86f0 ব্লকে ওদিকে যাওয়ার কোনো branch নেই — তবু fall-through-এ next() চলেই। pre-hook call-এর **আগে** ফায়ার করে — onRequest next()-এ পৌঁছেছে, এটাই প্রমাণ করে; next() ফিরেছে, তা নয়। return-site হুকই getter ফেরার প্রমাণ।
- **৭টা P69 ঠিকানা আবার মিলিয়ে নেওয়া** (encrypt 0xeb871c, platformUid 0x718404, platformModel 0x717d24, getTimeZone 0x9acbfc, getTimeZoneIdentifier 0x9ac828, getOsVersion 0x715eb4, apiHeaders 0x9e7360) আর baseUrl() 0x9e7b50 — সব ঠিক আছে, বদলায়নি।

## কী বদলানো হয়েছে (file:line)
- **`Bcore/src/main/cpp/Hook/MakoGateHook.cpp`:**
  - Header কমেন্টে Patch 70 অনুচ্ছেদ (P69 অনুচ্ছেদের পরে) — কেন, ৩ ঠিকানা, try/catch বাতিলের প্রমাণ, সিদ্ধান্ত-তালিকা।
  - P68 অনুচ্ছেদের count-দাবি সংশোধন: \"count stays 22 since P69\" → \"count stays 25 since P70\"; doOnRequest কমেন্টে \"install count stays 22\" → 25।
  - নতুন ঠিকানা constant: `kPlatformUidRetCached 0x718438`, `kPlatformUidRetMain 0x71851c`, `kNextSite 0xeb86fc` (P69 constant-গুলোর পরে)।
  - তিনটা নতুন entry-only মার্কার body: `doPlatformUidRetCached`, `doPlatformUidRetMain`, `doNext` — প্রতিটা `(void) ctx;` + একটা `emitMakoTrace`, **কোনো register পড়ে না, কোনো decode ডাকে না** (P68-র onRequest precedent; P67-ধরনের crash আর হওয়ার কথা নয়)। দুটো UID-RET body আলাদা, যাতে value string-এ site-এর ঠিকানা থাকে।
  - তিনটা wrapper: `onPlatformUidRetCached`, `onPlatformUidRetMain`, `onNext` — `onPlatformUid`-এর pattern-এ (try/catch, errno save/restore)।
  - `kSites[]`-এ ৩টা নতুন entry (ENCRYPT entry-র পরে) — মোট ২২ + ৩ = **২৫**। count literal ২২ → ২৫ ছয় জায়গায় (`if (okCount == 25)`, `\"25/25 hooks installed\"`, HookHealth reason `\"25/25 intercepts installed\"`, দুই ALOGD, partial শাখার `/25`)। Header/section কমেন্টের ২২-ও ২৫ হয়েছে।
  - **ছোঁয়া হয়নি:** P66-র ১০ সেকেন্ড delay (`kInstallDelayMs=10000`), ২২টা P69 হুক (onRequest এখনো marker-only — decode ফেরানো হয়নি), `kReqBaseUrlOff = 0x48` / `kReqPathOff = 0x5c` (#46-তে ফোনে প্রমাণিত), P65 ডিকোডিং, 5000-লাইনের cap তিনটে, mincore hardening। 0x47/0x5b কোথাও অফসেট হিসেবে ফেরানো হয়নি (কমেন্টে শুধু asm immediate-এর উদ্ধৃতি)।
- **`Bcore/src/main/cpp/Hook/MakoGateHook.h` — শুধু ডক:** \"22 proven addresses\" → \"25 proven addresses\"; Patch 70 অনুচ্ছেদ (P69 অনুচ্ছেদের পরে); decision গাইডে Patch 70 মার্কার-তালিকা (UID-RET / NEXT পড়ার নিয়ম + try/catch বাতিলের নোট)।
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/LiveTrace.java` — HEADER-এ:** `\"22/22 hooks installed\"` → `\"25/25 hooks installed\"`; BASE-* লাইনে Patch 70 বাক্য (৩ ঠিকানা, UID-RET/NEXT পড়ার নিয়ম, try/catch বাতিল)। Java logic ছোঁয়া হয়নি।
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/HookHealth.java` — শুধু কমেন্ট:** \"22 intercepts installed\" → \"25 intercepts installed\" (৩টা key একই, কোড বদলায়নি)।

## নতুন লগ লাইন (ফরম্যাট + উদাহরণ)
- **UID-RET cached (0x718438):** `[MAKO-BASE] UID-RET platformUid returned (0x718438)` (api `Mako.Gate.BASE-UID-RET`)।
- **UID-RET main (0x71851c):** `[MAKO-BASE] UID-RET platformUid returned (0x71851c)` (api `Mako.Gate.BASE-UID-RET`)।
- **NEXT (0xeb86fc):** `[MAKO-BASE] NEXT onRequest proceeded` (api `Mako.Gate.BASE-NEXT`)।
- **Install লাইন বদলেছে:** `[MAKO-GATE] 25/25 hooks installed` (আগে 22/22)। Hook Health-এ `mako.Gate.hooks` OK, reason `\"25/25 intercepts installed\"`।

## এক্সপোর্ট পড়ার সিদ্ধান্ত-তালিকা (PROCEED-COLLAPSE লাইনের কাছের [MAKO-BASE] লাইন দেখুন) — আপডেট
- **UID-RET ফায়ার করেছে** → platformUid ফিরেছে (GAID fetch শেষ হয়েছে)।
- **GET-UID ফায়ার করেছে কিন্তু UID-RET কখনো করেনি** → platformUid hang করছে বা throw করছে (তার Future কখনো value নিয়ে শেষ হয়নি)।
- **NEXT ফায়ার করেছে** → onRequest স্বাভাবিকভাবে শেষ হয়ে এগিয়েছে (request URI construction-এ বৈধভাবেই পৌঁছেছে — যার জন্য encrypt আর baseUrl() পেরিয়ে যাওয়া লাগে; তাই NEXT ফায়ার করেও BASEURL-CALL কখনো না এলে baseUrl() call-টাই বা তার হুকই সন্দেহভাজন)।
- **collapse হচ্ছে কিন্তু NEXT কখনো ফায়ার করেনি** → onRequest কখনো শেষ হয়নি; failing request অন্য পথে (বা অন্য Dio/interceptor দিয়ে) URI construction-এ পৌঁছেছে।
- **try/catch অনুমান আর জীবিত নয়** — এক্সপোর্ট পড়ার সময় ধরে নেবেন না যে onRequest-এর ভেতরে কোনো catch platformUid-র throw গিলে ফেলেছে; onRequest-এ কোনো catch নেই।

## যা প্রমাণিত নয় — সৎভাবে
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + ফোনে Mako splash পেরিয়ে খোলা (crash ছাড়া) + toast-এর পরপরই নেওয়া fresh Diagnostics এক্সপোর্ট।** Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **৩টা নতুন হুকের ঠিকানা asm-পড়া যাচাই, ফোন-যাচাই নয়।** Return site দুটো `ReturnAsyncNotFutureStub` branch আর next() call site — Blutter asm থেকে নেওয়া; কিন্তু ফোনে UID-RET/NEXT লাইন না এলে (বা crash হলে) ওই হুকই প্রথম সন্দেহভাজন; তখন GET/ENCRYPT/REQ + BASEURL + ONREQ-ই যথেষ্ট হবে।
- **UID-RET না ফায়ার করা মানেই throw — এটা সিদ্ধান্ত, প্রমাণ নয়।** GET-UID ফায়ার করে UID-RET না ফায়ার করলে দুটো ব্যাখ্যা থাকে (hang বা throw) — এই প্যাচ ওই দুটোকে আলাদা করতে পারে না; পরের ধাপ হবে AwaitStub (0x718490) বা AdvertisingId::id-কে আরও সূক্ষ্মভাবে মাপা।
- **toast-এর কোনো ফিক্স নেই — শুধু মাপা।** platformUid ফিরেছে কিনা আর onRequest শেষ হয়েছে কিনা জানা গেলেই ফিক্সের সিদ্ধান্ত হবে, পরের প্যাচে।

## এই প্যাচ যা স্পষ্ট করে বলে
- এখানে কম্পাইল করা হয়নি — প্রমাণ শুধু পরের সবুজ **extract-triggered** GitHub Actions বিল্ড + ফোনে Mako খুলে splash পেরিয়ে লগইন পর্যন্ত যাওয়া (কোনো crash ছাড়া) + toast-এর পরপরই নেওয়া fresh Diagnostics এক্সপোর্ট, যেখানে PROCEED-COLLAPSE-র কাছে নতুন `[MAKO-BASE]` UID-RET / NEXT লাইনগুলো থাকবে।

## Patch 70 টেস্ট করার তালিকা (ফোনে)
1. **সঠিক রানের APK ইনস্টল করতে হবে:** extract-triggered রান সবুজ হলে তার Artifact `CloneLab-debug-apk` ডাউনলোড করে ইনস্টল করবেন (upload-triggered রান পুরোনো কোড বানায় — P46-র শিক্ষা)। Mirror-সমস্যা (আগেরবারের 502-র মতো) হলে \"Re-run failed jobs\" চাপবেন — কোডের এরর নয়।
2. Mako খুলুন — **splash (লোগো + ঘুরন্ত চাকা) পেরিয়ে লগইন স্ক্রিন আসতে হবে, কোনো crash ছাড়া।** নতুন ৩টা হুক বসার পর crash হলে সঙ্গে সঙ্গে জানাবেন (কোন হুকের পর, কত সেকেন্ড পর)।
3. Live Trace-এ `[MAKO-GATE] libapp.so verified, waiting 10s before installing hooks (Patch 66 startup-delay)` লাইন খুঁজুন, তার ~১০ সেকেন্ড পরে `[MAKO-GATE] 25/25 hooks installed` — দুটোই থাকতে হবে। না থাকলে (যেমন 24/25) failed-এর নামটা জানাবেন।
4. **FIRST request-টা ধরতে Mako fresh install করুন (বা CloneLab-এ Mako-র data clear করুন), তারপর লগইন চাপার আগে ~১০ সেকেন্ড অপেক্ষা করুন** (launch-এর পর), তারপর Email login (বা Skip) চাপুন যতক্ষণ \"Network not stable\" toast না আসে — **toast আসার পরপরই** Diagnostics export নিন। Repeat request-এর getter sequence diagnostic নয় — প্রথম login attempt-টাই আসল।
5. Live Trace-এ PROCEED-COLLAPSE লাইনের ঠিক আগের `[MAKO-BASE]` লাইনগুলো পড়ুন — বিশেষ করে `GET platformUid called` → `UID-RET platformUid returned (0x718438)` বা `(0x71851c)` এল কিনা, আর `NEXT onRequest proceeded` এল কিনা — কোন লাইন পর্যন্ত এল আর কোথায় থামল, উপরের সিদ্ধান্ত-তালিকা দিয়ে মেলান। কোন লাইনগুলো এল আর কোনগুলো এল না, সেটা জানাবেন।

## Patch 69 — onRequest কোথায় থামে: ভেতরের ৭ ধাপে entry-only মার্কার + REQ অফসেট-সংশোধন (2026-12-05)

## কেন
- **Diagnostics #45 প্রমাণ করেছে onRequest চলছে, কিন্তু baseUrl() চলছে না।** Mako ৩ বার খুলেছে, ১৫/১৫ হুক বসেছে ×২, FATAL ০, crash নেই — তবু toast ৩ বারই এসেছে, প্রতিবার PROCEED-COLLAPSE + DIO-ERROR (একই ArgumentError "No host specified in URI")। **decisive নতুন তথ্য: `Api.baseUrl()` একবারও চলেনি** — পুরো এক্সপোর্টে BASEURL-CALL ×০ আর BASEURL ×০, অথচ ONREQ চলেছে ×৩ (প্রতিটা collapse-এর ৭–৯ ms আগে)। অর্থাৎ AppInterceptor.onRequest failing request-গুলোর জন্য চলছে, কিন্তু `Api.baseUrl()` কখনো ডাকে না (onRequest body-তে `0xeb8588: bl baseUrl()`-এ কখনো পৌঁছায় না) — request-এর baseUrl কখনো সেট হয় না।
- **Domain manager ঠিক কাজ করছে — তবু baseUrl সেট হয় না।** DOMAIN-MGR getBackupDomainName ×১, DOMAIN-OK 76aca206c0e2134956dc03c144fe7ad2.com ×১, SETBACKUP ×২ (দুটো hashed backup domain) — domain সেট আছে, কিন্তু baseUrl() না চলায় সেটা কখনো ব্যবহার হয় না।
- **REQ ৬/৬ বার `(undecoded)` — অন্ধ বিচারক।** ৩টা collapse + ৩টা hashed-host SocketException REQ — সবগুলোতেই `[MAKO-BASE] REQ baseUrl=(undecoded) path=(undecoded)`। effective baseUrl request-এর ভেতর থেকে পড়া যায়নি — "No host" এররই শুধু প্রমাণ দেয় URI-তে host নেই। এই প্যাচ দুটো কাজ করে: (১) onRequest-এর ভেতরের ৭ ধাপে entry-only মার্কার বসিয়ে কোথায় থামছে তা মাপা; (২) REQ decode-এর off-by-one সারিয়ে বিচারককে চোখ ফিরিয়ে দেওয়া। **কোনো ফিক্স নেই — শুধু মাপা।**

## প্রমাণ (asm থেকে যাচাই করা — এই ধাপে Blutter asm ফাইল নিজে পড়ে মিলিয়ে নেওয়া)
- **৭টা নতুন সাইট — সবগুলোর entry ঠিকানা `// ** addr:` লাইন থেকে নেওয়া, আর onRequest-এর ৮টা `bl` target-এর সঙ্গে মিলিয়ে নেওয়া:**
  - **`AESKits::encrypt` entry 0xeb871c** (`whisper/http/api.dart:863`, `// ** addr: 0xeb871c, size: 0x120`, normal EnterFrame prologue) — **0xeb856c নয়, ওটা onRequest-এর ভেতরের call site**; onRequest-এ `0xeb856c: bl #0xeb871c`। encrypt-এর Await 0xeb857c-তেই থামার প্রধান সন্দেহ।
  - **`DeviceHelper.platformUid` 0x718404** (`device_utils.dart:694`, async getter, `// ** addr: 0x718404, size: 0x128`); onRequest-এ `0xeb7f0c: bl #0x718404`।
  - **`DeviceHelper.platformModel` 0x717d24** (`device_utils.dart:85`, async getter, size 0x100); onRequest-এ `0xeb7f4c: bl #0x717d24`।
  - **`DeviceHelper.getTimeZone` 0x9acbfc** (`device_utils.dart:903`, **SYNCHRONOUS — String ফেরায়, async নয়**, size 0x1f0); onRequest-এ `0xeb7f8c: bl #0x9acbfc`।
  - **`Locate.getTimeZoneIdentifier` 0x9ac828** (`location.dart:12886`, async, size 0x90); onRequest-এ `0xeb7fe4: bl #0x9ac828`।
  - **`DeviceHelper.getOsVersion` 0x715eb4** (`device_utils.dart:13`, async, size 0x94); onRequest-এ `0xeb8048: bl #0x715eb4`।
  - **`AppInterceptor.apiHeaders` 0x9e7360** (`api.dart:3094`, async, size 0x7c4); onRequest-এ `0xeb80f4: bl #0x9e7360`।
  - baseUrl() নিজে: onRequest-এ `0xeb8588: bl #0x9e7b50` — এই ৮টা `bl` target সবগুলো entry-র সঙ্গে মিলেছে।
- **Branch analysis (Worker A) — onRequest-এ baseUrl() এড়ানোর কোনো পথ নেই।** 0xeb8288–0xeb8588-এ baseUrl() call এড়াতে পারে এমন কোনো conditional branch নেই, আর ওই range-এ কোনো `ret`/exit-ও নেই। 0xeb8588 না চলার একমাত্র mechanism **EXCEPTION**: সবচেয়ে সম্ভাব্য encrypt-এর Await 0xeb857c (encrypt-এর future throw করলে), অথবা ঠিক আগের `int::parse` 0xeb855c, অথবা 0xeb8288-এর আগের getter/apiHeaders await-গুলো (0xeb7f18, 0xeb7f58, 0xeb7ff0, 0xeb8054, 0xeb8100)। এই analysis-এর জন্য আলাদা হুক যোগ করা হয়নি — মার্কারগুলোই যথেষ্ট।
- **REQ off-by-one — নিজে asm পড়ে যাচাই করা (Worker B-র দাবি, এই ধাপে আবার পড়ে মিলিয়েছি):** `dio/src/options.dart`-এ `uri` getter (`// ** addr: 0x6b2ca8`): `SetupParameters(RequestOptions this /* r1 => r1, fp-0x10 */)` — x1 = `this`; `0x6b2cc4: ldur w0, [x1, #0x5b]` path পড়ে, `0x6b2d10: ldur x0, [fp, #-0x10]` (আবার `this`), `0x6b2d14: ldur w1, [x0, #0x47]` baseUrl পড়ে — **x0/x1 দুটোই `this`, tagged heap pointer** (পরের `DecompressPointer` আর `[x3, #-1]`-এ LoadClassIdInstr tag-প্রমাণ)। তাই আসল অফসেট = asm immediate + ১: **baseUrl 0x48, path 0x5c**। ctor-ও মেলে: `0x6b7510: stur w0, [x8, #0x5b]` — x8 tagged নতুন object (ঠিক পরের `ldurb w16, [x8, #-1]` write-barrier tag-read প্রমাণ করে), তাই আসল অফসেট 0x5c। ফাইলের নিজের প্রমাণিত convention-ও একই: ApiException code @8 এসেছে `stur x0,[x1,#7]` থেকে, message @16 এসেছে `stur w0,[x1,#0xf]` থেকে, Response statusCode @20 এসেছে `ldur w1,[x0,#0x13]` থেকে — সবগুলোতেই asm immediate + ১ = আসল অফসেট। P67-র "0x48 ছিল Field-METADATA অফসেট" দাবি ভুল — Blutter field-metadata অফসেট আসল অফসেটই (`lenOffset:8`/`dataOffset:16` কাজ করে), তাই metadata 0x48 asm #0x47-এর সঙ্গে **মেলে**, বিরোধ করে না। এক byte কম পড়লে shifted word আসে, যা `decompressTagged` alignment/readability বা String-cid চেকে ভাঙে → দুই field-ই `(undecoded)`, প্রতিবার — ঠিক #45-র এক্সপোর্ট (৬/৬), অথচ object-level cid-3789 চেক পাস করেছে আর DOMAIN/SETBACKUP (field-offset পড়ে না) কাজ করেছে।
- **Lazy-init caching caveat — এক্সপোর্ট পড়ার সময় মনে রাখতে হবে:** প্রতিটা getter repeat request-এ পুরোপুরি skip হয়, একবার field cache হয়ে গেলে (LoadField + `b.ne` skip)। তাই **২য়/৩য় request-এ getter মার্কার না থাকা কিছুই প্রমাণ করে না** — শুধু FIRST request-এর (fresh install / clear data-র পর) মার্কার sequence-ই diagnostic। Call order: platformUid → platformModel → getTimeZone → getTimeZoneIdentifier → getOsVersion → apiHeaders → encrypt → baseUrl।

## কী বদলানো হয়েছে (file:line)
- **`Bcore/src/main/cpp/Hook/MakoGateHook.cpp` (মোট লাইন ২২৮৫ → ২৫১০):**
  - Header কমেন্টে Patch 69 অনুচ্ছেদ (line 230) — কেন, ৭ ঠিকানা, branch analysis, lazy-init caveat, অফসেট-সংশোধন।
  - P67 অনুচ্ছেদের অফসেট-দাবি সংশোধন (line 169–185): baseUrl real+0x48, path real+0x5c — tagged-pointer প্রমাণসহ; P67-র "0x47, NOT 0x48" দাবি ভুল বলে লেখা। (কমেন্টে `#0x47`/`#0x5b` লেখাগুলো এখন শুধু asm immediate-এর উদ্ধৃতি — কোনো জায়গায় অফসেট হিসেবে 0x47/0x5b আর নেই।)
  - নতুন ঠিকানা constant (line 368–374): `kEncryptEntry 0xeb871c`, `kPlatformUidEntry 0x718404`, `kPlatformModelEntry 0x717d24`, `kGetTimeZoneEntry 0x9acbfc`, `kGetTimeZoneIdEntry 0x9ac828`, `kGetOsVersionEntry 0x715eb4`, `kApiHeadersEntry 0x9e7360` (line 345–367-এ প্রতিটার `// ** addr:` উদ্ধৃতিসহ কমেন্ট)।
  - `kReqBaseUrlOff = 0x48`, `kReqPathOff = 0x5c` (line 459–460) + ওপরের কমেন্ট (line 444–458) সংশোধন — tagged-pointer যুক্তিসহ।
  - সাতটা নতুন entry-only মার্কার body (line 1987–2034): `doPlatformUid`, `doPlatformModel`, `doGetTimeZone`, `doGetTimeZoneId`, `doGetOsVersion`, `doApiHeaders`, `doEncrypt` — প্রতিটা `(void) ctx;` + একটা `emitMakoTrace`, **কোনো register পড়ে না, কোনো decode ডাকে না** (P68-র onRequest precedent; P67-ধরনের crash আর হওয়ার কথা নয়)।
  - সাতটা wrapper (line 2087–2135): `onPlatformUid` … `onEncrypt` — `onOnRequest`-এর pattern-এ (try/catch, errno save/restore)।
  - `kSites[]`-এ ৭টা নতুন entry (line 2319–2325) — মোট ১৫ + ৭ = **২২**। count literal ১৫ → ২২ ছয় জায়গায় (line 2342–2351: `if (okCount == 22)`, `"22/22 hooks installed"`, HookHealth reason `"22/22 intercepts installed"`, দুই ALOGD, partial শাখার `/22`)। Header/section কমেন্টের ১৫-ও ২২ হয়েছে (line 234, 271, 1827, 2313, watcherMain কমেন্ট)।
  - **ছোঁয়া হয়নি:** P66-র ১০ সেকেন্ড delay (`kInstallDelayMs=10000`, line 509), ১৫টা P68 হুক (onRequest এখনো marker-only — decode ফেরানো হয়নি), P65 ডিকোডিং, 5000-লাইনের cap তিনটে, mincore hardening (`isResidentReadable`), P68 guard-গুলো। heap-range চেক যোগ করা হয়নি (কোডে bound নেই — আগের সিদ্ধান্তই)।
- **`Bcore/src/main/cpp/Hook/MakoGateHook.h` — শুধু ডক:** "15 proven addresses" → "22 proven addresses"; Patch 69 অনুচ্ছেদ (line 110); baseUrl/path অফসেট 0x48/0x5c (line 81–84, 134); decision গাইডে Patch 69 মার্কার-তালিকা (line 167)।
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/LiveTrace.java` — HEADER-এ এক লাইন:** line 123-এ `"15/15 hooks installed"` → `"22/22 hooks installed"`; line 124-এ BASE-* লাইনে অফসেট 0x48/0x5c + Patch 69 বাক্য (৭টা api নাম, lazy-init caveat, call order)। Java logic ছোঁয়া হয়নি।
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/HookHealth.java` — শুধু কমেন্ট:** line 241-এ "15 intercepts installed" → "22 intercepts installed" (৩টা key একই, কোড বদলায়নি)।

## নতুন লগ লাইন (ফরম্যাট + উদাহরণ)
- **GET-UID (0x718404):** `[MAKO-BASE] GET platformUid called` (api `Mako.Gate.BASE-GET-UID`)।
- **GET-MODEL (0x717d24):** `[MAKO-BASE] GET platformModel called` (api `Mako.Gate.BASE-GET-MODEL`)।
- **GET-TZ (0x9acbfc):** `[MAKO-BASE] GET getTimeZone called` (api `Mako.Gate.BASE-GET-TZ`)।
- **GET-TZID (0x9ac828):** `[MAKO-BASE] GET getTimeZoneIdentifier called` (api `Mako.Gate.BASE-GET-TZID`)।
- **GET-OSVER (0x715eb4):** `[MAKO-BASE] GET getOsVersion called` (api `Mako.Gate.BASE-GET-OSVER`)।
- **GET-HDRS (0x9e7360):** `[MAKO-BASE] GET apiHeaders called` (api `Mako.Gate.BASE-GET-HDRS`)।
- **ENCRYPT (0xeb871c):** `[MAKO-BASE] ENCRYPT called` (api `Mako.Gate.BASE-ENCRYPT`)।
- **REQ (0x6a7bdc) — বদলেছে:** অফসেট ঠিক হওয়ায় এখন `[MAKO-BASE] REQ baseUrl=<আসল মান> path=<আসল মান>` আসার কথা — যেমন `[MAKO-BASE] REQ baseUrl=(empty) path=user/check_email` বা `[MAKO-BASE] REQ baseUrl=https://api.matchu.app/mako/ path=user/check_email`।
- **Install লাইন বদলেছে:** `[MAKO-GATE] 22/22 hooks installed` (আগে 15/15)। Hook Health-এ `mako.Gate.hooks` OK, reason `"22/22 intercepts installed"`।

## এক্সপোর্ট পড়ার সিদ্ধান্ত-তালিকা (PROCEED-COLLAPSE লাইনের কাছের [MAKO-BASE] লাইন দেখুন) — আপডেট
- **FIRST request-এ (fresh install / clear data-র পর) একটা getter ফায়ার করল কিন্তু পরেরটা কখনো করল না** → onRequest আগের getter-এ থেমেছে (ওখানে hang বা throw)। **Repeat request-এ getter মার্কার না থাকা কিছুই প্রমাণ করে না** (lazy-init cache skip করে)।
- **GET-HDRS ফায়ার করেছে কিন্তু ENCRYPT কখনো করেনি** → থামা apiHeaders আর encrypt-এর মাঝে (timestamp বানানো / options-map পড়া / `int::parse` 0xeb855c)।
- **ENCRYPT ফায়ার করেছে কিন্তু BASEURL-CALL এখনো করেনি** → থামা encrypt-এর Await 0xeb857c (encrypt-এর future throw করেছে) — অথবা ঠিক আগের `int::parse`।
- **REQ এখন decode করে (baseUrl=<মান> path=<মান>)** → `(empty)` = request-এর baseUrl আসলেই খালি (onRequest কখনো সেট করেনি); আসল URL = "No host" এরর অন্য জায়গা থেকে এসেছে।
- **REQ অফসেট-সংশোধনের পরেও `(undecoded)`** → বিচারক এখনো অন্ধ — সোজা সেটাই জানাবেন; অনুমান করবেন না।
- **BASEURL-CALL ফায়ার করেছে** → onRequest baseUrl() call পর্যন্ত পৌঁছেছে — BASEURL মানটা পড়ুন।
- **আগের তালিকা (P68) এখনো প্রযোজ্য:** REQ baseUrl=(empty) + BASEURL `https://api.matchu.app/mako/` → interceptor-পথে দোষ; REQ baseUrl=(empty) + BASEURL (empty) → baseUrl() নিজেই খালি; ONREQ না ফায়ার করা → onRequest চলেইনি।

## যা প্রমাণিত নয় — সৎভাবে
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + ফোনে Mako splash পেরিয়ে খোলা (crash ছাড়া) + toast-এর পরপরই নেওয়া fresh Diagnostics এক্সপোর্ট।** Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **৭টা নতুন হুকের ঠিকানা asm-পড়া যাচাই, ফোন-যাচাই নয়।** entry ঠিকানা `// ** addr:` লাইন থেকে নেওয়া আর onRequest-এর `bl` target-এর সঙ্গে মিলানো — কিন্তু ফোনে GET/ENCRYPT লাইন না এলে (বা crash হলে) ওই হুকই প্রথম সন্দেহভাজন; তখন REQ + BASEURL + ONREQ-ই যথেষ্ট হবে।
- **REQ decode ফোনে যাচাই বাকি।** অফসেট-সংশোধন asm-যুক্তি দিয়ে প্রমাণিত (এই ধাপে `uri` getter + ctor store নিজে পড়ে মিলিয়েছি) — কিন্তু ফোনের এক্সপোর্টে REQ decode না হলে (এখনো `(undecoded)`) ধরে নিতে হবে decode-এ আরও কিছু ভুল আছে, অফসেট-সংশোধন যথেষ্ট নয়।
- **getter মার্কার sequence শুধু FIRST request-এ diagnostic।** Mako fresh install / clear data ছাড়া লগইন করলে getter-গুলো cache থেকে skip হবে — মার্কার না থাকা মানেই থামা নয়। এই সীমা ইচ্ছা করেই ডকুমেন্ট করা, প্যাচের বাগ নয়।
- **toast-এর কোনো ফিক্স নেই — শুধু মাপা।** onRequest কোথায় থামছে জানা গেলেই ফিক্সের সিদ্ধান্ত হবে, পরের প্যাচে।

## এই প্যাচ যা স্পষ্ট করে বলে
- এখানে কম্পাইল করা হয়নি — প্রমাণ শুধু পরের সবুজ **extract-triggered** GitHub Actions বিল্ড + ফোনে Mako খুলে splash পেরিয়ে লগইন পর্যন্ত যাওয়া (কোনো crash ছাড়া) + toast-এর পরপরই নেওয়া fresh Diagnostics এক্সপোর্ট, যেখানে PROCEED-COLLAPSE-র কাছে নতুন `[MAKO-BASE]` GET/ENCRYPT লাইনগুলো থাকবে।

## Patch 69 টেস্ট করার তালিকা (ফোনে)
1. **সঠিক রানের APK ইনস্টল করতে হবে:** extract-triggered রান সবুজ হলে তার Artifact `CloneLab-debug-apk` ডাউনলোড করে ইনস্টল করবেন (upload-triggered রান পুরোনো কোড বানায় — P46-র শিক্ষা)। Mirror-সমস্যা (আগেরবারের 502-র মতো) হলে "Re-run failed jobs" চাপবেন — কোডের এরর নয়।
2. Mako খুলুন — **splash (লোগো + ঘুরন্ত চাকা) পেরিয়ে লগইন স্ক্রিন আসতে হবে, কোনো crash ছাড়া।** নতুন ৭টা হুক বসার পর crash হলে সঙ্গে সঙ্গে জানাবেন (কোন হুকের পর, কত সেকেন্ড পর)।
3. Live Trace-এ `[MAKO-GATE] libapp.so verified, waiting 10s before installing hooks (Patch 66 startup-delay)` লাইন খুঁজুন, তার ~১০ সেকেন্ড পরে `[MAKO-GATE] 22/22 hooks installed` — দুটোই থাকতে হবে। না থাকলে (যেমন 21/22) failed-এর নামটা জানাবেন।
4. **FIRST request-টা ধরতে Mako fresh install করুন (বা CloneLab-এ Mako-র data clear করুন), তারপর লগইন চাপার আগে ~১০ সেকেন্ড অপেক্ষা করুন** (launch-এর পর), তারপর Email login (বা Skip) চাপুন যতক্ষণ "Network not stable" toast না আসে — **toast আসার পরপরই** Diagnostics export নিন। Repeat request-এর getter sequence diagnostic নয় — প্রথম login attempt-টাই আসল।
5. Live Trace-এ PROCEED-COLLAPSE লাইনের ঠিক আগের `[MAKO-BASE]` লাইনগুলো পড়ুন — বিশেষ করে `GET platformUid called` → `GET platformModel called` → `GET getTimeZone called` → `GET getTimeZoneIdentifier called` → `GET getOsVersion called` → `GET apiHeaders called` → `ENCRYPT called` → `BASEURL-CALL`, আর `REQ baseUrl=... path=...` — কোন লাইন পর্যন্ত এল আর কোথায় থামল, উপরের সিদ্ধান্ত-তালিকা দিয়ে মেলান। কোন লাইনগুলো এল আর কোনগুলো এল না, সেটা জানাবেন।

## Patch 68 — P67-র crash-ফিক্স: onRequest decode বাদ, mincore hardening (2026-12-04)

## কেন
- **P67 Mako-কে crash করিয়েছে — regression, জরুরি ফিক্স।** Diagnostics #44: ১৫টা হুক বসার ~০.৫ সেকেন্ড পর native crash — `Fatal signal 11 (SIGSEGV), code 2 (SEGV_ACCERR), fault addr 0x7101931100`, backtrace-এ 0xeb7000 পেজ (ওই পেজে শুধু onRequest হুকটাই থাকে), ৪-byte memcpy হুক callback-এর ভেতরে। **একটাও `[MAKO-BASE]` লাইন আসেনি** — লগ করার আগেই decode-এর ভেতরে crash।
- **ঠিকানা ভুল ছিল না — তবু crash হয়েছে।** Worker A asm আবার পড়ে প্রমাণ করেছে onRequest-এর addressing ঠিক ছিল: x2 = RequestOptions (cid 3789), baseUrl @0x47, path @0x5b (uri getter-এ `0x6b2cc4: ldur w0, [x1, #0x5b]` + `0x6b2d14: ldur w1, [x0, #0x47]`; `0xeb8588: bl baseUrl()` + `0xeb859c: bl baseUrl=` — receiver x2-slot object)। তবু হুক crash করেছে — তাই **hook-সময়ে ভুল pointer এল কেন, তার root cause প্রমাণিত নয়**, আর decode যেভাবে ship করা হয়েছিল সেভাবে unsafe। মেরামত নয় — decode বাদ দেওয়াই সিদ্ধান্ত।

## কী বদলানো হয়েছে (file:line)
- **`Bcore/src/main/cpp/Hook/MakoGateHook.cpp`:**
  - **onRequest decode বাদ (0xeb7ebc):** `doOnRequest` এখন শুধু marker — `[MAKO-BASE] ONREQ called` (api `Mako.Gate.BASE-ONREQ`, BY_DESIGN)। কোনো register পড়ে না, কোনো decode function ডাকে না। সাইট `kSites[]`-তেই আছে — install count **১৫**-ই আছে, `okCount == 15` টেস্ট আর `15/15 hooks installed` লাইন হুবহু আগের মতো।
  - **mincore hardening (মূল বদল):** নতুন helper `isResidentReadable` — `[addr, addr+len)`-র প্রথম আর শেষ পেজে `mincore()` ডাকে; false ফেরায় যদি mincore != 0 (unmapped) অথবা পেজ resident নয় (vec bit 0)। `isReadable` এখন msync-এর পাশাপাশি এটাও চায় (msync কলগুলো রাখা হয়েছে — belt and braces)। এতে `decompressTagged`, `getCid`/`readU32`, `decodeDartString`, `decodeFieldString` — সব call site-ই একসঙ্গে শক্ত হলো। `decodeDartString`-এর data memcpy-র আগের `isReadable` চেক আগেই ছিল — এখন সেটাও mincore পায়।
  - **কেন msync যথেষ্ট ছিল না:** msync(MS_ASYNC) শুধু জিজ্ঞেস করে range-টা mapped VMA-র ভেতরে কিনা — mapped-but-PROT_NONE (reserved-but-uncommitted heap) পেজেও 0 ফেরায়, আর পরের memcpy SEGV_ACCERR-এ ভাঙে। #44-র fault addr 0x7101931100 ঠিক এমনই reserved heap region-এ ছিল। mincore বলে পেজটা আসলে resident কিনা — live Dart heap object-এর পেজ সবসময় resident (anonymous heap পেজ কখনো swap হয় না, object allocate করার সময় পেজে লেখা হয়েছিল)। তাই non-resident মানেই decompressed pointer-টা garbage।
  - **null/Smi guard (decode-এর আগে):** `doDioCtor`-এ x3 — 0 হলে REQ লাইনে `(requestOptions-null)`, Smi হলে `(requestOptions-not-a-pointer)`; `doBaseUrlRet`-এ x0 — `(null)` / `(not-a-pointer)`; `decodeDomainSlot`-এ slot value — `(null)` / `(not-a-pointer)`; `doSetBackup`-এ x1 — `(null)` / `(not-a-pointer)`।
  - **heap-range চেক যোগ করা হয়নি — ইচ্ছা করেই।** কোডে heap-এর কোনো bound নেই (শুধু x28 থেকে heapBase), আর bound অনুমান করে বসানো হতো guessing। কমেন্টে এটা লেখা আছে।
  - **decompression formula ছোঁয়া হয়নি** (`heapBase + (int32)(uint32)tagged - 1`) — P64/P65 decode Diagnostics #41/#42/#43-তে কাজ করেছে, তাই প্রমাণিত।
  - Header কমেন্টে Patch 68 অনুচ্ছেদ; watcherMain-এর কমেন্টে "8 intercepts" → "15 intercepts"।
  - **ছোঁয়া হয়নি:** P66-র ১০ সেকেন্ড delay (`kInstallDelayMs=10000`), ৮টা পুরোনো হুক, P65 ডিকোডিং, 5000-লাইনের cap তিনটে, `[MAKO-BASE]` ট্যাগ।
- **`Bcore/src/main/cpp/Hook/MakoGateHook.h` — শুধু ডক:** "8/8 hooks installed" → "15/15 hooks installed" (line 54); Patch 68 অনুচ্ছেদ; decision গাইডে ONREQ এখন marker-only; safety লাইনে "msync + mincore residency page check"।
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/HookHealth.java` — শুধু কমেন্ট:** "6 intercepts" → "15 intercepts"।
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/LiveTrace.java` — HEADER-এ এক লাইন:** line 124-এ BASE-ONREQ এখন marker-only (`[MAKO-BASE] ONREQ called`, কোনো baseUrl/path value নেই — Patch 68, Diagnostics #44 SIGSEGV)। Java logic ছোঁয়া হয়নি।

## যা রাখা হয়েছে, কেন (asm প্রমাণ — Worker A)
- **`doDioCtor` REQ extension (0x6a7bdc, x3=RequestOptions):** field_7=requestOptions প্রমাণিত `0x6a7d48` / `0x6a7da8` store দিয়ে + `IOHttpClientAdapter::_fetch` চেইন `0x6b1f48`→`0x6b2724`→`0x6b2768`→`0x6a7bdc`। cid 3789 চেক আগেই ছিল; P68-এ null/Smi guard যোগ হয়েছে।
- **`Api.baseUrl()` ret site 0x9e7bc0:** আসলেই `ret` — x0 = interpolated String (`0x9e7bb4: bl _interpolate`, তারপর শুধু LeaveFrame, তারপর `0x9e7bc0: ret`)। null/Smi guard + mincore hardening যোগ হয়েছে।
- **Domain slot 0xa721e8 / 0xa72284 (`[fp,-0x10]`):** static 0x1d5c; store/load জোড়া `0xa721c8`→`0xa721d0`→`0xa721f4`, `0xa7223c`→`0xa72284`→`0xa72290` — দুই জায়গাতেই slot-এ domain String। null/Smi guard + mincore যোগ হয়েছে।
- **`_setBackupDomainName` 0xa727dc (x1 = domain String):** `0xa727ec: mov x2,x1`, `0xa728ac: StoreStaticField(0x1d5c, r2)`। null/Smi guard + mincore যোগ হয়েছে।
- **`getBackupDomainName` entry 0xa721a4:** আসল entry, marker-only — decode-ঝুঁকি নেই, আগের মতোই।

## নতুন লগ লাইন (ফরম্যাট + উদাহরণ)
- **ONREQ (0xeb7ebc) — বদলেছে:** এখন শুধু `[MAKO-BASE] ONREQ called` — ফায়ার করলেই প্রমাণ onRequest চলেছে, baseUrl/path আর আসে না। আগের `[MAKO-BASE] ONREQ baseUrl=... path=...` ফরম্যাট আর নেই।
- **REQ (0x6a7bdc):** আগের মতো `[MAKO-BASE] REQ baseUrl=<...> path=<...>`; নতুন guard-ভ্যালু: `(requestOptions-null)`, `(requestOptions-not-a-pointer)`।
- **BASEURL (0x9e7bc0):** আগের মতো `[MAKO-BASE] BASEURL <value>`; নতুন guard-ভ্যালু: `(null)`, `(not-a-pointer)` (আগের `(not-a-string)` আর নেই)।
- **DOMAIN / DOMAIN-OK / SETBACKUP:** আগের মতো value লাইন; slot/x1 null বা Smi হলে `(null)` / `(not-a-pointer)`।
- **Install লাইন বদলায়নি:** `[MAKO-GATE] 15/15 hooks installed`।

## এক্সপোর্ট পড়ার সিদ্ধান্ত-তালিকা (PROCEED-COLLAPSE লাইনের কাছের [MAKO-BASE] লাইন দেখুন) — আপডেট
- **REQ baseUrl=(empty) + BASEURL `https://api.matchu.app/mako/`** → baseUrl() ঠিক ফেরাচ্ছে, কিন্তু interceptor-এর `baseUrl=()` সেট করছে না (বা সেটের পর মুছে যাচ্ছে) — দোষ interceptor-পথে।
- **REQ baseUrl=(empty) + BASEURL (empty)** → baseUrl() নিজেই খালি ফেরাচ্ছে — domain খালি (তখন DOMAIN / SETBACKUP দেখুন)।
- **REQ baseUrl=`https://api.matchu.app/mako/`** → ওই request-এর baseUrl খালি ছিল না — "No host" এরর অন্য জায়গা থেকে (DIO-ERROR লাইন আবার পড়ুন)।
- **ONREQ একবারও ফায়ার করেনি** → AppInterceptor.onRequest ওই request-এ চলেইনি (Dio call interceptor বাইপাস করেছে)।
- **ONREQ ফায়ার করেছে** → শুধু এইটুকুই প্রমাণ যে onRequest চলেছে — interceptor baseUrl সেট করেছে কিনা, তা ONREQ আর বলতে পারে না (P68-এ decode বাদ)। বিচারক এখন শুধু **REQ + BASEURL**।
- **BASEURL-CALL নেই, কিন্তু ONREQ আছে** → onRequest চলেছে, কিন্তু baseUrl() ডাকা হয়নি (interceptor-এর ভেতরের পথ আলাদা)।
- **DOMAIN / DOMAIN-OK / SETBACKUP একটাও নেই** → প্রমাণ নয়, দুই অর্থ হতে পারে: domain startup-এ (হুক বসার আগে) সেট হয়েছে, অথবা কখনো সেট হয়নি — REQ + BASEURL-ই বিচারক।

## যা প্রমাণিত নয় — সৎভাবে
- **ONREQ-র baseUrl/path এখন এক্সপোর্ট থেকে জানা যাবে না।** কী লাগবে তা NOT_DONE.md-র Patch 68 অংশে লেখা আছে (hook-সময়ে ভুল pointer-এর root cause + Worker A-র প্যারামিটারে decode-র আবার যাচাই)।
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + ফোনে Mako splash পেরিয়ে খোলা (crash ছাড়া) + toast-এর পরপরই নেওয়া fresh Diagnostics এক্সপোর্ট।** Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **toast-এর কোনো ফিক্স নেই — শুধু মাপা + crash-ফিক্স।** baseUrl কোথায় খালি হচ্ছে জানা গেলেই ফিক্সের সিদ্ধান্ত হবে, পরের প্যাচে।

## এই প্যাচ যা স্পষ্ট করে বলে
- এখানে কম্পাইল করা হয়নি — প্রমাণ শুধু পরের সবুজ **extract-triggered** GitHub Actions বিল্ড + ফোনে Mako খুলে splash পেরিয়ে লগইন পর্যন্ত যাওয়া (কোনো crash ছাড়া) + toast-এর পরপরই নেওয়া fresh Diagnostics এক্সপোর্ট, যেখানে PROCEED-COLLAPSE-র কাছে বাকি `[MAKO-BASE]` লাইনগুলো থাকবে।

## Patch 68 টেস্ট করার তালিকা (ফোনে)
1. **সঠিক রানের APK ইনস্টল করতে হবে:** extract-triggered রান সবুজ হলে তার Artifact `CloneLab-debug-apk` ডাউনলোড করে ইনস্টল করবেন (upload-triggered রান পুরোনো কোড বানায় — P46-র শিক্ষা)। Mirror-সমস্যা (আগেরবারের 502-র মতো) হলে "Re-run failed jobs" চাপবেন — কোডের এরর নয়।
2. Mako খুলুন — **splash (লোগো + ঘুরন্ত চাকা) পেরিয়ে লগইন স্ক্রিন আসতে হবে, কোনো crash ছাড়া।** P67-র crash ছিল হুক বসার ~০.৫ সেকেন্ড পর — splash পেরিয়ে গেলেই crash-ফিক্সের প্রথম প্রমাণ। না এলে সঙ্গে সঙ্গে জানাবেন।
3. Live Trace-এ `[MAKO-GATE] libapp.so verified, waiting 10s before installing hooks (Patch 66 startup-delay)` লাইন খুঁজুন, তার ~১০ সেকেন্ড পরে `[MAKO-GATE] 15/15 hooks installed` — দুটোই থাকতে হবে। না থাকলে (যেমন 14/15) failed-এর নামটা জানাবেন।
4. **লগইন চাপার আগে ~১০ সেকেন্ড অপেক্ষা করুন** (launch-এর পর), তারপর Email login (বা Skip) চাপুন যতক্ষণ "Network not stable" toast না আসে — **toast আসার পরপরই** Diagnostics export নিন।
5. Live Trace-এ PROCEED-COLLAPSE লাইনের ঠিক আগের `[MAKO-BASE]` লাইনগুলো পড়ুন — বিশেষ করে `REQ baseUrl=...`, `BASEURL ...`, আর নতুন `[MAKO-BASE] ONREQ called` — উপরের সিদ্ধান্ত-তালিকা দিয়ে মেলান। কোন লাইনগুলো এল আর কোনগুলো এল না, সেটা জানাবেন।

## Patch 67 — Api Dio-র baseUrl খালি কেন: সাতটা নতুন measurement হুক + REQ লাইন (2026-12-04)

## কেন
- **Diagnostics #42/#43-তে toast-এর আসল কারণ নামে চেনা গেছে, কিন্তু কেন — সেটা এখনো অজানা।** লগইন ব্যর্থ হয় `ArgumentError: No host specified in URI user/check_email` / `channels/status` দিয়ে — Dio request-এর URI-তে কোনো host নেই, কারণ Api Dio-র baseUrl CloneLab-এ **খালি**। Request network I/O-তে যাওয়ার আগেই URI বানাতেই ভেঙে যায়। একই রানে api.matchu.app-এর DNS কাজ করে (অন্য component থেকে) — তাই নেটওয়ার্ক নয়, baseUrl-ই সমস্যা।
- **কোন জায়গায় খালি হচ্ছে, তা না জানলে ফিক্স করা যাবে না।** তিনটে সম্ভাবনা: (ক) interceptor (`AppInterceptor.onRequest`) আদৌ চলছে না; (খ) চলছে, কিন্তু `Api.baseUrl()` নিজেই খালি ফেরাচ্ছে (domain সেট হয়নি); (গ) baseUrl() ঠিক ফেরাচ্ছে, কিন্তু interceptor-এর `baseUrl=()` সেট করছে না। এই প্যাচ তিনটেই একসঙ্গে মাপে — কোনো ফিক্স নয়, শুধু মাপা। P66-র ১০ সেকেন্ড delay রাখা হয়েছে।

## প্রমাণ (asm থেকে যাচাই করা — Worker A-র দেওয়া ঠিকানা, এই ধাপে asm ফাইল পড়ে আবার মিলিয়ে নেওয়া)
- **`AppInterceptor.onRequest` entry 0xeb7ebc** (`api.dart`): `SetupParameters`-এ x1=this, x2=RequestOptions, x3=handler; x2 `[fp,-0xc8]`-এ রাখা হয়; 0xeb8588-এ `bl baseUrl()`, 0xeb858c-এ `[fp,-0xc8]` থেকে options আবার লোড, 0xeb859c-এ `bl baseUrl=()`। তাই entry-তে **x2 = RequestOptions**, interceptor baseUrl সেট করার আগের অবস্থা।
- **`Api.baseUrl()` entry 0x9e7b50, ret 0x9e7bc0** (`api.dart`): `"https://api."` + domain (static field 0x1d5c; sentinel খালি থাকলে fallback `"matchu.app"`) + `"/mako/"` — `_interpolate` দিয়ে বানিয়ে x0-তে ফেরায়; `LeaveFrame`-এর পর একটাই return site 0x9e7bc0 (`ret`)। 0x9e7bc4 শুধু stack-overflow stub — ফিরে যায়, কখনো return করে না। তাই ret-এর ঠিক আগের pre-hook-এ **x0 = ফেরত String**।
- **`DomainNameManager.getBackupDomainName()` entry 0xa721a4** (`domainName_manager.dart`): `LoadStaticField(0x1d5c)` → `[fp,-0x10]` (0xa721d0); field_7 (length) `cbz` (0xa721d8) — খালি হলে `_sentPing`-এ যায়, print হয় না; `"Has set domainName:"` 0xa721e8-এ, `[fp,-0x10]` আবার লোড 0xa721f4-এ। দ্বিতীয় জায়গা: static আবার লোড `[fp,-0x10]`-এ (0xa7223c–44), `"Success getBackupDomainName-->"` **0xa72284**-এ, reload 0xa72290-এ। দুই জায়গাতেই `[fp,-0x10]` = domain String।
- **`_setBackupDomainName` entry 0xa727dc**: `SetupParameters`-এ `dynamic _ /* r1 => r2, fp-0x10 */` — **x1 = সেট করতে আসা domain String**।
- **RequestOptions: cid 3789, size 108; baseUrl @0x47, path @0x5b** — দুটোই 32-bit compressed String pointer। **সংশোধন: 0x47, 0x48 নয়** — 0x48 ছিল Field-METADATA অফসেট; প্রতিটা generated instruction +0x47 ব্যবহার করে (`_uri` getter: `ldur w1,[x0,#0x47]`; ctor path রাখে `stur w0,[x8,#0x5b]`-এ)। 0x48 পড়লে shifted/garbage pointer আসত।
- **Api.proceed `Api._dio` ব্যবহার করে, pusle client নয় — যাচাই করা।** `_dio` instance field; `Api._internal` বানায় আর AppInterceptor যোগ করে (0x788530)। pusle client (hardcoded `"https://api.matchu.app/pusle/api/"`) আলাদা Dio, api.dart-এ কখনো আসে না। তাই `/mako/` baseUrl()-ই প্রাসঙ্গিক।

## কী বদলানো হয়েছে (file:line)
- **`Bcore/src/main/cpp/Hook/MakoGateHook.cpp` — Patch 67 যোগ (মোট লাইন 1847 → 2190):**
  - Header কমেন্টে Patch 67 অনুচ্ছেদ (line 144) — সাত ঠিকানা, 0x47-সংশোধন, timing caveat, pusle-নোট।
  - নতুন ঠিকানা constant (line 238–256): `kOnRequestEntry 0xeb7ebc`, `kBaseUrlEntry 0x9e7b50`, `kBaseUrlRet 0x9e7bc0`, `kDomainMgrEntry 0xa721a4`, `kDomainHasSetSite 0xa721e8`, `kDomainSuccessSite 0xa72284`, `kSetBackupEntry 0xa727dc`।
  - `kCidRequestOptions = 3789` (line 282); `kReqBaseUrlOff = 0x47`, `kReqPathOff = 0x5b` (line 323–334, 0x48-ভুলের ব্যাখ্যাসহ)।
  - নতুন helper `formatReqField` + `decodeRequestOptions` (line 1543–1578): field-কে `(empty)` / `(null)` / `(undecoded)` হিসেবে ছাপে; object-এর cid 3789 না মিললে `(requestOptions-cid=<n>)` ছাপে — ভুল register কখনো ভুল baseUrl ছাপবে না।
  - `doDioCtor` extension (line 1594): আগের DIO-CTOR লাইনের পরেই x3 (RequestOptions) থেকে EFFECTIVE baseUrl + path পড়ে `Mako.Gate.BASE-REQ` লাইন ছাপে। P64/P65 ডিকোডিং ছোঁয়া হয়নি।
  - সাতটা নতুন hook body + wrapper (line 1629–1854): `doOnRequest` (x2), `doBaseUrlCall` (called-মার্কার), `doBaseUrlRet` (ret-এ x0), `doDomainMgr` (called-মার্কার), `decodeDomainSlot` + `doDomainSite` (`[fp,-0x10]` পড়ে, x29=FP), `doSetBackup` (x1)।
  - `kSites[]`-এ ৭টা নতুন entry (line 1994) — মোট ৮ + ৭ = **১৫**। count literal ৮ → ১৫ ছয় জায়গায় (line 2022–2037: `if (okCount == 15)`, `"15/15 hooks installed"`, HookHealth reason `"15/15 intercepts installed"`, দুই ALOGD, partial শাখার `/15`)। watcherMain-এর কমেন্টেও 15/15।
  - **সব লাইন null sampleKey (প্রতিটা call লগ হয়):** onRequest / baseUrl() প্রতি Api request-এ একবার, domain হুক প্রতি process-এ কয়েকবার — ৫০০-লাইনের Mako cap ভরবে না; 1/sec sampling করলে ঠিক লগইন attempt-টাই fold হয়ে হারিয়ে যেতে পারত। AppInterceptor শুধু Api._dio-তেই আছে, তাই onRequest শুধু Api request-এই ফায়ার করে।
  - **P66-র ১০ সেকেন্ড delay, 5000-লাইনের cap, BuildID/snapshot যাচাই, ৮টা পুরোনো হুক — হুবহু আগের মতো।** শুধু count 15 হয়েছে আর P64-র DIO-CTOR-এ REQ লাইন যোগ হয়েছে।
- **`Bcore/src/main/cpp/Hook/MakoGateHook.h` — শুধু ডক:** Patch 67 অনুচ্ছেদ (line 65), "8 proven addresses" → "15 proven addresses", "How to read the log"-এ Patch 67 decision গাইড (line 97)। নতুন declaration নেই।
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/LiveTrace.java` — HEADER-এ নতুন লাইন:** line 124-এ `# Mako.Gate.BASE-* (Patch 67...)` concatenation — সাত লাইনের মানে + timing caveat + `(empty)` / `(null)` / `(undecoded)`-এর মানে। আর line 123-এর P66 বাক্যে `"8/8 hooks installed"` → `"15/15 hooks installed"` (এখন install লাইন 15/15 ছাপে)। Java logic ছোঁয়া হয়নি।

## নতুন লগ লাইন (ফরম্যাট + উদাহরণ)
- **REQ (0x6a7bdc, DIO-CTOR-এর পরেই):** `[MAKO-BASE] REQ baseUrl=<...> path=<...>` — failing request-এর EFFECTIVE baseUrl (interceptor চলার পরের অবস্থা)। উদাহরণ (খালি হলে): `[MAKO-BASE] REQ baseUrl=(empty) path=user/check_email`। cid না মিললে: `[MAKO-BASE] REQ (requestOptions-cid=172)`।
- **ONREQ (0xeb7ebc):** `[MAKO-BASE] ONREQ baseUrl=<...> path=<...>` — interceptor-এর entry-তে, baseUrl সেট করার আগের অবস্থা। ফায়ার করলেই প্রমাণ onRequest চলেছে। উদাহরণ: `[MAKO-BASE] ONREQ baseUrl=(empty) path=user/check_email`।
- **BASEURL-CALL (0x9e7b50):** `[MAKO-BASE] BASEURL-CALL` — interceptor baseUrl() ডেকেছে, এইটুকুই।
- **BASEURL (0x9e7bc0, ret):** `[MAKO-BASE] BASEURL <value>` — baseUrl() যা ফেরাল। উদাহরণ (ঠিক থাকলে): `[MAKO-BASE] BASEURL https://api.matchu.app/mako/`; খালি হলে: `[MAKO-BASE] BASEURL (empty)`।
- **DOMAIN-MGR (0xa721a4):** `[MAKO-BASE] DOMAIN-MGR getBackupDomainName called`।
- **DOMAIN (0xa721e8):** `[MAKO-BASE] DOMAIN <value>` — যেমন `[MAKO-BASE] DOMAIN matchu.app`। শুধু domain non-empty হলেই ফায়ার করে।
- **DOMAIN-OK (0xa72284):** `[MAKO-BASE] DOMAIN-OK <value>` — `_sentPing`-এর পর domain এখনো non-empty।
- **SETBACKUP (0xa727dc):** `[MAKO-BASE] SETBACKUP <value>` — যেমন `[MAKO-BASE] SETBACKUP matchu.app`। প্রতিটা set-চেষ্টা ধরে, store skip হলেও।
- **Install লাইন বদলেছে:** `[MAKO-GATE] 15/15 hooks installed` (আগে 8/8)। Hook Health-এ `mako.Gate.hooks` OK, reason `"15/15 intercepts installed"`।

## এক্সপোর্ট পড়ার সিদ্ধান্ত-তালিকা (PROCEED-COLLAPSE লাইনের কাছের [MAKO-BASE] লাইন দেখুন)
- **REQ baseUrl=(empty) + BASEURL `https://api.matchu.app/mako/`** → baseUrl() ঠিক ফেরাচ্ছে, কিন্তু interceptor-এর `baseUrl=()` সেট করছে না (বা সেটের পর মুছে যাচ্ছে) — দোষ interceptor-পথে।
- **REQ baseUrl=(empty) + BASEURL (empty)** → baseUrl() নিজেই খালি ফেরাচ্ছে — domain খালি (তখন DOMAIN / SETBACKUP দেখুন)।
- **REQ baseUrl=`https://api.matchu.app/mako/`** → ওই request-এর baseUrl খালি ছিল না — "No host" এরর অন্য জায়গা থেকে (DIO-ERROR লাইন আবার পড়ুন)।
- **ONREQ একবারও ফায়ার করেনি** → AppInterceptor.onRequest ওই request-এ চলেইনি (Dio call interceptor বাইপাস করেছে)।
- **BASEURL-CALL নেই, কিন্তু ONREQ আছে** → onRequest চলেছে, কিন্তু baseUrl() ডাকা হয়নি (interceptor-এর ভেতরের পথ আলাদা)।
- **DOMAIN / DOMAIN-OK / SETBACKUP একটাও নেই** → প্রমাণ নয়, দুই অর্থ হতে পারে: domain startup-এ (হুক বসার আগে) সেট হয়েছে, অথবা কখনো সেট হয়নি — REQ + BASEURL-ই বিচারক।

## যা প্রমাণিত নয় — সৎভাবে
- **Timing caveat (সবচেয়ে গুরুত্বপূর্ণ):** DomainNameManager সম্ভবত অ্যাপ startup-এই domain সেট করে — হুক বসার (১০ সেকেন্ড delay) আগেই। তাই DOMAIN / DOMAIN-OK / SETBACKUP লাইন না থাকলে "domain কখনো সেট হয়নি" প্রমাণ হয় না। বিচারক শুধু REQ + BASEURL + ONREQ।
- **x3 = RequestOptions — Frida script-এ যাচাই হয়নি (ওর কোনো DioException-ctor হুক ছিল না)।** তবে cid-চেকই যাচাই: register ভুল হলে `(requestOptions-cid=<n>)` ছাপবে, ভুল baseUrl নয়। ফোন-রানে REQ লাইনে cid 3789 দেখা গেলেই দাবি প্রমাণিত।
- **ret-site হুক (0x9e7bc0) নিরাপদ ধরে নেওয়া হয়েছে, ফোন-প্রমাণ নেই।** যুক্তি: `ret` একটাই 4-byte instruction, throw-site precedent-এ mid-function হুক কাজ করে, ShadowHook island mode-এ atomic store করে। ফোনে BASEURL লাইন না এলে (বা crash হলে) এই হুকই প্রথম সন্দেহভাজন — তখন NOT_DONE-এ লেখা বিকল্প (REQ + ONREQ-ই যথেষ্ট) ব্যবহার হবে।
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + toast-এর পরপরই নেওয়া fresh Diagnostics এক্সপোর্ট।** Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **toast-এর কোনো ফিক্স নেই — শুধু মাপা।** কোন জায়গায় baseUrl খালি হচ্ছে জানা গেলেই ফিক্সের সিদ্ধান্ত হবে, পরের প্যাচে।

## এই প্যাচ যা স্পষ্ট করে বলে
- এখানে কম্পাইল করা হয়নি — প্রমাণ শুধু পরের সবুজ **extract-triggered** GitHub Actions বিল্ড + ফোনে Mako খুলে লগইন পর্যন্ত যাওয়া + toast-এর পরপরই নেওয়া fresh Diagnostics এক্সপোর্ট, যেখানে PROCEED-COLLAPSE-র কাছে `[MAKO-BASE]` লাইনগুলো থাকবে।

## Patch 67 টেস্ট করার তালিকা (ফোনে)
1. **সঠিক রানের APK ইনস্টল করতে হবে:** extract-triggered রান সবুজ হলে তার Artifact `CloneLab-debug-apk` ডাউনলোড করে ইনস্টল করবেন (upload-triggered রান পুরোনো কোড বানায় — P46-র শিক্ষা)। Mirror-সমস্যা (আগেরবারের 502-র মতো) হলে "Re-run failed jobs" চাপবেন — কোডের এরর নয়।
2. Mako খুলুন — **splash (লোগো + ঘুরন্ত চাকা) পেরিয়ে লগইন স্ক্রিন আসতে হবে।** না এলে সঙ্গে সঙ্গে জানাবেন।
3. Live Trace-এ `[MAKO-GATE] libapp.so verified, waiting 10s before installing hooks (Patch 66 startup-delay)` লাইন খুঁজুন, তার ~১০ সেকেন্ড পরে `[MAKO-GATE] 15/15 hooks installed` — দুটোই থাকতে হবে। না থাকলে (যেমন 14/15) failed-এর নামটা জানাবেন।
4. **লগইন চাপার আগে ~১০ সেকেন্ড অপেক্ষা করুন** (launch-এর পর), তারপর Email login (বা Skip) চাপুন যতক্ষণ "Network not stable" toast না আসে — **toast আসার পরপরই** Diagnostics export নিন।
5. Live Trace-এ PROCEED-COLLAPSE লাইনের ঠিক আগের `[MAKO-BASE]` লাইনগুলো পড়ুন — বিশেষ করে `REQ baseUrl=...` আর `BASEURL ...` — উপরের সিদ্ধান্ত-তালিকা দিয়ে মেলান। কোন লাইনগুলো এল আর কোনগুলো এল না, সেটা জানাবেন।
6. Hook Health-এ `mako.Gate.hooks` OK হতে হবে ("15/15 intercepts installed")।

## Patch 66 — P63-র splash-আটকানো ফিক্স: hook বসানো ১০ সেকেন্ড পিছিয়ে দেওয়া + P65-র ডিকোডিং রাখা (2026-12-04)

## কেন
- **P62-তে Mako খোলে, P63-তে splash-এ আটকায়, P64-তেও আটকায় — ব্যবহারকারী নিজে bisect করে প্রমাণ করেছেন।** P62 দিয়ে লগইন পর্যন্ত যাওয়া যায়; P63 বসালে Mako splash-এ (লোগো + ঘুরন্ত চাকা) আটকে থাকে, বেশ কিছুক্ষণ পরে ক্র্যাশ করে পুরো CloneLab থেকে বের করে দেয়। P64-তেও একই আটকানো (P64-র ভেতরে P63-র watcher আছে)। আবার Diagnostics #40-তে P63 দিয়েই Mako ৫ বার খুলেছিল — তাই আটকানোটা **intermittent**, প্রতিবার নয়; দুটো ফোনেই হয়।
- **P62 → P63-এ মাত্র ৬টা ফাইল বদলেছে (zip থেকে যাচাই করা):** watcher-র poll লুপ `dlopen(RTLD_NOLOAD)` → `xdl_open(XDL_DEFAULT)` আর তিনটে log cap ২০০০/৫০০ → ৫০০০। আর কিছু না। তাই ভাঙাটা এই দুটোর একটার ভেতরেই।
- **P65 এখনো ইনস্টল করা যাবে না** — ওর ভেতরে P63-র watcher আছে, তাই P65-ও splash আটকাবে। Patch 66 P65-র ওপরেই বানানো (cumulative), যাতে toast-এর diagnosis (ArgumentError @24 ডিকোড) ফিক্স প্যাচে হারিয়ে না যায়।

## প্রমাণ (code analysis — ফোন-প্রমাণ নয়)
- **ছেঁড়া-instruction race DISPROVED (ভুল প্রমাণিত)।** ShadowHook-এর patch একটাই atomic ৪-byte store (island mode, `sh_util.c`-তে `__atomic_store_n` SEQ_CST) — Dart thread যেই instruction-ই চালাক না কেন, হয় পুরোনোটা পাবে নয় নতুন branch-টা পাবে, দুটোই বৈধ ৪-byte instruction; আধা-লেখা instruction চালানোর কোনো জানালা নেই, আর ShadowHook কোথাও thread suspend করে না। তাই "hook বসানোর সময় Dart thread ফাংশনটা চালাচ্ছিল বলে ভেঙেছে" — এই mechanism ভুল।
- **যা বাকি থাকে — install-এর TIMING।** P63-ই প্রথম বিল্ড যেখানে hook আসলে বসে (P62-তে dlopen কখনো libapp.so খুঁজে পেত না, তাই hook বসতই না — #39-এ প্রমাণিত)। watcher libapp.so দেখা মাত্রই, কোনো অপেক্ষা ছাড়া, `installHooks` ডাকে — ঠিক সেই মুহূর্তে Flutter engine Dart isolate চালু করছে আর Dart thread startup config fetch-এর `Api.proceed` চালাতে শুরু করেছে। আর hook বসার পর Dart thread-এ একদম নতুন কাজ চলে — JNI `AttachCurrentThread` + `LiveTrace.recordSampled` + প্রতি লাইনে ফাইল open/write/close — যা P62-তে কখনো চলেনি। ঠিক কোন জায়গায় আটকায়, তা কোড থেকে প্রমাণ করা যায়নি — সেটা ফোনের প্রমাণেই বোঝা যাবে।
- **xdl poll আর log cap — দুটোই বাতিল।** `xdl_open(XDL_DEFAULT)` শুধু খোঁজে, force-load করে না (`xdl.c:562-570` → `xdl_find` → `dl_iterate_phdr`); ৫০০ ms-এ একবার poll loader lock মাইক্রোসেকেন্ড ধরে, মেইন thread-কে মিনিটের পর মিনিট আটকাতে পারে না। Cap-গুলো O(1) ring append / counter gate / export-সময়ে read — কতটুকু রাখা হবে বদলায়, প্রতি লাইনের খরচ বদলায় না।
- **১০ সেকেন্ড কেন:** startup config fetch libapp.so আসার প্রথম ~১-২ সেকেন্ডে চলে, ব্যবহারকারী লগইন স্ক্রিনে পৌঁছায় process শুরুর ~২-৫ সেকেন্ডে — তাই ১০ সেকেন্ড cold start-এর margin-সহ নিরাপদে startup-এর পরে। সৎ trade-off: launch-এর প্রথম ১০ সেকেন্ডের ভেতরে লগইন চাপলে ওই attempt-টা gate hook-এ ধরা পড়বে না (hook তখনো বসেনি) — splash পেরিয়ে গেলে আবার লগইন চাপতে হবে, অথবা launch-এর ~১০ সেকেন্ড পরে চাপতে হবে।

## কী বদলানো হয়েছে (file:line)
- **`Bcore/src/main/cpp/Hook/MakoGateHook.cpp` — শুধু Patch 66 যোগ:**
  - নতুন constant `kInstallDelayMs = 10000` (watcher const-দের পাশে) — কেন ১০ সেকেন্ড, trade-off, আর bisect-হিসেবে কাজ — সব কমেন্টে লেখা।
  - `watcherMain`-এ build verify-র পর, `installHooks(base)`-এর আগে: `[MAKO-GATE] libapp.so verified, waiting 10s before installing hooks (Patch 66 startup-delay)` লাইন লগ করে `std::this_thread::sleep_for(10s)` — শুধু watcher thread ঘুমায়, অ্যাপের thread কখনো ব্লক হয় না। তারপর `installHooks(base)` আগের মতোই — ওর `8/8 hooks installed` লাইনই আসল install-এর সময় লেখে; দুই লাইনের মাঝের ব্যবধানই delay-র প্রমাণ।
  - Header কমেন্টে Patch 66 অনুচ্ছেদ + `watcherMain`-এর কমেন্টে delay-র কথা। xdl watcher রাখা হয়েছে (dlopen-এ ফেরা হয়নি — তাহলে hook কখনো বসত না), ৫০০০-লাইনের cap রাখা হয়েছে, ৮টা হুক / ঠিকানা / BuildID যাচাই — হুবহু আগের মতো।
  - **P65-র ডিকোডিং অপরিবর্তিত:** ArgumentError message @24 + classifier, cid-172 null ফিক্স (Dio message `-`), Tls @12, ১৩২-এন্ট্রির generated cid→name table — কিছুই ছোঁয়া হয়নি।
- **`Bcore/src/main/cpp/Hook/MakoGateHook.h` — শুধু ডক:** Patch 66 অনুচ্ছেদ (delay কেন, কী প্রমাণিত/অপ্রমাণিত, ১০ সেকেন্ডের ভেতরে লগইন চাপলে ধরা পড়বে না)। নতুন declaration নেই।
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/LiveTrace.java` — HEADER-এ এক বাক্য বাড়ানো:** আগের P64/P65 লাইনেই Patch 66 বাক্য যোগ (১০ সেকেন্ড delay, log লাইন, ১০ সেকেন্ডের ভেতরে লগইন ধরা পড়বে না)। অন্য কিছু ছোঁয়া হয়নি।

## নতুন লগ লাইন (ফরম্যাট + উদাহরণ)
- **Delay লাইন (0x65a2e0/0x6a7bdc হুক বসার আগে):** `[MAKO-GATE] libapp.so verified, waiting 10s before installing hooks (Patch 66 startup-delay)` — তারপর ~১০ সেকেন্ড ব্যবধানে `[MAKO-GATE] 8/8 hooks installed`। export-এ এই দুই লাইনের মাঝের সময়ই delay-র প্রমাণ।
- **DIO-ERROR (0x65a2e0, আগের মতোই — P65):** `[MAKO-GATE] DIO-ERROR type=DioException unknown(7) msg=- error=ArgumentError: <message text decoded from @24>` — toast-এর পরপরই নেওয়া export-এ PROCEED-COLLAPSE-র কাছে থাকবে।

## যা প্রমাণিত নয় — সৎভাবে
- **আটকানোর আসল mechanism এখনো অপ্রমাণিত।** torn-instruction race ভুল প্রমাণিত হয়েছে; install-timing-ই বাকি থাকা সন্দেহভাজন, কিন্তু Dart thread-এর JNI + file I/O কাজটাই যে আটকায়, তার ফোন-প্রমাণ নেই। **Delay-টা একই সঙ্গে bisect:** P66-তেও splash আটকালে install-timing তত্ত্ব ভুল — তখন callback-গুলোই সন্দেহভাজন (পরের ধাপ: আটকানোর সময়/পরে নেওয়া Diagnostics export — Mako লাইন আছে কিনা, install লাইন এসেছে কিনা)। Splash পেরিয়ে গিয়ে লগইন diagnostics এলে startup-window-ই কারণ ছিল।
- **Lifecycle-gated install (প্রথম frame / Activity resume-র পর হুক) করা হয়নি।** ধারণায় ভালো (অনুমানের সংখ্যার বদলে আসল "startup শেষ" সংকেত), কিন্তু `BActivityThread`-এ প্রমাণযোগ্য resume-callback জায়গা পাওয়া যায়নি — তাই অনুমান করে বসানো হয়নি; fixed delay-ই কোড থেকে প্রমাণযোগ্য সবচেয়ে ছোট বদল।

## এই প্যাচ যা স্পষ্ট করে বলে
- এখানে কম্পাইল করা হয়নি — প্রমাণ শুধু পরের সবুজ **extract-triggered** GitHub Actions বিল্ড + ফোনে Mako খুলে লগইন পর্যন্ত যাওয়া + toast-এর পরপরই নেওয়া fresh Diagnostics এক্সপোর্ট।

## Patch 66 টেস্ট করার তালিকা (ফোনে)
1. **সঠিক রানের APK ইনস্টল করতে হবে:** extract-triggered রান সবুজ হলে তার Artifact `CloneLab-debug-apk` ডাউনলোড করে ইনস্টল করবেন (upload-triggered রান পুরোনো কোড বানায় — P46-র শিক্ষা)। Mirror-সমস্যা (আগেরবারের 502-র মতো) হলে "Re-run failed jobs" চাপবেন — কোডের এরর নয়।
2. Mako খুলুন — **splash (লোগো + ঘুরন্ত চাকা) পেরিয়ে লগইন স্ক্রিন আসতে হবে।** না এলে (আবার আটকালে) সঙ্গে সঙ্গে জানাবেন — তখন install-timing তত্ত্ব ভুল, আর ক্র্যাশের ঠিক পরের Diagnostics export লাগবে।
3. Live Trace-এ `[MAKO-GATE] libapp.so verified, waiting 10s before installing hooks (Patch 66 startup-delay)` লাইন খুঁজুন, তার ~১০ সেকেন্ড পরে `[MAKO-GATE] 8/8 hooks installed` — দুটোই থাকতে হবে।
4. **লগইন চাপার আগে ~১০ সেকেন্ড অপেক্ষা করুন** (launch-এর পর), তারপর Email login (বা Skip) চাপুন যতক্ষণ "Network not stable" toast না আসে — **toast আসার পরপরই** Diagnostics export নিন।
5. Live Trace-এ `[MAKO-GATE] DIO-ERROR` লাইন খুঁজুন — `msg=- error=ArgumentError: ...` অংশটাই আসল কারণ — message-এ কোন argument invalid, সেটা পড়ুন।
6. Hook Health-এ `mako.Gate.hooks` OK হতে হবে ("8/8 intercepts installed")।

## Patch 65 — ArgumentError-র message ডিকোড করা + null-message বাগ সারানো (2026-12-04)

## কেন
- **Diagnostics #41-তে আসল এররটা নামে চেনা গেছে, কিন্তু message-টা এখনো অদেখা।** DIO-ERROR লাইন দেখিয়েছে `msg=(message-undecoded) error=cid=6688 (message-undecoded)` — underlying error Dart `ArgumentError` (cid 6688), কিন্তু কোন argument invalid (যেমন `contentType`?) তা জানা যায় না, কারণ message-টা ডিকোডই হয়নি।
- **টাস্কের candidate অফসেট @12 ভুল ছিল।** Analysis-এ অ্যাপের নিজের asm + Dart 3.13.4 SDK source + size-অঙ্ক দিয়ে প্রমাণ হয়েছে: `ArgumentError.message` আসলে **@24**-এ, @12-এ নয়।
- **Dio message-টাও `(message-undecoded)` ছাপছিল — অফসেট ঠিক থাকা সত্ত্বেও।** কারণ আলাদা: Dart VM pointer field-কে 0 দিয়ে নয়, Null OBJECT (cid 172) দিয়ে init করে — P64-র decoder শুধু 0-কে null ধরত, তাই null message String-cid চেকে ফেল করে `(message-undecoded)` হতো।

## প্রমাণ (analysis worker যাচাই করেছে — এই প্যাচে নতুন করে asm পড়া হয়নি)
- **ArgumentError layout — size 28 = 8-byte header + ৫টা 4-byte slot:** SDK `errors.dart`-এ `ArgumentError` ঘোষণা করে, ক্রমে: `_hasValue` (Bool), `invalidValue` (dynamic), `name` (String?), `message` (dynamic — `String?` নয়); superclass `Error`-এর নিজের কোনো field নেই, কিন্তু VM patch একটা field যোগ করে: `_stackTrace` (StackTrace?)। Layout-নিয়ম (superclass আগে, তারপর ঘোষণার ক্রম; প্রথম field real+8): `_stackTrace` @8, `_hasValue` @12, `invalidValue` @16, `name` @20, `message` @24। Class table-ও মেলে: ArgumentError cid 6688, size 28।
- **নির্ণায়ক asm প্রমাণ:** অ্যাপের নিজের `ArgumentError` construction `blutter-out/asm/dio/src/options.dart`-এ `0x6b7b0c` (`AllocateArgumentErrorStub`, size 0x1c=28; tagged pointer x1 = real+1, তাই `stur [x1,#N]` পড়ে real+N+1-এ): `stur w0,[x1,#0xb]` → real+12 = `true` (`_hasValue`); `stur w0,[x1,#0xf]` → real+16 = offending value (`invalidValue`); `stur w0,[x1,#0x13]` → real+20 = `"contentType"` (`name`); `stur w0,[x1,#0x17]` → real+24 = `"Unable to set different values for \`contentType\` and the content-type header."` (`message`)।
- **Calibration:** একই layout-নিয়ম P64-র প্রমাণিত অফসেটগুলো হুবহু ফেরায় (DioException type @16 / error @20 / message @28; SocketException message @8)।
- **Null-message-র কারণ:** `assureDioException` (`dio_mixin.dart`, 0x6a8740) non-Dio error-কে const args `List(5) [0, 0x3, 0, 0x3, null]` দিয়ে wrap করে — কোনো string নেই — তাই কনস্ট্রাক্টরের `"message"` নামের named-arg lookup খুঁজে পায় না, field_1b-তে NULL বসে। অর্থাৎ লগইনের DioException-এর message আসলেই null, আর ফিক্সের পর সেটা `msg=-` ছাপবে।
- **Mint/Double/Bool value অফসেট:** class table-ই দেয় — cid 61 (int), 62 (double), 63 (bool) তিনটেরই `valOffset:8`।

## কী বদলানো হয়েছে (file:line)
- **`Bcore/src/main/cpp/Hook/MakoGateHook.cpp` — শুধু Patch 65 যোগ:**
  - নতুন cid: ArgumentError 6688, Mint 61, Double 62, Bool 63; নতুন অফসেট: `kArgErrMsgOff = 24` (ArgumentError.message), `kTlsMsgOff = 12` (TlsException-family message)।
  - নতুন decoder `decodeArgumentErrorMessage(real, heapBase)` — message field `dynamic` বলে runtime-এ classify করে, String ধরে নেয় না: field পড়া না গেলে `(message-unreadable)`; 0 হলে `(message-null)`; Smi (bit 0 clear) হলে ডিকোড করা integer (`value >> 1`); cid 172 (Null) হলে `(message-null)`; cid 94/95 হলে আগের `decodeDartString` (ফেল হলে `(message-undecoded)`); cid 61 (Mint) হলে raw int64 @+8; cid 62 (Double) হলে double @+8; cid 63 (Bool) হলে bool byte @+8 (`true`/`false`); অন্য cid হলে `(message-not-a-string: <ClassName>)` (নাম generated table থেকে, না থাকলে `cid=NNNN`)। ভুল মান কখনো ছাপে না।
  - **Null-message ফিক্স (§3):** `decodeFieldString`-এ field value decompress করার পর cid পড়া হয় — cid 172 হলে `isNull = true` (আগে শুধু `compressed == 0`-কে null ধরা হতো, সেটা আসল null field-এ কখনো মেলে না; `== 0` চেক belt-and-braces হিসেবে রয়ে গেছে)। একই ফিক্স `decodeApiException`-এর message branch-এও (`peekCid`-এর forward declaration যোগ হয়েছে, কারণ সেটা ফাইলে পরে define করা)। `decodeDartString`-এ নতুন String cid যোগ করা হয়নি (Dart 3.13.4-এ String cid শুধু 94/95-ই), Dio message অফসেট @28 বদলানো হয়নি (প্রমাণিত সঠিক)।
  - **Generated static cid→name table (§4):** `underlyingErrorName()`-এর hardcoded ৬-cid switch-এর জায়গায় `kCidNames[]` (১৩২ এন্ট্রি) + `classNameForCid()` lookup। Table-টা script দিয়ে বানানো (হাতে টাইপ নয়): `mako-login-hook.js`-এর full-form `{id,name,fbitmap,sid,size,argOffset}` এন্ট্রি ৬৪৪৫টা থেকে নাম `Error`/`Exception` দিয়ে শেষ হওয়াগুলো — ১৩২টা, cid-ক্রমে, cid-দিয়ে dedup (প্রথমটা জেতে); একই নামের আলাদা cid আলাদা এন্ট্রি (যেমন `ApiException` cids 431 আর 603)। অজানা cid আগের মতোই `cid=NNNN` (কখনো অনুমান নয়)। Dynamic Thread → IsolateGroup → class-table route করা হয়নি — chain-এর প্রতিটা numeric offset VM source-এ শুধু `OFFSET_OF(...)` হিসেবে আছে, সংখ্যা হিসেবে কোথাও নেই, আর `ClassTable` একটা `std::tuple` যার layout source নিজেই unstable বলে — তাই ওই chain-এর কোনো offset অনুমান করা যায়নি; কোড-কমেন্টে এটা লেখা আছে।
  - **Message-offset dispatch (§5) `describeUnderlyingError`-এ:** @8 default (SocketException প্রমাণিত, OSError, _ClientSocketException — শেষটা best guess, **UNPROVEN**, size 20 / sid 1642; @8-এর মান String না হলে `(message-undecoded)`); @12 TlsException family (TlsException, HandshakeException, CertificateException — `type` @8, `message` @12, SDK declaration order; **P64-র @8 এখানে ভুল ছিল** — সেটা যেমন `HandshakeException: HandshakeException` ছাপত); @24 ArgumentError (উপরের classifier দিয়ে)। OSError errorCode @12 আগের মতোই।
  - আগের ৮টা হুক, watcher, BuildID/snapshot যাচাই, log cap (৫০০/process), DIO-ERROR / DIO-CTOR লাইন-ফরম্যাট, PROCEED-COLLAPSE লাইন — হুবহু আগের মতো। নতুন হুক নেই, নতুন ঠিকানা নেই, আচরণে কোনো বদল নেই — শুধু আজ `(message-undecoded)` / `cid=NNNN` ছাপা মানগুলো ভরে।
- **`Bcore/src/main/cpp/Hook/MakoGateHook.h` — শুধু ডক:** Patch 65 অনুচ্ছেদ (ArgumentError @24 + classifier, null-message ফিক্স, Tls @12 সংশোধন, generated table)। নতুন declaration নেই।
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/LiveTrace.java` — HEADER-এ এক লাইন বাড়ানো:** আগের P64 লাইনেই Patch 65 বাক্য যোগ (ArgumentError @24 + classification, null হলে Dio message `-`, Tls @12, ১৩২-এন্ট্রির generated table)। অন্য কিছু ছোঁয়া হয়নি।

## নতুন লগ লাইন (ফরম্যাট + উদাহরণ)
- **DIO-ERROR (0x65a2e0):** `[MAKO-GATE] DIO-ERROR type=DioException unknown(7) msg=- error=ArgumentError: <message text decoded from @24>` — `msg=-` কারণ Dio message null (assureDioException কোনো message দেয় না); `error=`-এর পরের টেক্সটটাই আসল invalid argument-এর বর্ণনা (যেমন contentType-সংক্রান্ত বার্তা)। ArgumentError message String না হলে §(2) অনুযায়ী, যেমন `error=ArgumentError: 42` (Smi/Mint) বা `error=ArgumentError (message-not-a-string: <ClassName>)`। `type=… unknown(7)` অংশ বদলায়নি।
- **DIO-CTOR (0x6a7bdc):** `[MAKO-GATE] DIO-CTOR error=ArgumentError: <same message text>` — একই decoder, collapse-র ঠিক আগের DIO-CTOR-ই প্রাসঙ্গিক (আগের নিয়ম)।
- **TlsException-family সংশোধন:** আগে `error=HandshakeException: HandshakeException` ছাপত (message @8-এ আসলে `type` field-টা পড়া হতো); এখন আসল message @12 থেকে পড়ে, যেমন `error=HandshakeException: Connection terminated during handshake`।
- **পড়ার নিয়ম:** DIO-ERROR-এ `error=ArgumentError: ...` থাকলে message-টাই বলে দেবে কোন argument invalid — সেটাই মোড ১-এর আসল কারণ (যেমন profile-fake করা কোনো মান header-এ গিয়ে Dio-র validation-এ ধরা পড়লে, message-এ তার নাম থাকবে)।

## যা ডিকোড করা যায়নি / coverage gap — সৎভাবে
- **Dynamic class-name route করা হয়নি — ইচ্ছা করেই।** Thread (x26) আর `Class.name_` @ real+8 প্রমাণিত, কিন্তু Thread → IsolateGroup → class-table array → Class chain-এর প্রতিটা offset VM source-এ শুধু `OFFSET_OF(...)` — সংখ্যা কোথাও নেই; `ClassTable` `std::tuple`, layout unstable বলে source নিজেই জানায়। তাই static generated table-ই fallback — snapshot-নির্দিষ্ট, libapp.so বদলালে REGENERATE করতে হবে (কোড-কমেন্টে লেখা)।
- **_ClientSocketException message @8 best guess — UNPROVEN।** size 20 আর sid 1642 ছাড়া আর কোনো প্রমাণ নেই; String-cid চেক ফেল হলে `(message-undecoded)` ছাপবে, ভুল মান নয়।
- **ArgumentError message-এর আসল টেক্সট ফোন-রান ছাড়া অজানা।** এই প্যাচ শুধু decoder বানায়; কোন argument invalid, তা toast-এর পরপরই নেওয়া Diagnostics-ই বলবে।

## এই প্যাচ যা স্পষ্ট করে বলে
- এখানে কম্পাইল করা হয়নি — প্রমাণ শুধু পরের সবুজ **extract-triggered** GitHub Actions বিল্ড + toast-এর পরপরই নেওয়া fresh Diagnostics এক্সপোর্ট।

## Patch 65 টেস্ট করার তালিকা (ফোনে — toast-এর পরপরই নেওয়া Diagnostics)
1. **সঠিক রানের APK ইনস্টল করতে হবে:** extract-triggered রান সবুজ হলে তার Artifact `CloneLab-debug-apk` ডাউনলোড করে ইনস্টল করবেন (upload-triggered রান পুরোনো কোড বানায় — P46-র শিক্ষা)। Mirror-সমস্যা (আগেরবারের 502-র মতো) হলে "Re-run failed jobs" চাপবেন — কোডের এরর নয়।
2. Live Trace চালু করে Machat খুলুন। Email login (বা Skip) চাপুন যতক্ষণ "Network not stable" toast না আসে — **toast আসার পরপরই** Diagnostics export নিন।
3. Live Trace-এ `[MAKO-GATE] DIO-ERROR` লাইন খুঁজুন — PROCEED-COLLAPSE লাইনের ঠিক আগে/কাছে থাকবে। `msg=- error=ArgumentError: ...` অংশটাই আসল কারণ — message-এ কোন argument invalid, সেটা পড়ুন (যেমন `contentType` সংক্রান্ত বার্তা হলে header-মানটাই সন্দেহভাজন)।
4. `DIO-CTOR` লাইনও দেখুন — collapse-র ঠিক আগেরটা DIO-ERROR-র সঙ্গে মিলছে কিনা। TlsException-family হলে message-টা এখন আসল বার্তা কিনা দেখুন (আগের `HandshakeException: HandshakeException` ভুল আর থাকার কথা নয়)।
5. Hook Health-এ `mako.Gate.hooks` OK হতে হবে ("8/8 intercepts installed")।

## Patch 64 — proceed-র catch-all যে আসল Dio exception গিলে ফেলে, সেটাই লগ করা (2026-12-04)

## কেন
- **মোড ১ প্রমাণিত, কিন্তু আসল এররটা এখনো অদেখা।** Diagnostics #40 প্রমাণ করেছে Dio post() নিজেই throw করে (PROCEED-COLLAPSE ৪ বার, GATE-1 / BUSINESS-STATUS / CATCH-ALL শূন্য) — কিন্তু কোন এরর (TLS? timeout? connection refused?) তা জানা যায় না, কারণ proceed-র catch-all আসল exception-টা ফেলে দিয়ে ApiException(-1, toast) বানায়।
- **CA-ফাইল তত্ত্ব মৃত।** Termux-এ যাচাই হয়েছে: Dart যে তিনটে CA hash খুঁজেছিল (ad40cdd9, 8eca108a, 7094ad99) — একটাও হোস্ট ফোনে নেই, অথচ হোস্টে লগইন চলে। তাই clone-এর ENOENT হোস্টের বাস্তবতাই — CA store অদৃশ্য নয়।
- **0x65a324 হুক দিয়ে আসল exception পড়া যায় না।** Blutter asm প্রমাণ করেছে: catch ব্লক exception-টা কোথাও সেভ করে না; 0x65a324-এ পৌঁছানোর আগেই x0 শুধু নতুন ApiException। তাই আসলটা ধরতে catch-handler-এর এন্ট্রি-ই হুক করতে হয়।

## পদ্ধতি (A′ প্রাইমারি + B কমপ্লিমেন্ট)
- **A′ — নতুন হুক `0x65a2e0` (Api.proceed-র catch-handler এন্ট্রি, প্রাইমারি):** এন্ট্রিতে x0 = আসল exception (tagged pointer), x1 = stack trace — ৩টে স্বাধীন catch handler-এর asm-এ একই প্রমাণ (handleResponse catch 0x66427c, IOHttpClientAdapter._fetch catch 0x6b2604, CryptoWorker._isolateMain catch 0x9e8234 — তিনটেই handler এন্ট্রিতে exception x0 থেকে পড়ে)। pre-callback x0/x1 বা কোনো রেজিস্টার বদলায় না (আগের হুকগুলোর মতোই শৃঙ্খলা)। মোড ১–৪ সবগুলোতেই ফায়ার করে — handleResponse-র ApiException-ও proceed-র catch-all-এ ধরা পড়ে — তাই decoder cid 431 (ApiException)-ও সামলায়।
- **B — নতুন হুক `0x6a7bdc` (DioException::DioException কনস্ট্রাক্টর, কমপ্লিমেন্ট):** এন্ট্রিতে x1 = this, x2 = error, x3 = requestOptions — call site-গুলো থেকে প্রমাণিত (assureDioException 0x6a8740, connectionError factory 0x6a7aac, connectionTimeout factory 0x6b27d0)। অ্যাপের যেকোনো জায়গায় DioException বানালেই ফায়ার করে, শুধু লগইনে নয় — তাই এর লাইন PROCEED-COLLAPSE-র সঙ্গে মিলিয়ে পড়তে হয় (collapse-র ঠিক আগের DIO-CTOR-ই প্রাসঙ্গিক)।

## কী বদলানো হয়েছে (file:line)
- **`Bcore/src/main/cpp/Hook/MakoGateHook.cpp` — শুধু Patch 64 যোগ:**
  - নতুন অফসেট: `kDioErrorEntry = 0x65a2e0`, `kDioExceptionCtor = 0x6a7bdc`; নতুন cid: DioException 2793, DioExceptionType 7132, SocketException 5898, HandshakeException 5911, TlsException 5909, CertificateException 5910, OSError 5964, _ClientSocketException 1643; নতুন অফসেট: DioException-এ type @16 / error @20 / message @28, DioExceptionType-এ index raw int64 @8 (Smi shift নেই — ApiException.code-র মতোই) / name @16, underlying error-এ message @8, OSError.errorCode raw int64 @12 (shift নেই)।
  - নতুন decoder (`decodeDioException`, `describeUnderlyingError`, `decodeFieldString`, `peekCid`): DioException-এর type-নাম (অবজেক্টের নিজের name স্ট্রিং, না পেলে index-টেবিল: 0 connectionTimeout, 1 sendTimeout, 2 receiveTimeout, 3 badCertificate, 4 badResponse, 5 cancel, 6 connectionError, 7 unknown) + index + Dio message + underlying error এক ধাপ (cid-চেকসহ; SocketException/HandshakeException/TlsException/CertificateException/OSError/_ClientSocketException নামে, অন্য cid নম্বরসহ; OSError-এ errorCode-ও)। প্রতিটা field পড়ার আগে cid যাচাই, প্রতিটা dereference-এর আগে msync page চেক (P61-র প্যাটার্ন) — যেকোনো decode ফেল হলে ব্যর্থতার লাইন লিখে এগিয়ে যায়, ক্লোন কখনো ক্র্যাশ করে না।
  - নতুন pre-callback `doDioError` (0x65a2e0) আর `doDioCtor` (0x6a7bdc) + wrapper `onDioError` / `onDioCtor` (try/catch + errno save/restore, P61-র মতো) — কোনো রেজিস্টার বা মেমরি বদলায় না।
  - হুক ৬ → ৮: sites array-তে ২টো নতুন এন্ট্রি; install লাইন "8/8 hooks installed", HookHealth reason "8/8 intercepts installed", partial লাইন "/8" — এর বাইরে install flow-তে কিছু বদলায়নি। আগের ৬টা হুক, watcher, BuildID/snapshot যাচাই, log cap (৫০০/process) — হুবহু আগের মতো। নতুন HookHealth row নেই (আগের `mako.Gate.hooks` row-ই install-এর ফল ধরে, 8/8 সংখ্যাটা তার reason-এ)।
  - PROCEED-COLLAPSE লাইন আর ApiException decoder — হুবহু আগের মতো; নতুন লাইনগুলো শুধু অতিরিক্ত।
- **`Bcore/src/main/cpp/Hook/MakoGateHook.h` — শুধু ডক:** "6 proven addresses" → "8 proven addresses" + Patch 64 অনুচ্ছেদ (দুটো নতুন ঠিকানা আর DIO-CTOR correlation-নিয়ম)। নতুন declaration নেই।
- **`Bcore/src/main/java/top/niunaijun/blackbox/app/LiveTrace.java` — HEADER-এ এক লাইন:** `Mako.Gate.DIO-ERROR / Mako.Gate.DIO-CTOR (Patch 64, measurement only)` — দুটো নতুন api নাম আর তাদের মানে। অন্য কিছু ছোঁয়া হয়নি।

## নতুন লগ লাইন (ফরম্যাট + উদাহরণ)
- **DIO-ERROR (api `Mako.Gate.DIO-ERROR`, 0x65a2e0):** `[MAKO-GATE] DIO-ERROR type=DioException connectionError(6) msg=- error=HandshakeException: Connection terminated during handshake` — এক লাইনে type (নাম + index), Dio message (`-` মানে null/খালি), underlying error-এর type + message। x0 ApiException হলে (মোড ২/৩/৪): `[MAKO-GATE] DIO-ERROR type=ApiException code=404 msg=Not Found` (আগের decoder)। Dio message আর error message ৪০ অক্ষরে কাটা হয়; পুরো লাইনে ১২০-অক্ষরের native cap (emitMakoTrace) — লম্বা error message-এর লেজ কাটা যেতে পারে, তবে নির্ণায়ক type-টা আগে থাকে বলে সেটা বাঁচে।
- **DIO-CTOR (api `Mako.Gate.DIO-CTOR`, 0x6a7bdc):** `[MAKO-GATE] DIO-CTOR error=HandshakeException: Connection terminated during handshake` — শুধু error (x2), একই decoder। error null হলে `error=none`। এই লাইন অ্যাপের যেকোনো DioException-এ ফায়ার করে — collapse-র ঠিক আগের DIO-CTOR-ই প্রাসঙ্গিক।
- **পড়ার নিয়ম:** DIO-ERROR-এ `type=DioException connectionError(6)` + `error=HandshakeException: ...` থাকলে মোড ১-এর আসল কারণ জানা গেল (যেমন `CERTIFICATE_VERIFY_FAILED` / timeout / refused)। `type=ApiException code=...` থাকলে মোড ২/৩/৪ — PROCEED-COLLAPSE লাইনের code/message-এর সঙ্গে মিলিয়ে দেখুন।

## যা ডিকোড করা যায়নি / coverage gap — সৎভাবে
- **কনস্ট্রাক্টরের Dart stack থেকে `DioException.type` ডিকোড করা হয়নি — ইচ্ছা করেই।** named-arg slot-এর ফর্মুলা Blutter output-এ যাচাই করা যায়নি, তাই অনুমান করে ডিকোড করা হয়নি; type শুধু বানানো অবজেক্টের field থেকেই পড়া হয় (0x65a2e0 হুকে)।
- **Raw HandshakeException কনস্ট্রাক্টর দিয়ে যায় না।** adapter-এর fetch যদি HandshakeException সরাসরি rethrow করে (assureDioException-এর লিংক এই Blutter output-এ যাচাই করা যায়নি), তাহলে DIO-CTOR লাইন আসবে না — DIO-ERROR-ই (0x65a2e0) তখন একমাত্র সাক্ষী। এজন্যই 0x65a2e0 প্রাইমারি।
- **Underlying error-এর message @8 ছাড়া আর কোনো field-অর্ডার প্রমাণিত নয়।** SocketException-এর message @8 objs.txt-র const instance দিয়ে প্রমাণিত; HandshakeException/TlsException/CertificateException/OSError-এর message @8 SDK field-order অনুযায়ী, String-cid চেক দিয়ে প্রতিরক্ষামূলকভাবে ডিকোড করা — ভুল হলে `(message-undecoded)` লেখা হবে, ভুল মান নয়। OSError.errorCode @12 fbitmap-প্রমাণিত।

## এই প্যাচ যা স্পষ্ট করে বলে
- এখানে কম্পাইল করা হয়নি — প্রমাণ শুধু পরের সবুজ **extract-triggered** GitHub Actions বিল্ড + toast-এর পরপরই নেওয়া fresh Diagnostics এক্সপোর্ট।

## Patch 64 টেস্ট করার তালিকা (ফোনে — toast-এর পরপরই নেওয়া Diagnostics)
1. **সঠিক রানের APK ইনস্টল করতে হবে:** extract-triggered রান সবুজ হলে তার Artifact `CloneLab-debug-apk` ডাউনলোড করে ইনস্টল করবেন (upload-triggered রান পুরোনো কোড বানায় — P46-র শিক্ষা)। Mirror-সমস্যা (আগেরবারের 502-র মতো) হলে "Re-run failed jobs" চাপবেন — কোডের এরর নয়।
2. Live Trace চালু করে Machat খুলুন। Email login (বা Skip) চাপুন যতক্ষণ "Network not stable" toast না আসে — **toast আসার পরপরই** Diagnostics export নিন।
3. Live Trace-এ `[MAKO-GATE] DIO-ERROR` লাইন খুঁজুন — PROCEED-COLLAPSE লাইনের ঠিক আগে/কাছে থাকবে। `type=DioException ... error=...` অংশটাই আসল কারণ (যেমন connectionError + HandshakeException/CERTIFICATE_VERIFY_FAILED, বা connectionTimeout)।
4. `DIO-CTOR` লাইনও দেখুন — collapse-র ঠিক আগেরটা DIO-ERROR-র সঙ্গে মিলছে কিনা। DIO-CTOR না থাকলে (raw rethrow) সেটাও জানাবেন — DIO-ERROR-ই তখন প্রমাণ।
5. Hook Health-এ `mako.Gate.hooks` OK হতে হবে ("8/8 intercepts installed")।

## Patch 63 — P62-র watcher libapp.so খুঁজেই পেত না: dlopen(RTLD_NOLOAD) বদলে xdl_open poll (2026-12-04)

## কেন
- **Diagnostics #39 প্রমাণ করেছে P62-র watcher কখনো সফল হতে পারে না:** `mako.Gate.install` OK ("watcher started"), কিন্তু `mako.Gate.libapp` SKIPPED ("not attempted yet"), `mako.Gate.hooks` SKIPPED ("not attempted yet"), Live Trace-এ একটাও `[MAKO-GATE]` ইভেন্ট লাইন নেই (শুধু HEADER-এর ডক লাইন)। Toast ২ বার ফায়ার করেছে, অথচ গেট-হুক একবারও বসেনি।
- **কারণ — libapp.so-র DT_SONAME নেই।** `~/workspace/mako-apk/lib/libapp.so`-র ওপর `readelf -d` দেখিয়েছে ৬টা dynamic এন্ট্রি, SONAME একটাও নয়; Flutter engine libapp.so-কে full path দিয়ে লোড করে। bionic-র `dlopen("libapp.so", RTLD_NOLOAD)` bare-name lookup তাই কখনো ম্যাচ করে না — watcher ১২০০ বার poll করেও চিরকাল খালি হাতে ফেরে।
- **Diagnostics লগ ছোট বলে আগের লাইন মুছে যেত:** ব্যবহারকারীর অনুরোধ (2026-12-04 ~17:30 EET) — Diagnostics এক্সপোর্টে Live Trace লাইন মাত্র ৫০০টা দেখাত (৫০৫ = ৫০০ লাইন + হেডার), Chamet-এর মতো flood হলে Machat-এর লাইন হারিয়ে যেত। তিনটে আলাদা cap বেঁধে রেখেছিল: এক্সপোর্টের `takeLast(500)`, native cap ২০০০/process, ring ২০০০ লাইন।
- **বদলটা vendored xdl-র suffix-match — নতুন dependency নয়।** `xdl.c`-র `xdl_find_iterate_cb` নিজে পড়ে যাচাই করা: নামে leading `/` না থাকলে আর `dlpi_name` `/` দিয়ে শুরু হলে `xdl_util_ends_with(info->dlpi_name, filename)` চলে — তাই `"libapp.so"` ম্যাচ করে `".../lib/arm64/libapp.so"`-কে। `XDL_DEFAULT` = 0x00 মানে শুধু খোঁজা (force-load নয় — `xdl_open` flags-এ force বিট না থাকলে শুধু `xdl_find` চলে)।

## কী বদলানো হয়েছে (file:line)
- **`Bcore/src/main/cpp/Hook/MakoGateHook.cpp` — শুধু `watcherMain()`-র poll ব্লক:** `dlopen("libapp.so", RTLD_NOLOAD)` poll-এর জায়গায় `xdl_open("libapp.so", XDL_DEFAULT)` poll — একই ৫০০ ms cadence, একই ১২০০ try / ১০-মিনিট timeout, একই timeout লগ লাইন (`[MAKO-GATE] libapp.so not found after 10 min, watcher exiting` + `mako.Gate.libapp` FAILED "libapp.so not found after 10 min")। Poll-এ পাওয়া handle-ই `xdl_info(handle, XDL_DI_DLINFO, &info)`-তে reuse হয় — দ্বিতীয় `xdl_open` নেই। `xdl_info != 0` হলে আগের মতোই fail-safe: `xdl_close` + একই `[MAKO-GATE] libapp.so dlinfo failed, not hooking` লাইন + `mako.Gate.libapp` FAILED ("dlinfo failed")। Success path-এ একটাই `xdl_close` আগের জায়গাতেই আছে (`xdl_info` সফলের পর, `base`/`path` পড়ার আগে)। এর নিচের সবকিছু (null/empty চেক, `verifyLibappBuild(path)`, `installHooks(base)`, প্রতিটা log লাইন, প্রতিটা HookHealth key) হুবহু আগের মতো। `dlopen` কোডে আর কোথাও নেই (শুধু Patch 63 ব্যাখ্যার কমেন্টে নামটা আছে); `dlopen`-ই ছিল `<dlfcn.h>`-র একমাত্র ব্যবহার, তাই ওই include-টাও সরানো হয়েছে।
- **Live Trace cap তিনটেই ৫০০০ (শুধু capacity, sampling-এ হাত নেই — 1/sec sampling হুবহু আগের মতো):**
  - **`app/.../LogsActivity.kt` — এক্সপোর্ট cap ৫০০ → ৫০০০ (আসল bottleneck):** `HOOK_AUDIT_MAX_LINES = 5000`; `readLiveTraceLines()` এখন `live-trace.log`-এর শেষ ৫০০০ লাইন দেখায় (আগে ৫০০)। একই কনস্ট্যান্ট hook-audit view-ও ব্যবহার করে, তাই সেটাও ৫০০০ লাইন দেখাবে। cap-টা বলা কমেন্টগুলোও আপডেট করা হয়েছে।
  - **`Bcore/.../NativeIOHook.cpp` — native cap ২০০০ → ৫০০০:** `kNativeTraceCap = 5000`; `emitNativeTrace()` এখন process-প্রতি ৫০০০ native লাইনের পরেই ফেলতে শুরু করে (আগে ২০০০)। cap-টা বলা কমেন্টগুলো (৫ জায়গা) ৫০০০-এ আপডেট করা হয়েছে; সংখ্যা ছাড়া কমেন্ট (~১৬৮ লাইন) যেমন ছিল তেমনই আছে।
  - **`Bcore/.../LiveTrace.java` — ring ২০০০ → ৫০০০:** `MAX_RING_LINES = 5000` (in-memory ring; এক্সপোর্ট ফাইল পড়ে, ring নয় — `snapshot()`-এর কোনো caller নেই — তবু সামঞ্জস্যের জন্য বাড়ানো, মেমরি ~১ MB)। ক্লাস-কমেন্ট আর trace ফাইলের HEADER-এ cap-টা বলা লাইনগুলোও ৫০০০-এ আপডেট করা হয়েছে।
  - **ছোঁয়া হয়নি:** `LogcatReader.MAX_LINES = 500` (system-logcat view, scope-র বাইরে), `MAX_BYTES = 2 MB` (ফাইল rotation — ৫০০০ লাইন × ~২০০ B ≈ ১ MB < ২ MB, তাই বাঁধে না), `SAMPLE_WINDOW_MS` / `sampleFold` (1/sec sampling)।
- অন্য কোনো ফাইল, অন্য কোনো ফাংশন ছোঁয়া হয়নি।

## এই প্যাচ যা স্পষ্ট করে বলে
- এখানে কম্পাইল করা হয়নি — প্রমাণ শুধু পরের সবুজ **extract-triggered** GitHub Actions বিল্ড + toast-এর পরপরই নেওয়া fresh Diagnostics এক্সপোর্ট।

## Patch 63 টেস্ট করার তালিকা (ফোনে — toast-এর পরপরই নেওয়া Diagnostics)
1. **সঠিক রানের APK ইনস্টল করতে হবে:** extract-triggered রান সবুজ হলে তার Artifact `CloneLab-debug-apk` ডাউনলোড করে ইনস্টল করবেন (upload-triggered রান পুরোনো কোড বানায় — P46-র শিক্ষা)। Mirror-সমস্যা (আগেরবারের 502-র মতো) হলে "Re-run failed jobs" চাপবেন — কোডের এরর নয়।
2. Live Trace চালু করে Machat খুলুন। Email login (বা Skip) চাপুন যতক্ষণ "Network not stable" toast না আসে — **toast আসার পরপরই** Diagnostics export নিন।
3. Hook Health-এ `mako.Gate.libapp` আর `mako.Gate.hooks` দেখুন: P63 সফল হলে `libapp` আর SKIPPED থাকবে না — OK ("build-id verified" বা "snapshot-hash verified") বা FAILED (reason-সহ) হবে, আর `hooks` OK ("6/6 intercepts installed") বা FAILED হবে। `libapp` এখনো SKIPPED থাকলে watcher এখনো libapp.so খুঁজে পায়নি — সেটাই পরের তথ্য।
4. Live Trace-এ `[MAKO-GATE]` লাইন খুঁজুন — কোন throw-সাইট লাইন আছে (PROCEED-COLLAPSE / GATE-1 / BUSINESS-STATUS / CATCH-ALL), সেটাই মোড (P61-র টেবিল দেখুন)।
5. **Cap চেক:** এক্সপোর্টের Live Trace সেকশনে এখন শেষ ৫০০০ লাইন পর্যন্ত থাকবে (আগে ৫০০) — flood হলেও আগের লাইন মুছবে না। লাইনের সংখ্যা দেখে বুঝবেন (৫০০-র বেশি লাইন থাকলেই cap কাজ করছে)।

## Patch 62 — P61-র একটাই বিল্ড-এরর সারানো: bionic-এ dlinfo(RTLD_DI_LINKMAP) নেই, xdl দিয়ে বদল (2026-12-04)

## কেন
- **P61-র extract-triggered বিল্ড ঠিক একটা এররে ফেল করেছে (৩ বার, ৩টা parallel compile unit-এ):** `Bcore/src/main/cpp/Hook/MakoGateHook.cpp:959:24: error: use of undeclared identifier 'RTLD_DI_LINKMAP'` — `BUILD FAILED in 4m 37s`। অন্য কোনো এরর নেই; `std::thread`-এর ঝুঁকি (P61-র সন্দেহ) সত্যি হয়নি — বিল্ড MakoGateHook.cpp কম্পাইল করতে গিয়ে এই এক লাইনে মরেছে।
- **RTLD_DI_LINKMAP glibc-র জিনিস, bionic-এ নেই।** Android-র bionic libc-র `<dlfcn.h>`-এ এই কনস্ট্যান্ট নেই, `dlinfo` সীমিত। `watcherMain()`-এ ওই কলটা libapp.so-র load base (`lm->l_addr`) আর pathname (`lm->l_name`) পেতে ব্যবহার হয়েছিল — bionic-এ ওই পথ বন্ধ।
- **বদলটা vendored xdl — নতুন dependency নয়।** xdl ShadowHook-এর dependency, ইতিমধ্যে বিল্ডে কম্পাইল হচ্ছে (CMakeLists.txt-এ xdl.c আছে, include dir `third_party/shadowhook/third_party/xdl` আগে থেকেই আছে)। `xdl_open("libapp.so", XDL_DEFAULT)` আগে থেকে লোড হওয়া লাইব্রেরি খুঁজে পায় (force-load নয়), `xdl_info(handle, XDL_DI_DLINFO, &info)`-তে `dli_fbase` (= l_addr) আর `dli_fname` (= l_name) পাওয়া যায় — ঠিক যে দুটো মান দরকার ছিল।

## কী বদলানো হয়েছে (file:line)
- **`Bcore/src/main/cpp/Hook/MakoGateHook.cpp` — শুধু একটা ব্লক:** `#include "xdl.h"` যোগ; `watcherMain()`-এ `dlinfo(handle, RTLD_DI_LINKMAP, &lm)` ব্লকটার জায়গায় `xdl_open("libapp.so", XDL_DEFAULT)` + `xdl_info(xdlHandle, XDL_DI_DLINFO, &info)` — `base = (uintptr_t) info.dli_fbase`, `path = info.dli_fname`; কাজ শেষে `xdl_close(xdlHandle)` (xdl handle ছাড়ে, লাইব্রেরি নয়)। `xdl_open` null দিলে বা `xdl_info` nonzero দিলে আগের মতোই fail-safe: একই `[MAKO-GATE] libapp.so dlinfo failed, not hooking` লাইন + `mako.Gate.libapp` FAILED ("dlinfo failed") লিখে ফেরে — log লাইন, HookHealth key, fail-safe আচরণ — কিছুই বদলায়নি। `watcherMain()`-এর বাকিটা (null/empty চেক, `verifyLibappBuild(path)`, `installHooks(base)`) হুবহু আগের মতো। `RTLD_DI_LINKMAP` / `dlinfo` কল কোডে আর কোথাও নেই।
- অন্য কোনো ফাইল, অন্য কোনো ফাংশন ছোঁয়া হয়নি — একটাই ব্লক, একটাই ফাইল।

## এই প্যাচ যা স্পষ্ট করে বলে
- এখানে কম্পাইল করা হয়নি — প্রমাণ শুধু পরের সবুজ **extract-triggered** GitHub Actions বিল্ড + toast-এর পরপরই নেওয়া fresh Diagnostics এক্সপোর্ট।

## Patch 62 টেস্ট করার তালিকা (ফোনে — toast-এর পরপরই নেওয়া Diagnostics)
1. **সঠিক রানের APK ইনস্টল করতে হবে:** extract-triggered রান সবুজ হলে তার Artifact `CloneLab-debug-apk` ডাউনলোড করে ইনস্টল করবেন (upload-triggered রান পুরোনো কোড বানায় — P46-র শিক্ষা)। Mirror-সমস্যা (আগেরবারের 502-র মতো) হলে "Re-run failed jobs" চাপবেন — কোডের এরর নয়।
2. Live Trace চালু করে Machat খুলুন। Email login (বা Skip) চাপুন যতক্ষণ "Network not stable" toast না আসে — **toast আসার পরপরই** Diagnostics export নিন।
3. Live Trace-এ `[MAKO-GATE]` লাইন খুঁজুন — কোন throw-সাইট লাইন আছে (PROCEED-COLLAPSE / GATE-1 / BUSINESS-STATUS / CATCH-ALL), সেটাই মোড (P61-র টেবিল দেখুন)।
4. Hook Health-এ `mako.Gate.install` OK হতে হবে (Machat-এ); `mako.Gate.libapp` আর `mako.Gate.hooks`-এর status/reason দেখুন। অন্য অ্যাপে (Mako নয়) তিনটেই SKIPPED থাকতে হবে।

## Patch 61 — Machat "Network not stable" toast: Dart লগইন-গেটে কোন মোড ফায়ার করে, সেটা শুধু মাপা (2026-12-04)

## কেন
- **গেটটা প্রমাণিত, কিন্তু কোন মোড ফায়ার করে তা অজানা।** Blutter decompilation প্রমাণ করেছে: `Api.proceed` লগইন POST + `Api.handleResponse`-কে একটা catch-all-এ মুড়ে রাখে — যেকোনো ব্যর্থতাই একই toast ("Network not stable, please check.") হয়ে যায়। তাই toast দেখলেই বোঝা যায় না ব্যর্থতাটা কোথায়: Dio post() throw করেছে (মোড ১), HTTP status 200 নয় (মোড ২), decrypt ফেল করেছে (মোড ৩), নাকি সার্ভারের business status 200 নয় (মোড ৪)। P55-র নেটওয়ার্ক ডায়াগনস্টিক (DNS/Socket/ConnectivityManager) toast-এর মুহূর্তে কোনো ব্যর্থতাই ধরতে পারেনি — ব্যর্থতাটা Dart-এর ভেতরে, Java নেটওয়ার্ক-স্তরে নয়।
- **PC নেই, তাই Frida পথ বন্ধ।** ব্যবহারকারীর PC নেই ("নাই pc") — Frida hook (PC + adb) চালানো যাবে না। Frida split APK (166 MB) Drive-এ তোলা আছে, কিন্তু এই প্যাচ সেই পথটাকে অপ্রয়োজনীয় করে — একই হুক এখন ক্লোন প্রসেসের ভেতর থেকেই (Pine, native) বসে, কোনো PC/root/gadget ছাড়াই।
- **আসল ফোনে লগইন ঠিক আছে, MochiCloner-এও ঠিক আছে** — সমস্যাটা ক্লোন-নির্দিষ্ট। মোড জানা গেলেই বোঝা যাবে ফিক্সটা কোথায় লাগবে।

## কী বদলানো হয়েছে (file:line)
- **`BActivityThread.java` — `installPatch61MakoGateDiagnostics(String packageName)` (নতুন) + `handleBindApplication()`-এ কল:** শুধু `com.matchu.machat` হলেই `NativeCore.installMakoGateHook()` ডাকে; অন্য প্যাকেজে `HookHealth.recordSkipped("mako.Gate.install", "not Mako — Mako-gate hooks are Mako-only")` লিখে ফেরে (native কল হয় না)। Mako হলে OK লাইন: `watcher started (native outcome on mako.Gate.libapp / mako.Gate.hooks and LiveTrace [MAKO-GATE] lines)`; native কল throw করলে FAILED। কল-সাইটের wrapper ইচ্ছা করে success-এ কিছু রেকর্ড করে না — P55-র মতো recordOk করলে non-Mako প্যাকেজের SKIPPED ওভাররাইট হয়ে OK হয়ে যেত। কোনো `final` লোকাল নেই (P57-র definite-assignment শিক্ষা)।
- **`NativeCore.java` — `public static native void installMakoGateHook();` (নতুন, Patch 61 কমেন্টসহ):** JNI এন্ট্রি, BoxCore.cpp-র gMethods-এ রেজিস্টার।
- **`BoxCore.cpp` — `#include <Hook/MakoGateHook.h>` + gMethods-এ `{"installMakoGateHook", "()V", (void *) installMakoGateHook},` (enableIO-র পরেই):** শুধু এই দুই লাইন, আর কিছু ছোঁয়া হয়নি।
- **`Bcore/src/main/cpp/Hook/MakoGateHook.cpp/.h` (নতুন, Worker A):** watcher থ্রেড libapp.so-র জন্য poll করে; Mako v2.4.3 যাচাই করে — BuildID `b204e8b0a140e419200a7a0858e91244`, snapshot hash `0451907c2eaa8467e848c0067bfe8ed4` — মিললেই ৬টা intercept বসায়: `Api.proceed` এন্ট্রি `0x65a060`, `Api.handleResponse` এন্ট্রি `0x663938`, throw সাইট `0x65a324` (proceed catch-all), `0x664398` (Gate 1), `0x664274` (business-status), `0x6642cc` (handleResponse catch-all)। BuildID/snapshot না মিললে হুক বসে না, লগ লাইন লিখে ছেড়ে দেয় (fail-safe, by design)। HookHealth-এ native থেকে `mako.Gate.libapp` (libapp.so পাওয়া গেছে / build-চেকের ফল) আর `mako.Gate.hooks` (৬টা intercept বসেছে / আংশিক / ফেল) রেকর্ড হয়।
- **`HookHealth.java` — নতুন গ্রুপ `Mako gate` (EXPECTED-এর শেষে, Xposed-এর পরে):** `{"Mako gate", "mako.Gate.install", "not attempted yet"}`, `{"Mako gate", "mako.Gate.libapp", "not attempted yet"}`, `{"Mako gate", "mako.Gate.hooks", "not attempted yet"}`। শেষে রাখা হয়েছে কারণ ক্লাস-কমেন্টের গ্রুপ-অর্ডারটা audit-গুলোর (Telephony … Xposed) সঙ্গে মেলে — Mako gate কোনো audit-এ নেই, তাই নতুন গ্রুপ শেষেই বসে; dynamic Xposed module লাইনগুলো writer static list-এর পরেই append করে, তাই static তালিকায় এটাই শেষ।
- **`LiveTrace.java` — HEADER-এ এক লাইন:** `Mako.Gate.* (Patch 61, measurement only): [MAKO-GATE] lines from the Mako Dart login-gate hooks — proceed/handleResponse entries (login only) and the 4 throw sites; only PROCEED-COLLAPSE = Dio post() threw, GATE-1 = HTTP status != 200, BUSINESS-STATUS = server business status != 200, CATCH-ALL = decrypt failure.` LiveTrace api নাম: `Mako.Gate.install`, `Mako.Gate.proceed`, `Mako.Gate.handleResponse`, `Mako.Gate.PROCEED-COLLAPSE`, `Mako.Gate.GATE-1`, `Mako.Gate.BUSINESS-STATUS`, `Mako.Gate.CATCH-ALL` — মান সব `[MAKO-GATE] ` দিয়ে শুরু।

## এই প্যাচ যা স্পষ্ট করে বলে
- **লগ পড়ে মোড চেনা যাবে — toast-এর পরপরই নেওয়া Diagnostics এক্সপোর্টে:**
  - `Mako.Gate.PROCEED-COLLAPSE` লাইন থাকলে → **মোড ১** — Dio post() নিজেই throw করেছে (নেটওয়ার্ক-স্তরের ব্যর্থতা, Dart-এর ভেতরে)।
  - `Mako.Gate.GATE-1` লাইন থাকলে → **মোড ২** — HTTP response এসেছে, কিন্তু status 200 নয় (status কোড লাইনে থাকবে)।
  - `Mako.Gate.CATCH-ALL` লাইন থাকলে → **মোড ৩** — decrypt ফেল করেছে।
  - `Mako.Gate.BUSINESS-STATUS` লাইন থাকলে → **মোড ৪** — HTTP 200 এসেছে, কিন্তু সার্ভারের business status 200 নয় (status লাইনে থাকবে)।
  - `Mako.Gate.proceed` / `Mako.Gate.handleResponse` এন্ট্রি লাইন আছে, কিন্তু কোনো throw-সাইট লাইন নেই → গেট ফায়ারই করেনি — toast-এর কারণ গেটের বাইরে (বা লগইন-পথে proceed ডাকাই হয়নি)।
  - কোনো `[MAKO-GATE]` লাইনই নেই → watcher/libapp/hook-এর ফল Hook Health-এ দেখুন: `mako.Gate.libapp` (libapp.so পাওয়া গেছে কিনা, BuildID মিলেছে কিনা) আর `mako.Gate.hooks` (৬টা intercept বসেছে কিনা)।
- **এই প্যাচ শুধু মাপে — toast-এর কোনো ফিক্স নেই।** মোড জানা গেলেই ফিক্সের সিদ্ধান্ত হবে (পরের প্যাচ)।

- মার্কার: `installMakoGateHook` NativeCore.java + BoxCore.cpp + BActivityThread.java-তে; `mako.Gate.*` HookHealth.java + BActivityThread.java-তে; `[MAKO-GATE]` LiveTrace.java + MakoGateHook.cpp-তে; `0x65a060` + `0x663938` + `0x65a324` + `0x664398` + `0x664274` + `0x6642cc` BActivityThread.java (কমেন্ট) + MakoGateHook.cpp-তে; `b204e8b0a140e419200a7a0858e91244` + `0451907c2eaa8467e848c0067bfe8ed4` BActivityThread.java (কমেন্ট) + MakoGateHook.cpp-তে; `not Mako — Mako-gate hooks are Mako-only` BActivityThread.java-তে।
- বন্ধনী-ব্যালান্স (string/comment বাদ দিয়ে, সঠিক lexer): ছোঁয়া ফাইলে `{}`/`()`/`[]` সমান।
- strings.xml apostrophe স্ক্যান: P61-তে strings.xml ছোঁয়া হয়নি (স্ক্যান প্রযোজ্য নয়)। Kotlin ফাইল ছোঁয়া হয়নি (Kotlin ≤1.4 স্ক্যান প্রযোজ্য নয়)। নতুন direct hidden-API কল ০। LiveTrace HEADER-এর নতুন লাইনে apostrophe ০।
- এখানে কম্পাইল করা হয়নি — প্রমাণ শুধু পরের সবুজ **extract-triggered** GitHub Actions বিল্ড + toast-এর পরপরই নেওয়া fresh Diagnostics এক্সপোর্ট।

## Patch 61 টেস্ট করার তালিকা (ফোনে — toast-এর পরপরই নেওয়া Diagnostics)
1. **সঠিক রানের APK ইনস্টল করতে হবে:** extract-triggered রান সবুজ হলে তার Artifact `CloneLab-debug-apk` ডাউনলোড করে ইনস্টল করবেন (upload-triggered রান পুরোনো কোড বানায় — P46-র শিক্ষা)।
2. Live Trace চালু করে Machat খুলুন। Email login (বা Skip) চাপুন যতক্ষণ "Network not stable" toast না আসে — **toast আসার পরপরই** Diagnostics export নিন (দেরি করলে ring buffer থেকে মুহূর্তটা হারিয়ে যাবে — #31-র শিক্ষা)।
3. Live Trace-এ `[MAKO-GATE]` লাইন খুঁজুন — কোন throw-সাইট লাইন আছে (PROCEED-COLLAPSE / GATE-1 / BUSINESS-STATUS / CATCH-ALL), সেটাই মোড (উপরের টেবিল দেখুন)। এন্ট্রি লাইন আছে কিন্তু throw-সাইট লাইন নেই, নাকি `[MAKO-GATE]` লাইন একটাও নেই — সেটাও জানাবেন।
4. Hook Health-এ `mako.Gate.install` OK হতে হবে (Machat-এ); `mako.Gate.libapp` আর `mako.Gate.hooks`-এর status/reason দেখুন — libapp না মিললে বা হুক আংশিক বসলে কারণ ওখানেই থাকবে। অন্য অ্যাপে (Mako নয়) তিনটেই SKIPPED থাকতে হবে ("not Mako")।
5. Frida split APK আর দরকার নেই এই টেস্টের জন্য — Patch 61-ই Diagnostics-এ মোড লগ করবে। MicroG/GAID টেস্ট আলাদা ফোন-পরীক্ষা, এই প্যাচের অংশ নয়।

## Patch 60 — ro.* প্রপার্টি ফেক + build.prop-এর CloneLab হেডার মোছা + :361/:372 null-গার্ড + ComponentResolver null-*Info ফিক্স (2026-12-04)

## কেন
- **প্রপার্টি চ্যানেল আসল মান দিত, Build.* প্রোফাইল মান বলত।** পুরো-প্রজেক্ট রিভিউ (R3) প্রমাণ করেছে: `fakeIdentityProperty` মাত্র ৮টা ro.* key ফেক করত — `ro.build.version.release` (আসল 16, প্রোফাইল বলে 13), `ro.build.version.sdk` (native পড়ায় আসল 36), `ro.build.version.incremental`, `ro.build.tags`, `ro.build.type`, `ro.hardware`, `ro.boot.serialno` ফেক হতো না। একই প্রসেসে Build.VERSION.RELEASE বলে 13, SystemProperties বলে 16 — SDK-র পড়ার মতো অমিল। `PersonaConsistency` version key-গুলো কখনো চেক করত না।
- **ভুয়া build.prop নিজেই CloneLab বলে পরিচয় দিত।** (R4) ফাইলের ২ নম্বর লাইন: `# autogenerated by CloneLab (Patch 53) — profile values, not the host build`। Machat #35-এ toast-উইন্ডোর ভেতরে build.prop-এ `access()` করেছে (read প্রমাণ নয়, access শুধু) — তবু ফাইলে CloneLab নাম থাকা একটা অপ্রয়োজনীয় সিগন্যাল। এটাই এখন পর্যন্ত পাওয়া সবচেয়ে সম্ভাব্য toast-ফিড — trigger বলে দাবি করা যাবে না (সিদ্ধান্ত Machat-এর বন্ধ SDK-এর ভেতরে)।
- **:356-এর পাশেই আরও দুটো একই ধরনের ক্র্যাশ-ঝুঁকি।** (R1) `handleBindApplication`-এ `createPackageContext()` null ফেরাতে পারে (:361-362) আর `applicationInfo` null হতে পারে PackageInfo non-null থাকলেও (:372 `targetSdkVersion`) — দুটোই একই uncaught পথে, প্রসেস মারার মতো। P59 শুধু :356 ঠিক করেছিল।
- **null *Info সহ ResolveInfo ৬+ জায়গায় NPE করত।** (R6) `ComponentResolver.newResult` `generate*Info` null ফেরালেও non-null ResolveInfo বানাত — `IActivityManagerProxy`, `ActiveServices`, `BJobManagerService`, `BAccountManagerService`-এ NPE। মূল কারণ এক জায়গায়: প্যাকেজ ওই ইউজারে ইনস্টল নেই বা hidden হলে `checkUseInstalledOrHidden` ফেল করে।

## কী বদলানো হয়েছে (file:line)
- **`BActivityThread.java` — `isIdentityPropertyKey()` + `fakeIdentityProperty()` (৮ → ১৫ key):** নতুন key — `ro.build.version.release` (effectiveAndroidVersion), `ro.build.version.sdk` (effectiveSdkInt → String), `ro.build.version.incremental` (effectiveIncremental), `ro.build.tags` (effectiveBuildTags), `ro.build.type` (effectiveBuildType), `ro.hardware` (effectiveHardware — মডেলের টেবিল রো না থাকলে null → `""`), `ro.boot.serialno` (effectiveSerial — ro.serialno-র মতোই ফেক সিরিয়াল)। একই shared resolver Java + native দুই চ্যানেলেই কাজ করে। কোনো key-র প্রোফাইল মান না থাকলে কিছু বানানো হয়নি — সব key-র `effective*` উৎস আগেই ছিল।
- **`NativePropertyHook.cpp` — native allowlist:** `ro.build.version.sdk` আর `ro.boot.serialno` যোগ হয়েছে (আগে allowlist-এ ছিল না বলে native পড়ায় আসল মান আসত)। `ro.hardware` allowlist-এ আগেই ছিল। `NativePropertyHook.h`-এর allowlist ডকও ঠিক করা হয়েছে (15 ro.* + 6 gsm.*, `ro.build.version.sdk` আর `ro.boot.serialno` আর "NEVER faked" তালিকায় নেই)।
- **`BActivityThread.java` — `buildPropContent()` (R4):** CloneLab হেডার লাইনটা মোছা হয়েছে (`# autogenerated by CloneLab (Patch 53) — profile values, not the host build`)। কোনো replacement হেডার নেই; build.prop-এর আর কিছু বদলায়নি।
- **`PersonaConsistency.java` — নতুন `ro.* version` চেক:** নতুন ৭টা key-র জন্য property চ্যানেল বনাম `effective*` getter চেক (আগের Model/Build চেকের মতোই প্যাটার্ন)। resolver null getter-কে `""` বানায় বলে expected দিকটাও একইভাবে normalize করা হয়েছে — টেবিল রো নেই এমন মডেলেও ভুল MISMATCH হবে না। Persona এখন 19টা চেকে গোনা হয় (আগে 18) — `18/18` নয়, `19/19` আসবে। `readFirstLine`-এর "Java IO bypass" কমেন্টও ঠিক করা হয়েছে।
- **`BActivityThread.java` — `handleBindApplication()` :361/:372 null-গার্ড (R1, নতুন):** `applicationInfo == null` হলে আর `createPackageContext()` null ফেরালে HookAudit ERROR লাইন (package + process + user) লিখে return করে — ফেক PackageInfo/ApplicationInfo/Context বানানো হয় না। bind-এর পর `!isInit()` থাকলে `createService` / `createJobService` আগের মতোই (P59) null ফেরায় — প্রসেস মরে না।
- **`ComponentResolver.java` — `newResult` তিন জায়গায় null return (R6, নতুন):** Service/Activity/Provider resolver-এ `generate*Info` null ফেরালে `newResult` থেকে null ফেরে (resolver null রেজাল্ট ফিল্টার করে — `IntentResolver` শুধু `oneResult != null` হলেই যোগ করে)। সাথে প্রতিরক্ষামূলক চেক: `IActivityManagerProxy` StartService/BindService (null serviceInfo → unresolved ধরা), `ActiveServices` startService/stopService/bindService/peekService, `BJobManagerService` schedule, `BAccountManagerService.generateServicesMap` (null serviceInfo skip) + `RegisteredServicesParser.getParser` null-গার্ড।
- **পুরোনো "Java IO bypasses the native GOT hooks" কমেন্ট ঠিক করা (শুধু কমেন্ট, আচরণ নয়):** `BActivityThread` (readSmallFile, redirectProcCpuinfo), `PersonaConsistency` (readFirstLine, /proc/version মন্তব্য), `ProfileFakeCheck` (হেডার + এক্সপোর্ট স্ট্রিং)। সঠিক কথা: OsStub libcore Os পাথ আর্গুমেন্ট IOCore.redirectPath() দিয়ে বদলে দেয় — Java IO native-র মতো একই rule table দিয়ে যায়; readSmallFile নিরাপদ শুধু install order-এর কারণে (তখনো মেলার মতো rule নেই)।

## এই প্যাচ যা স্পষ্ট করে বলে
- **তিনটে চ্যানেল এখন একমত হবে।** Build.* (প্রোফাইল) + ro.* property (প্রোফাইল) + /system/build.prop (প্রোফাইল, CloneLab নাম ছাড়া) — একই মডেল/ভার্সন/SDK। আগে property চ্যানেল আসল মান দিত, ফাইল চ্যানেল CloneLab নাম বলত।
- **:356-পরিবারের আরও দুটো পথ বন্ধ।** applicationInfo null আর packageContext null-এ bind শান্তভাবে ফেল করবে (null binder) আর লগে প্যাকেজের নাম থাকবে — প্রসেস ক্র্যাশ নয়।
- **"ওই ইউজারে প্যাকেজ নেই" এখন resolve পথেই থামে।** null *Info আর downstream-এ পৌঁছায় না; proxy/ActiveServices-এ প্রতিরক্ষামূলক চেকও আছে।

- মার্কার: `ro.build.version.sdk` + `ro.boot.serialno` fakeIdentityProperty-তে আর native allowlist-এ; `autogenerated by CloneLab` BActivityThread.java-তে নেই (CHANGES_BN.md-এ শুধু মোছা লাইনের উদ্ধৃতি হিসেবে আছে, কোডে নয়); `applicationInfo null — bind skipped` + `createPackageContext returned null — bind skipped` BActivityThread.java-তে; `if (si == null)` / `if (ai == null)` / `if (pi == null)` ComponentResolver.java-তে; `resolveInfo.serviceInfo == null` IActivityManagerProxy.java + ActiveServices.java + BJobManagerService.java-তে; `ro.* version` PersonaConsistency.java-তে।
- বন্ধনী-ব্যালান্স (string/comment বাদ দিয়ে, সঠিক lexer): ছোঁয়া ১১টা ফাইলে `{}`/`()`/`[]` সমান।
- strings.xml apostrophe স্ক্যান: ৩টা strings.xml ফাইলে ০ (P60-তে strings.xml ছোঁয়া হয়নি)। Kotlin ফাইল ছোঁয়া হয়নি (Kotlin ≤1.4 স্ক্যান প্রযোজ্য নয়)। নতুন direct hidden-API কল ০ (public API + `Class.forName` শুধু — NetworkCallback-এর import কোথাও নেই)। `setResult` BActivityThread-এ ২১ (P59-র মতোই, সব পুরোনো), `setThrowable` ০।
- এখানে কম্পাইল করা হয়নি — প্রমাণ শুধু পরের সবুজ **extract-triggered** GitHub Actions বিল্ড + Diagnostics #36।

## Patch 60 টেস্ট করার তালিকা (ফোনে — Diagnostics #36)
1. **সঠিক রানের APK ইনস্টল করতে হবে:** extract-triggered রান সবুজ হলে তার Artifact `CloneLab-debug-apk` ডাউনলোড করে ইনস্টল করবেন (upload-triggered রান পুরোনো কোড বানায় — P46-র শিক্ষা)।
2. Machat খুলে লগইন করুন — toast এখনো আসে কিনা জানাবেন। এই প্যাচ toast-এর সবচেয়ে সম্ভাব্য ফিডটা সরিয়েছে, কিন্তু trigger প্রমাণ নয় — toast আসতেও পারে, না-ও আসতে পারে।
3. Diagnostics-এ PERSONA CHECK: `ro.* version` লাইন MATCH হতে হবে (আর Persona মোট 19/19 — 18/18 নয়), কোনো `ro.build.version.*` MISMATCH থাকা যাবে না।
4. PROFILE FAKE CHECK-এ build.prop লাইন: CloneLab হেডার থাকা যাবে না (ফাইলের ভেতরে `# autogenerated by CloneLab` লেখা নেই)।
5. Chamet খুলুন (user 1) — আগের মতো ক্র্যাশ-লুপ নয়, :356/:361/:372-এ FATAL EXCEPTION আসা যাবে না; bind ফেল করলেও HookAudit-এ প্যাকেজের নামসহ ERROR লাইন থাকবে।
6. HookAudit-এ callbacks-এর ERROR লাইনে P59-র classloader chain + control ফল থাকবে (P59-র প্রোব) — ওটা দেখে বোঝা যাবে loader-ই সমস্যা নাকি শুধু NetworkCallback নেই।

## Patch 59 — Chamet :356 null-PackageInfo ফিক্স + core_siblings_list দুই-ধাপ ফিক্স + classloader probe (2026-12-04)

## কেন
- **Chamet ক্র্যাশ করে।** Diagnostics #34 (P58 বিল্ড, 12:02:39): FATAL EXCEPTION main — `RuntimeException: Unable to bind to service ProxyService$P3` ← `NullPointerException: PackageInfo.applicationInfo on a null object reference`, BActivityThread.handleBindApplication:356-এ। কোড: :355-এ `getBPackageManager().getPackageInfo(packageName, GET_PROVIDERS, userId)` null ফেরে, আর :356 তা না-চেক করে `packageInfo.applicationInfo` পড়ে। GMS ক্র্যাশের একই পরিবার (null PackageInfo/Application)। আমাদের প্যাচের দোষ নয় — ক্র্যাশ :356-এ, আমাদের হুক বসে :442-এ, তার আগেই মরে যায়। কোন প্যাকেজের info null হলো, লগে নেই — সেটা ধরতে হবে। আর MochiCloner-এ mako অ্যাপ কোনো সমস্যা ছাড়াই ক্লোন হয়েছে — পথটা কাজ করে, আমাদের বাগগুলো খুঁটিনাটিতে।
- **core_siblings_list-এর skip-এর আসল কারণ পাওয়া গেছে।** P58-তে summary ছিল files=40 skipped=8, আর self-check FAIL — প্রথমে মনে হয়েছিল আসল ফাইল ফোনে নেই। Termux-এ আসল ফোনে চেক করে দেখা গেল ফাইলটা আছে (`ls /sys/devices/system/cpu/cpu0/topology/`-এ core_siblings_list আছে)। আসল কারণ: এক-ধাপ লুপে mask ফাইলের redirect আগে বসে যেত, আর prefix-রুল _list-এর exists() চেকটাকে তখনো-না-বানানো ফেক ফাইলের দিকে ঘুরিয়ে দিত — exists() false দিত, skip হতো। (আর /proc/tty/drivers আসল ফোনেও Permission denied — ক্লোনের EACCES মিলে যায়, ওটা সিগন্যাল নয়।)
- **callbacks-এর forName ফেলের কারণ এখনো অজানা।** #34-এ ৮ বার, #35-এ ১ বার: `Class.forName("android.net.NetworkCallback")` runtime-এ ClassNotFoundException দেয় — অথচ ক্লাসটা public API, Android 15/16-এ থাকার কথা। classloader-ই সমস্যা, নাকি শুধু এই ক্লাসটা নেই — জানা নেই।

## কী বদলানো হয়েছে (file:line)
- **`BActivityThread.java` — `redirectCpuFreqFiles()` (দুই ধাপ, একমাত্র আসল আচরণ-বদল):** ধাপ ১ — প্রতিটা ফাইলের আসল পাথের exists() চেক + ফেক ফাইল লেখা + ডিস্কে যাচাই, কোনো redirect বসানো হয় না; ধাপ ২ — ধাপ ১-এ প্রমাণিত ফাইলগুলোর redirect বসানো। ধাপ ১-এ কিছু বসানো হয় না বলে কোনো prefix-রুল exists() চেক বিষাতে পারে না। আসল ফাইল না থাকলে আগের মতোই skip (fail-open) — কিছু conjure করা হয় না। Retry-তে শুধু লেখা আবার করা হয়, addRedirect নয়। summary ফরম্যাট একই (`cpus=N files=M skipped=K failed=F`); ৮ CPU-তে এখন `files=48 skipped=0` হওয়ার কথা। আগের ৫ ফাইলের কনটেন্ট একই; native prefix-match লজিক ছোঁয়া হয়নি।
- **`BActivityThread.java` — `handleBindApplication()` :355-356 null-গার্ড (নতুন):** `getPackageInfo` null ফেরলে HookAudit ERROR লাইন লেখে (package + process + user — পরের এক্সপোর্টে কোন প্যাকেজ তা জানা যাবে) আর return করে — ApplicationInfo ছাড়া এগোনোর কিছু নেই। ফেক PackageInfo বানানো হয় না — অনুপস্থিত প্যাকেজ অনুপস্থিতই থাকবে, জোরে জানিয়ে।
- **`BActivityThread.java` — `createService()` + `createJobService()` isInit গার্ড (নতুন):** bind-এর পরেও `!isInit()` থাকলে Slog.e + HookAudit ERROR (service-এর package/name) লিখে null ফেরায় — null ফেরানো এখানে পুরোনো ব্যর্থতার পথ (instantiation ফেল করলেও null ফেরে), আর AppServiceDispatcher.getOrCreateService/onBind null service-কে ফেল করা bind (null binder) ধরে — প্রসেস মরে না।
- **`IOCore.java` — `hasRedirect(String)` (নতুন):** ঠিক এই পাথের EXACT redirect আছে কিনা জানায় (mRedirectMap-এ key আছে কিনা)। redirectPath() prefix-ম্যাচের কারণে exact আর prefix আলাদা করতে পারে না।
- **`ProfileFakeCheck.java` — `checkFilePath()` (সেলফ-চেক লেবেল ফিক্স):** ফেক ফাইল পড়া না গেলে এখন আগে দেখে exact redirect আছে কিনা — না থাকলে SKIPPED ("no redirect installed for this file"), থাকলে FAIL। লুপ legitimately skip করেছে এমন ফাইল (আসল ফাইল ফোনে নেই) আর FAIL হবে না। _list-এর FAIL দুই-ধাপ ফিক্সে এমনিতেই যাবে (ফাইলটা এখন বানানো হবে), কিন্তু আসলেই অনুপস্থিত ফাইলের জন্য এই নিয়ম দরকার।
- **`BActivityThread.java` — `installPatch55NetworkCallbackHooks()` classloader probe (log-only, নতুন):** forName ফেল করলে এখন HookAudit ERROR লাইনে classloader chain (ক্লাসের নাম শুধু) + control forName `android.net.ConnectivityManager`-এর ফল (found / failed) লেখে। control-ও ফেল করলে loader-ই সমস্যা; control মিললে শুধু NetworkCallback নেই। probe কখনো throw করে না, SKIPPED শাখা একই আছে, আচরণ বদলায় না।

## এই প্যাচ যা স্পষ্ট করে বলে
- **এক-ধাপ লুপে exists() চেক বিষিয়ে যেত।** OsStub libcore-র stat হুক করে আর IOCore.redirectPath prefix-ম্যাচ করে — mask-এর redirect বসার পর _list-এর চেক ফেক ফাইলের দিকে ঘুরত। দুই ধাপে চেক আর বসানো আলাদা করলেই মিলে গেল। P54-র "Java IO hook বাইপাস করে" কমেন্টটা এই ক্ষেত্রে ভুল ছিল — OsStub Java stat-ও redirect করে।
- **null PackageInfo-তে আর NPE ক্র্যাশ নয়।** bind শান্তভাবে ফেল করবে (null binder) আর লগে প্যাকেজের নাম থাকবে — পরের এক্সপোর্টে জানা যাবে Chamet কোন প্যাকেজের জন্য null পেয়েছিল।
- **self-check আর skip করা ফাইলকে FAIL বলবে না।** exact redirect ছাড়া unreadable ফেক = SKIPPED; exact redirect থাকলে unreadable = FAIL (আসল ডিফেক্ট)।

- মার্কার: `pending.add(new String[]` + `// Patch 59: pass 2` redirectCpuFreqFiles-এ; `getPackageInfo returned null — bind skipped` + `bind failed, service not created` + `bind failed, JobService not created` BActivityThread.java-তে; `hasRedirect` IOCore.java + ProfileFakeCheck.java-তে; `Patch 59 probe: classloader chain` + `control forName(android.net.ConnectivityManager)` BActivityThread.java-তে।
- বন্ধনী-ব্যালান্স (string/comment বাদ দিয়ে, সঠিক lexer): ছোঁয়া ফাইলে `{}`/`()`/`[]` সমান।
- strings.xml apostrophe স্ক্যান: P59-তে strings.xml ছোঁয়া হয়নি (স্ক্যান প্রযোজ্য নয়)। Kotlin ফাইল ছোঁয়া হয়নি (Kotlin ≤1.4 স্ক্যান প্রযোজ্য নয়)। নতুন direct hidden-API কল ০ (public API + `Class.forName` শুধু — NetworkCallback-এর import কোথাও নেই)।
- এখানে কম্পাইল করা হয়নি — প্রমাণ শুধু পরের সবুজ **extract-triggered** GitHub Actions বিল্ড + Diagnostics #36।

## Patch 59 টেস্ট করার তালিকা (ফোনে — Diagnostics #36)
1. **সঠিক রানের APK ইনস্টল করতে হবে:** extract-triggered রান সবুজ হলে তার Artifact `CloneLab-debug-apk` ডাউনলোড করে ইনস্টল করবেন (upload-triggered রান পুরোনো কোড বানায় — P46-র শিক্ষা)।
2. Chamet খুলুন (user 1)। আগের মতো বারবার লঞ্চ/ক্র্যাশ লুপ আর হওয়া যাবে না — :356-এ FATAL EXCEPTION আসা যাবে না। bind ফেল করলেও HookAudit-এ `BActivityThread.handleBindApplication | ERROR | getPackageInfo returned null — bind skipped: package=...` লাইন থাকবে (কোন প্যাকেজ তা জানা যাবে), আর `BActivityThread.createService | ERROR | bind failed, service not created: <package>/<service>` লাইনে সার্ভিসের নাম থাকবে।
3. Machat খুলে Diagnostics নিন: Hook audit-এ CPU summary `cpus=8 files=48 skipped=0 failed=0` হতে হবে; PROFILE FAKE CHECK-এ `core_siblings_list` লাইন PROFILE হতে হবে (মান "0"); Live Trace-এ core_siblings_list-এর NATIVE-ERROR ENOENT আর আসা যাবে না।
4. HookAudit-এ callbacks-এর ERROR লাইনে এখন classloader chain + control ফল থাকবে (`Patch 59 probe: classloader chain: ... | control forName(android.net.ConnectivityManager): found/failed`) — ওটা দেখে বোঝা যাবে loader-ই সমস্যা নাকি শুধু NetworkCallback নেই।
5. Machat-এর toast-এর জন্য আলাদা করে কিছু বদলায়নি এই প্যাচে (toast-এর টেক্সট আগেই স্ক্রিনশটে জানা) — toast দেখলে আগের মতোই toast-এর পরপরই এক্সপোর্ট নিন।

## Patch 58 — toast-এর টেক্সট ধরা + core_siblings_list ফিক্স + callbacks-এর ফেল-ধাপ লগ (2026-12-04)

## কেন
Diagnostics #33 (P57 বিল্ড, Machat ২ ইউজারে) তিনটে ফাঁক দেখিয়েছে, আর আসল ফোনে লগইন ঠিক আছে বলে প্রমাণ হয়েছে সমস্যাটা ক্লোন-নির্দিষ্ট (2026-12-04 ~11:46 EET):
- **toast-এর টেক্সট ধরা পড়েনি।** P55 `Toast.show` + `Toast.makeText` হুক করেছিল, কিন্তু Machat toast বানায় `new Toast()` + `setText()` দিয়ে, makeText দিয়ে নয় — #33-তে makeText লাইন একটাও নেই, আর show()-এর `mText` reflection দুবারই `text-unavailable` পড়েছে। তাই দুটো `Toast.show` লাইন (user 1, 14:35:17.280 + 14:35:24.072) কখন toast দেখালো তা জানা গেলেও, ওটা "Network not stable" ছিল কিনা প্রমাণ হয়নি।
- **callbacks SKIPPED-এর কারণ অদৃশ্য।** `net.ConnectivityManager.callbacks` SKIPPED ("no register*NetworkCallback overload found") — অথচ ক্লাস runtime-এ আছে। `Class.forName` ফেল করেছে নাকি `getMethod` ফেল করেছে, দুটো পথই নীরবে 0 ফেরে — কোন ধাপ ফেল করলো লগে নেই। P57-র রিপোর্টে "Android 15/16-এ OK হতেই হবে" বলা হয়েছিল — ভুল প্রমাণিত হয়েছে।
- **core_siblings-এর আসল কারণ পাওয়া গেছে।** অ্যাপ `topology/core_siblings_list` খোলে, `core_siblings` নয় — native রুল prefix-ম্যাচ করে target বানায় `..._core_siblings_list`, কিন্তু Java দিক শুধু mask ফাইল `fake_sys_cpuN_topology_core_siblings` বানায় (BActivityThread.java:2359)। _list ফাইলটা কখনো বানানোই হয়নি, তাই ৮ বার ENOENT (user 1), অথচ Java সেলফ-চেক mask পড়ে 01 PROFILE বলে। P55-র স্ট্যাটিক দাবি (native আর Java পাথ "হুবহু একই স্ট্রিং") ভুল ছিল — ফোনের `redirectTarget` লাইন `_list` suffix প্রমাণ করে। আসল ফোনে ওই ফাইল আছে, ক্লোনে ENOENT — অ্যাপের চোখে এটা একটা কংক্রিট পার্থক্য।

## কী বদলানো হয়েছে (file:line)
- **`BActivityThread.java` — `installPatch55ToastHooks()` + `logPatch58SetText()` (নতুন):** `Toast.setText(CharSequence)` আর `Toast.setText(int)` — দুটো overload-ই Pine হুক (afterCall, log-only), makeText-এর মতোই প্যাটার্ন। CharSequence হলে টেক্সট, int হলে `resId=N` (স্ট্রিং কখনো resolve করা হয় না)। Live Trace-এ `api=Toast.setText`, `source=BY_DESIGN`, সঙ্গে timestamp; setText নিজে throw করলে `ok=false` + exception-এর simple নাম। নতুন HookHealth কী `net.Toast.setText` (OK/FAILED, makeText/show-এর মতোই)। শুধু toast-এর টেক্সটই লগ হয় — আর কিছু নয়।
- **`BActivityThread.java` — `installPatch55NetworkCallbackHooks()` + `hookPatch55CallbackRegistration()`:** প্রতিটা ফেল-ধাপ এখন আলাদা HookAudit ERROR লাইন লেখে (ধাপের নাম + exception-এর simple নাম): (a) `Class.forName("android.net.NetworkCallback")` ফেল করলে `Pine.ConnectivityManager.callbacks | ERROR | Class.forName(android.net.NetworkCallback) failed: <SimpleName>`; (b) `ConnectivityManager.getMethod(<overload>)` ফেল করলে `Pine.ConnectivityManager.<methodName> | ERROR | getMethod failed: <SimpleName>`। SKIPPED আচরণ একই আছে (একই HookHealth শাখা, একই মেসেজ), callback কখনো wrap করা হয় না।
- **`BActivityThread.java` — `redirectCpuFreqFiles()` (একমাত্র আচরণ-বদল, শুধু যোগ করা):** প্রতি CPU-তে ৬ষ্ঠ ফাইল `{"topology/core_siblings_list", String.valueOf(cpu) + "\n"}` — no-SMT কোরের sibling list শুধু নিজের নম্বর (cpu0 → "0", cpu7 → "7")। ফেক ফাইলের নাম `fake_sys_cpuN_topology_core_siblings_list` — native রুল আগে থেকেই এই target-ই ধরত, এখন ফাইলটা সত্যিই থাকবে। `skipped += 5` → `skipped += 6` (maxFreq < 0 হলে পুরো CPU skip); summary এখন ৮ CPU-তে `files=48`। আসল ফাইল ফোনে না থাকলে আগের মতোই skip (fail-open) — কিছু conjure করা হয় না। আগের ৫ ফাইলের আচরণ একই আছে; native prefix-match লজিক ছোঁয়া হয়নি।
- **`ProfileFakeCheck.java` — `FILE_CHECKS`:** `"/sys/devices/system/cpu/cpu0/topology/core_siblings_list"` যোগ (cpu0-র জন্য প্রত্যাশিত মান "0") — PROFILE FAKE CHECK-এ এখন _list ফাইলের generated মানও দেখা যাবে।
- **`HookHealth.java`:** নতুন EXPECTED রো `{"Network", "net.Toast.setText", "not attempted yet"}` (net.Toast.makeText-এর পরেই)।
- **`LiveTrace.java`:** Patch 55 ডক-স্ট্রিংয়ে Patch 58 বাক্য — Toast.setText-এর api/মান/সীমা (শুধু toast টেক্সট, আর কিছু নয়)।

## এই প্যাচ যা স্পষ্ট করে বলে
- **Machat makeText ব্যবহার করে না — setText করে।** #33-তে makeText লাইন শূন্য আর show()-এ text-unavailable — এখন setText লাইনেই toast-এর আসল টেক্সট থাকবে, তখনই প্রমাণ হবে দুটো toast "Network not stable" ছিল কিনা।
- **SKIPPED মানে এখন কোন ধাপ ফেল করেছে তা জানা যাবে।** forName না getMethod — ERROR লাইনে ধাপের নাম থাকবে; P57-র "OK হতেই হবে" প্রতিশ্রুতি ভুল ছিল, এখন আর অনুমান নয়।
- **core_siblings_list-এর ENOENT নাম-অমিল ছিল, পাথ-অমিল নয়।** Java mask ফাইল বানাত, native _list ফাইল চাইত — একটা ফাইল যোগ করলেই মিলে গেল। P55-র স্ট্যাটিক পাথ-তুলনা ভুল ফাইল মিলিয়েছিল (mask বনাম _list)।
- **এই প্যাচের একমাত্র আচরণ-বদল core_siblings_list ফাইল যোগ করা।** বাকি সব log-only — কোনো হুক/ফেক/ফিচার বন্ধ করা হয়নি, কিছু সরানো হয়নি।

- মার্কার: `logPatch58SetText` + `Toast.setText` হুক BActivityThread.java-তে; `core_siblings_list` BActivityThread.java + ProfileFakeCheck.java-তে; `Class.forName(android.net.NetworkCallback) failed:` + `getMethod failed:` স্ট্রিং; `skipped += 6` + `files=48` summary (computed, হার্ডকোড নয়)।
- বন্ধনী-ব্যালান্স (string/comment বাদ দিয়ে, সঠিক lexer): ছোঁয়া ফাইলে `{}`/`()`/`[]` সমান।
- strings.xml apostrophe স্ক্যান: P58-তে strings.xml ছোঁয়া হয়নি (স্ক্যান প্রযোজ্য নয়)। Kotlin ফাইল ছোঁয়া হয়নি (Kotlin ≤1.4 স্ক্যান প্রযোজ্য নয়)। নতুন direct hidden-API কল ০ (public API + `Class.forName` শুধু — NetworkCallback-এর import কোথাও নেই)।
- এখানে কম্পাইল করা হয়নি — প্রমাণ শুধু পরের সবুজ **extract-triggered** GitHub Actions বিল্ড + toast-এর পরপরই নেওয়া Diagnostics #34।

## Patch 58 টেস্ট করার তালিকা (ফোনে — Diagnostics #34)
1. **সঠিক রানের APK ইনস্টল করতে হবে:** extract-triggered রান সবুজ হলে তার Artifact `CloneLab-debug-apk` ডাউনলোড করে ইনস্টল করবেন (upload-triggered রান পুরোনো কোড বানায় — P46-র শিক্ষা)।
2. Live Trace চালু করে Machat খুলুন। Email login (বা Skip) চাপুন যতক্ষণ "Network not stable" toast না আসে — **toast আসার পরপরই** Diagnostics export নিন (দেরি করলে ring buffer থেকে মুহূর্তটা হারিয়ে যাবে — #31-র শিক্ষা)।
3. Live Trace-এ `Toast.setText` লাইন খুঁজুন — ওই লাইনের টেক্সটই toast-এর আসল টেক্সট (প্রমাণ: "Network not stable" ছিল কিনা)। তার ঠিক আগের ১০–২০ লাইনই কারণ (DNS FAIL / SocketConnect FAIL / validated=false দেখুন)।
4. PROFILE FAKE CHECK-এ `core_siblings_list` লাইন PROFILE হতে হবে (মান "0") — আর Live Trace-এ core_siblings_list-এর NATIVE-ERROR ENOENT আর আসা যাবে না। Hook audit-এ CPU summary `cpus=8 files=48 skipped=0 failed=0` হতে হবে।
5. Hook Health-এ `net.Toast.setText` OK হতে হবে; `net.ConnectivityManager.callbacks` এখনো SKIPPED হলে তার HookAudit ERROR লাইনে ধাপের নাম দেখুন (forName না getMethod)।

## Patch 57 — P56-র বিল্ড-ফিক্স: final ভেরিয়েবলের definite-assignment ভুল (2026-12-04)

## কেন
P56-র extract-triggered বিল্ড ফেল করেছে — `:Bcore:compileDebugJavaWithJavac`, ঠিক ১টা error, আর কিছু নয়: `BActivityThread.java:1501: error: variable networkCallbackClass might already have been assigned` (caret ধরেছে catch ব্লকের `= null` লাইনে)। `BUILD FAILED in 2m 34s`। কারণ: P56-তে ভেরিয়েবলটা `final` দিয়ে ঘোষণা করা হয়েছিল, আর try ব্লকে একবার আর catch ব্লকে আরেকবার মান দেওয়া হয়েছিল — javac-এর definite-assignment নিয়মে একটা `final` লোকাল ভেরিয়েবলে সব পথ মিলিয়ে ঠিক একবারই মান দেওয়া যায়, try-তে সফল হলে catch-এর মান-দেওয়াটা দ্বিতীয়বার হয়ে যায়। আর এই রান P56 কোডেই ফেল করেছে, তাই এটাই আসল extract-triggered রান (upload-triggered রান পুরোনো P55 কোড বানিয়ে সবুজ হতো — বিভ্রান্তিকর, আগের মতোই)। ভালো খবর: P55-র ৫টা import error আর নেই — reflection-পথ কাজ করেছে, শুধু এই একটা নতুন ভুলই বাকি ছিল।

## কী বদলানো হয়েছে (file:line)
- **`BActivityThread.java` — শুধু এই এক ফাইল, `installPatch55NetworkCallbackHooks()`-এর ঘোষণা-অংশটুকু:**
  - `final` বাদ দিয়ে ভেরিয়েবলটা সরাসরি `null` দিয়ে শুরু করা হয়েছে (`Class<?> networkCallbackClass = null;`), তারপর try ব্লকে `Class.forName("android.net.NetworkCallback")` দিয়ে নেওয়া হয়, আর catch ব্লক খালি (কমেন্ট: null-ই থাকে, তাই নিচের আগের SKIPPED শাখাটাই চলে)।
  - বাকি সব হুবহু একই আছে: ৪টা overload-এর হুক, `null` হলে হুক না বসিয়ে আগের `HookHealth.recordSkipped("net.ConnectivityManager.callbacks", ...)` শাখা, `NetworkRequest` import, লগিং — কিছুই বদলায়নি।
- **ছোঁয়া হয়নি:** P55/P56-র আর কোনো আচরণ নয়, নতুন ডায়াগনস্টিক নয়, GMS নয়, core_siblings ফিক্স নয়, build.yml নয়, xCam / C Lab নয়।

## এই প্যাচ যা স্পষ্ট করে বলে
- **Java definite-assignment নিয়ম:** `final` লোকাল ভেরিয়েবলে সব পথ মিলিয়ে ঠিক একবারই মান দেওয়া যায় — try ব্লকে আর catch ব্লকে দুবার মান দেওয়া যায় না। try/catch-এ ঘোষণা করতে হলে `final` ছাড়া `null` দিয়ে শুরু করাই স্ট্যান্ডার্ড প্যাটার্ন।
- **P56-র reflection-ফিক্স ঠিক ছিল।** শুধু ভেরিয়েবল ঘোষণার ধরনটাই ভুল ছিল — ক্লাস খোঁজার পদ্ধতি, হুক, SKIPPED শাখা সব ঠিক আছে।

- মার্কার: `Class<?> networkCallbackClass = null;` BActivityThread.java-তে; আগের final-ঘোষণা প্যাটার্ন কোডে কোথাও নেই (পুরো zip-এ grep-যাচাই); `Class.forName("android.net.NetworkCallback")` এখনো আছে; NetworkCallback-এর import কোডে কোথাও নেই (পুরো zip-এ grep-যাচাই)।
- বন্ধনী-ব্যালান্স (string/comment বাদ দিয়ে, সঠিক lexer): ছোঁয়া ফাইলে `{}`/`()`/`[]` সমান।
- strings.xml apostrophe স্ক্যান: P57-তে strings.xml ছোঁয়া হয়নি (স্ক্যান প্রযোজ্য নয়)। Kotlin ফাইল ছোঁয়া হয়নি (Kotlin ≤1.4 স্ক্যান প্রযোজ্য নয়)।
- এখানে কম্পাইল করা হয়নি — প্রমাণ শুধু পরের সবুজ **extract-triggered** GitHub Actions বিল্ড + toast-এর পরপরই নেওয়া Diagnostics #33।

## Patch 57 টেস্ট করার তালিকা (ফোনে — Diagnostics #33, P55/P56-রটাই)
1. **সঠিক রানের APK ইনস্টল করতে হবে:** extract-triggered রান সবুজ হলে তার Artifact `CloneLab-debug-apk` ডাউনলোড করে ইনস্টল করবেন (upload-triggered রান পুরোনো কোড বানায় — P46-র শিক্ষা)।
2. Live Trace চালু করে Machat খুলুন। Email login (বা Skip) চাপুন যতক্ষণ "Network not stable" toast না আসে — **toast আসার পরপরই** Diagnostics export নিন (দেরি করলে ring buffer থেকে মুহূর্তটা হারিয়ে যাবে — #31-র শিক্ষা)।
3. Live Trace-এ `Toast.show` লাইন খুঁজুন (toast-এর text + সময়) — তার **ঠিক আগের ১০–২০ লাইনই** কারণ (বিস্তারিত: Patch 55-র টেস্ট তালিকা দেখুন)।
4. Hook Health-এ `net.ConnectivityManager.callbacks` OK হতে হবে (Android 15/16-এ ক্লাস আছে) — SKIPPED হলে `Class.forName` ফেল করেছে, তখন তার ERROR লাইনে কারণ দেখুন। Coverage লাইনে `dns=N` দেখুন (N > 0 হতে হবে)।

## Patch 56 — P55-র বিল্ড-ফিক্স: NetworkCallback import → reflection (2026-12-04)

## কেন
P55-র extract-triggered বিল্ড ফেল করেছে — `:Bcore:compileDebugJavaWithJavac`, ৫টা error, সব একটাই symbol: `BActivityThread.java:21` (NetworkCallback-এর import লাইন) আর `:1494/:1496/:1498/:1500` (৪টা `NetworkCallback.class` ব্যবহার) — `cannot find symbol: class NetworkCallback, location: package android.net`। `BUILD FAILED in 2m 15s`। কারণ যাচাই করা: `Bcore/build.gradle:5`-এ `compileSdkVersion 28` — runner-এর SDK 28 android.jar javac-কে `android.net.NetworkCallback` দেয় না (একই ফাইলের `NetworkRequest` import ঠিকই চলে — শুধু এই এক ক্লাসেই সমস্যা)। stub jar-এ ক্লাসটা কেন নেই, সেটা এখান থেকে প্রমাণ হয়নি — কারণ বানানো হয়নি। আর এই রান P55 কোডেই ফেল করেছে, তাই এটাই আসল extract-triggered রান (upload-triggered রান পুরোনো P54 কোড বানিয়ে সবুজ হতো — বিভ্রান্তিকর, আগের মতোই)।

## কী বদলানো হয়েছে (file:line)
- **`BActivityThread.java` — শুধু এই এক ফাইল:**
  - NetworkCallback-এর import লাইন মুছে দেওয়া হয়েছে (`:21` ছিল)।
  - `installPatch55NetworkCallbackHooks()` (`:1496`): `Class<?> networkCallbackClass` একবার `Class.forName("android.net.NetworkCallback")` দিয়ে নেওয়া হয়, try/catch-এ মোড়া — ক্লাস runtime-এ না থাকলে `null`, তখন ৪টা overload-এর হুক বসে না আর আগের `HookHealth.recordSkipped("net.ConnectivityManager.callbacks", "no register*NetworkCallback overload found on this Android version")` শাখাতেই SKIPPED হয় (একই শাখা, একই মেসেজ — নতুন শাখা নয়)। ক্লাস থাকলে আগের মতোই ৪ overload হুক হয় — হুকের লজিক, লগিং, কিছুই বদলায়নি। `import android.net.NetworkRequest;` যেমন ছিল তেমনই আছে (ওটা কম্পাইল হয়)।
  - এটা প্রজেক্টের নিজের নিয়মই: compile-time-এ না-পাওয়া API শুধু reflection-এ — P55-তেই `sun.nio.ch.SocketChannelImpl` একইভাবে `Class.forName` দিয়ে নেওয়া হয়েছিল।
- **ছোঁয়া হয়নি:** P55-র আর কোনো আচরণ নয়, নতুন ডায়াগনস্টিক নয়, GMS নয়, core_siblings ফিক্স নয়, build.yml নয়, xCam / C Lab নয়।

## এই প্যাচ যা স্পষ্ট করে বলে
- **Runtime-এ ক্লাসটা আছে।** `android.net.NetworkCallback` Android 15/16-এ আছে (ConnectivityManager.registerNetworkCallback ওটাই নেয়) — তাই ফোনে `Class.forName` পাবে; শুধু SDK 28 stub jar-ই javac-কে দেয় না।
- **SKIPPED মানে হুক বসেনি — ফেল নয়।** ফোনে ক্লাস না থাকলে (অন্য Android ভার্সন) callback হুকগুলো সৎভাবে SKIPPED হয়, আগের শাখাতেই — আর ওই চ্যানেলের লাইন না থাকাটাই সঠিক।

- মার্কার: `Class.forName("android.net.NetworkCallback")` BActivityThread.java-তে; NetworkCallback-এর import কোডে কোথাও নেই (পুরো zip-এ grep-যাচাই)।
- বন্ধনী-ব্যালান্স (string/comment বাদ দিয়ে, সঠিক lexer): ছোঁয়া ফাইলে `{}`/`()`/`[]` সমান — BActivityThread.java (P55 আসল ফাইলের সঙ্গেও একই অফসেট — stripper-এর artifact, এডিটের নয়)।
- strings.xml apostrophe স্ক্যান: P56-তে strings.xml ছোঁয়া হয়নি (স্ক্যান প্রযোজ্য নয়)। Kotlin ফাইল ছোঁয়া হয়নি (Kotlin ≤1.4 স্ক্যান প্রযোজ্য নয়)।
- এখানে কম্পাইল করা হয়নি — প্রমাণ শুধু পরের সবুজ **extract-triggered** GitHub Actions বিল্ড + toast-এর পরপরই নেওয়া Diagnostics #33।

## Patch 56 টেস্ট করার তালিকা (ফোনে — Diagnostics #33, P55-রটাই)
1. **সঠিক রানের APK ইনস্টল করতে হবে:** extract-triggered রান সবুজ হলে তার Artifact `CloneLab-debug-apk` ডাউনলোড করে ইনস্টল করবেন (upload-triggered রান পুরোনো কোড বানায় — P46-র শিক্ষা)।
2. Live Trace চালু করে Machat খুলুন। Email login (বা Skip) চাপুন যতক্ষণ "Network not stable" toast না আসে — **toast আসার পরপরই** Diagnostics export নিন (দেরি করলে ring buffer থেকে মুহূর্তটা হারিয়ে যাবে — #31-র শিক্ষা)।
3. Live Trace-এ `Toast.show` লাইন খুঁজুন (toast-এর text + সময়) — তার **ঠিক আগের ১০–২০ লাইনই** কারণ (বিস্তারিত: Patch 55-র টেস্ট তালিকা দেখুন)।
4. Hook Health-এ `net.ConnectivityManager.callbacks` OK হতে হবে (Android 15/16-এ ক্লাস আছে) — SKIPPED হলে `Class.forName` ফেল করেছে, তখন তার ERROR লাইনে কারণ দেখুন। Coverage লাইনে `dns=N` দেখুন (N > 0 হতে হবে)।

## Patch 55 — Machat "Network not stable" toast: শুধু মাপা, কিছু বদলানো হয়নি (2026-12-04)

## কেন
Machat (com.matchu.machat) email login-এ "Network not stable" toast আসে — আর সব বাতিল হয়ে গেছে, প্রমাণসহ:
- **GMS ক্র্যাশ নয়** — Diagnostics #32-তে FATAL ০, GMS প্রসেস একবারও চালু হয়নি (virtual GMS বন্ধ)।
- **ডেটা নয়** — CloneLab-এর Clear data দেওয়ার পরও একই toast (সব ক্লোন মুছে ফ্রেশ শুরু)।
- **মোবাইল নেটওয়ার্ক নয়** — GSM off, শুধু WiFi-তেও একই toast।
- **নেটওয়ার্ক নয়** — Machat-এর NetEase/Adjust/Firebase ট্রাফিক চলছে, connect সব errno=115 (async-normal), আসল ব্যর্থতা নেই।
- **প্রোফাইল দেশ নয়** — বাংলাদেশ প্রোফাইল করেও একই toast (KR/Helsinki মিসম্যাচ তত্ত্ব বাতিল)।
- **ইমেইল-লগইন রিকোয়েস্ট নয়** — Machat-এর "Skip" (লগইন না করে ঢোকা) চাপলেও একই toast।
তাই ব্যর্থতাটা অ্যাপের নিজের নেটওয়ার্ক-চেক বা লগইনের আগের কোনো সাধারণ গেটে — আর সেটা এখনকার হুক দেখতে পায় না (OkHttp অ্যাপের dex-এ, TLS এনক্রিপ্টেড, hostname দেখা যায় না)। ব্যবহারকারীর নির্দেশ (2026-12-04): **শুধু মাপা — কোনো হুক বন্ধ/বদল/খোলা নয়, আগে সমস্যা আর পথ ধরতে হবে; toast-এর মুহূর্তে কোন নেটওয়ার্ক কল হয়, সেটা লগে আসতে হবে; কোনো কিছু কোনো কিছুর জন্য সমস্যা করলেও সেটা লগে আসতে হবে।**

## কী বদলানো হয়েছে (file:line)
- **`BActivityThread.java` — নতুন `installPatch55NetworkDiagnostics` (`:1037`, call site `:442`, `handleBindApplication`-এ `fakeWlanMac()`-এর পর, try/catch + HookHealth `net.Patch55Diagnostics`):** ৬টা installer — সব log-only, কোথাও `setResult`/`setThrowable` নেই, প্রতিটা hook body try/catch-এ মোড়া, install ফেল করলে `HookAudit` ERROR লাইন + HookHealth FAILED, per-call ফেল করলে Live Trace ERROR লাইন।
  - **Toast timing (`installPatch55ToastHooks`, `:1164`):** `Toast.show()` + দুই `Toast.makeText` overload-এ Pine hook (afterCall) — toast-এর text + timestamp লগ হয় (`Toast.show` / `Toast.makeText`, BY_DESIGN)। makeText text সরাসরি argument থেকে পড়ে (int overload-এ শুধু `resId=N` — স্ট্রিং resolve করা হয় না); show() `mText` ফিল্ড reflection-এ পড়ে (`readToastText`, `:1246`), ফিল্ড না থাকলে `text-unavailable`। show()/makeText নিজে throw করলে `ok=false` + exception-এর নাম।
  - **Java Socket connect (`installPatch55SocketHooks`, `:1275` + `installPatch55SocketChannelHook`, `:1343`):** `java.net.Socket.connect` দুই overload + `sun.nio.ch.SocketChannelImpl.connect`-এ Pine hook (afterCall) — `Net.SocketConnect`, value শুধু `host:port`, সাফল্য/ব্যর্থতা + exception-এর নাম। Pine afterCall throw-এর পরেও চলে (frame-এ throwable থাকে — pine-core `Pine.java handleCall` থেকে যাচাই করা), তাই একটাই afterCall দুটো কেস ধরে। libcore-র ১-arg connect() ২-arg overload-কে ডাকে, তাই একটা ১-arg কল দুবার লগ হয় (`x2 calls`-এ fold হয়)। `getHostString()` DNS trigger করে না, তাই লগিং connect-কে ধীর করে না।
  - **ConnectivityManager (`installPatch55ConnectivityManagerHooks`, `:1382` + `installPatch55ConnectivityMethod`, `:1398`):** `getActiveNetwork` / `getNetworkCapabilities` / `getActiveNetworkInfo` / `getNetworkInfo(int)`-এ Pine hook (afterCall, ১/সেকেন্ড per method) — value: active network id, `validated=.. internet=.. wifi=.. cellular=.. vpn=..`, বা `connected=.. available=.. type=..`; null result `null` হিসেবে লগ হয় (toast-এর ক্ষেত্রে সেটাই আকর্ষণীয় কেস: কোনো active network / capabilities নেই)। `registerDefaultNetworkCallback` / `registerNetworkCallback` ৪ overload-এ beforeCall হুক (`installPatch55NetworkCallbackHooks`, `:1491`) — শুধু registration-এর ঘটনা (method নাম + timestamp); callback object কখনো wrap করা হয় না (wrap করলে unregister মিলত না — আচরণ বদলাত)।
  - **Java DNS (`installPatch55DnsHooks`, `:1065`):** static `InetAddress.getByName` / `getAllByName`-এ Pine hook (afterCall) — `Net.Dns.getByName` / `Net.Dns.getAllByName`, value `<hostname> -> <ip>` (getAllByName: সর্বোচ্চ ৩ IP, কমা-বিচ্ছিন্ন) বা `<hostname> FAIL <exception>`। `getHostAddress()` lookup করে না, তাই লগিং recurse করে না।
- **`NativeIOHook.cpp` — native `getaddrinfo` DNS লগিং (`my_getaddrinfo`, `:1789`; `traceGetaddrinfo`, `:1735`; `eaiName`, `:1705`; `g_entries`-এ `:1941`):** GOT হুক, my_connect-এর আদলে — real ফাংশন আগে ডাকা হয়, errno বাঁচিয়ে লগ, errno ফিরিয়ে আসল result হুবহু ফেরত। Value: `<hostname> -> <প্রথম IP>` (IPv4/IPv6, `inet_ntop`, stack বাফার) বা ব্যর্থতায় `<hostname> EAI_<NAME>` (EAI_SYSTEM-এ errno-ও)। `gai_strerror` ইচ্ছা করে ব্যবহার করা হয়নি (ওটা prose ফেরে, `EAI_` টোকেন নয়)। node==null হলে service লেবেল হয়। Sample key `NativeIO.getaddrinfo|<hostname>`, ১/সেকেন্ড per hostname, একই ২০০০/process cap। `real_getaddrinfo` null হলে একবার lazy dlsym চেষ্টা, তাও না হলে EAI_SYSTEM + একটাই ERROR লাইন (`real==null`)। `#include <netdb.h>` যোগ হয়েছে (আগে ছিল না)। Coverage লাইনে `dns=N` যোগ হয়েছে (`:2414`, `conn` আর `gif`-এর মাঝে — truncate হলে `gif` হারায়, `dns` নয়)।
- **`NativeIOHook.cpp` — `NativeIO.redirectTarget` (`traceRedirectTarget`, `:386`; call site `traceOpen`-এ `:424`):** failed redirected open-এ একটা অতিরিক্ত লাইন — NATIVE-ERROR লাইনের `path -> fake` value প্রতিটা অর্ধেক ৪৮ অক্ষরে কাটে, তাই এই লাইনে FULL redirect target পাথ একা থাকে (১২০ অক্ষরের বেশি হলে tail, সামনে `...`)। শুধু failed redirected open-এ (core_siblings ENOENT-গুলো, প্রতিটা open নয়)। Sample key আলাদা (`NativeIO.redirectTarget|<orig path>`), একই ২০০০/process cap।
- **`NativeIOHook.h` (`:39–43`) + `BoxCore.cpp` (`:342`, `:354–355`, `:400–401`):** getaddrinfo-র HookHealth রেকর্ড (OK / SKIPPED শাখা)।
- **`HookHealth.java`:** নতুন EXPECTED রো — `native.NativeIOHook.getaddrinfo` (`:182`), `net.Patch55Diagnostics` + Toast/Socket/SocketChannel/ConnectivityManager/callbacks (`:203–217`), `net.Dns.getByName` / `net.Dns.getAllByName` (`:224–225`); `NATIVE_IO_HOOK_GETADDRINFO_KEY` (`:292`) + refresh (`:692`)।
- **`LiveTrace.java` — HEADER (`:115–116`, `:119–121`):** নতুন api-গুলোর ডক — value ফরম্যাট, sampling, আর কখনো-লগ-হয়-না তালিকা (query value, header, body, টোকেন, কুকি, পাসওয়ার্ড)।
- **ছোঁয়া হয়নি:** কোনো হুক/ফেক/ফিচার বন্ধ, বদল বা খোলা হয়নি — GMS no-EMPTY exception নেই, virtual GMS-এ কিছু নেই, core_siblings-এর redirect আচরণে কিছু নেই, vcam ফিক্স নেই, MITM/TLS interception নেই, build.yml নেই, xCam / C Lab নেই, NewsBot নেই, Live Trace sampling/cap বদলায়নি।

## এই প্যাচ যা স্পষ্ট করে বলে
- **core_siblings-এর পাথ-তত্ত্ব স্ট্যাটিক পড়ায় মৃত।** Native target আর Java সেলফ-চেকের resolved পাথ হুবহু একই স্ট্রিং — `/data/user/0/com.clonelab.app/blackbox/data/user/0/fake_sys_cpu7_topology_core_siblings` (rule table ধরে হাঁটা হয়েছে: আগে কোনো rule-ই core_siblings পাথের substring নয়, তাই CPU rule-ই মেলে)। Native layer ঠিক সেই ফাইলটাই খুলতে চেয়েছে যেটা Java ডিস্কে যাচাই করেছে (`fakeFileOnDisk`: `isFile() && length() > 0`)। তাহলে ENOENT-এর কারণ পাথের ভিন্নতা নয় — native-open মুহূর্তে ফাইলের অস্তিত্ব/দৃশ্যমানতা (process/timing) — স্ট্যাটিক পড়ায় প্রমাণ করা যায় না। নতুন `redirectTarget` লাইনই ফোনে এটা মীমাংসা করবে: full target সেলফ-চেকের পাথের সঙ্গে অক্ষরে-অক্ষরে মিললে পাথ-তত্ত্ব মৃত, না মিললে ভিন্ন পাথটাই অপরাধী rule-কে নামিয়ে দেবে।
- **Toast-এর text দুই জায়গা থেকে আসে।** makeText-এর text argument থেকে (নির্ভরযোগ্য); show()-এর text `mText` reflection থেকে — Android 11-এর Toast rework-এর পরের ফিল্ড, পুরোনো Android-এ না থাকলে `text-unavailable` (তখন makeText লাইনেই text আছে)।
- **SocketChannel abstract বলে Pine hook করতে দেয় না** (`Pine.hook` সরাসরি `IllegalArgumentException` দেয়) — তাই concrete `sun.nio.ch.SocketChannelImpl` হুক করা হয়েছে (`Class.forName` দিয়ে, compile-time dependency নেই)। ওই ক্লাস না থাকলে (অন্য Android ভার্সনে rename হলে) `net.SocketChannel.connect` সৎভাবে SKIPPED হয়।
- **Native getaddrinfo শুধু /data lib-গুলো দেখে।** GOT patcher-এর scope — framework/libcore DNS (/apex lib, যেমন Java InetAddress) এখানে আসে না; ওটার জন্য আলাদা Pine হুক (`Net.Dns`) আছে। bionic-এর ভেতরের `__getaddrinfo` ইচ্ছা করে হুক করা হয়নি।
- **Sampling-এর সীমা:** ১/সেকেন্ড per hostname/method — এক সেকেন্ডের ভেতর `validated=false → true` ফ্লিপ হলে দুটো লাইন নয়, পরের লাইনে শেষ মানটা দেখাবে (ফ্লিপটা দেখা যাবে, দুবার নয়)।

## নতুন লগ লাইনের উদাহরণ (Live Trace-এ যেমন দেখাবে)
- `10:14:58 | user=0 | pkg=com.matchu.machat | api=Toast.show | source=BY_DESIGN | value=Network not stable, please check` — toast-এর মুহূর্ত (এর ঠিক আগের লাইনগুলোই কারণ)।
- `10:14:57 | user=0 | pkg=com.matchu.machat | api=Net.Dns.getByName | source=BY_DESIGN | value=change-api.netease.im -> 43.152.22.218` — লগইন সার্ভারের hostname (আগে অদৃশ্য ছিল)।
- `10:14:57 | user=0 | pkg=com.matchu.machat | api=NativeIO.getaddrinfo | source=NATIVE-REAL | value=change-api.netease.im -> 43.152.22.218` — একই lookup, native দিক থেকে।
- `10:14:57 | user=0 | pkg=com.matchu.machat | api=Net.SocketConnect | source=BY_DESIGN | value=43.152.22.218:443` — OkHttp-র Java-স্তরের connect (আগে শুধু native connect-এর IP দেখা যেত)।
- `10:14:57 | user=0 | pkg=com.matchu.machat | api=Net.ConnectivityManager.getNetworkCapabilities | source=BY_DESIGN | value=validated=false internet=true wifi=true cellular=false vpn=false` — অ্যাপের নেটওয়ার্ক-চেকের উত্তর (validated=false হলে toast-এর কারণ এখানেই)।
- `10:14:47 | user=0 | pkg=com.matchu.machat | api=NativeIO.redirectTarget | source=NATIVE-ERROR | value=/data/user/0/com.clonelab.app/blackbox/data/user/0/fake_sys_cpu7_topology_core_siblings` — core_siblings ENOENT-এর full target (আগে ৪৮ অক্ষরে কাটা যেত)।
- Coverage লাইনে: `installs=24 rescans=23 scanned=280 patched=112 skipped=0 open=8 openat=1 fopen=10 ioctl=5 dns=3 gif=1` — `dns=N` মানে getaddrinfo হুক বসেছে।

## যাচাই (এখানে — কম্পাইল নয়)
- মার্কার: `installPatch55NetworkDiagnostics` / `installPatch55DnsHooks` / `installPatch55ToastHooks` / `installPatch55SocketHooks` / `installPatch55SocketChannelHook` / `installPatch55ConnectivityManagerHooks` / `installPatch55NetworkCallbackHooks` BActivityThread.java-তে, `my_getaddrinfo` / `traceGetaddrinfo` / `eaiName` / `traceRedirectTarget` / `dns=N` NativeIOHook.cpp-তে, `native.NativeIOHook.getaddrinfo` BoxCore.cpp + HookHealth.java-তে, Patch 55 লাইন LiveTrace HEADER-এ, CHANGES/NOT_DONE Patch 55 সেকশন আছে।
- বন্ধনী-ব্যালান্স (string/comment বাদ দিয়ে, সঠিক lexer): ছোঁয়া ৬ ফাইলে `{}`/`()`/`[]` সমান — BActivityThread.java, HookHealth.java, LiveTrace.java, NativeIOHook.cpp, NativeIOHook.h, BoxCore.cpp।
- Log-only যাচাই: P55 কোডে `setResult`/`setThrowable` **০** (grep-যাচাই); নতুন direct hidden কল **০** (public API + `Class.forName("sun.nio.ch.SocketChannelImpl")` + Toast `mText` reflection, fallback-সহ)।
- strings.xml apostrophe স্ক্যান: সব strings.xml-এ unescaped apostrophe **০** (P55-তে strings.xml ছোঁয়া হয়নি)। Kotlin ফাইল ছোঁয়া হয়নি (Kotlin ≤1.4 স্ক্যান প্রযোজ্য নয়)।
- এখানে কম্পাইল করা হয়নি — প্রমাণ শুধু পরের সবুজ **extract-triggered** GitHub Actions বিল্ড + toast-এর পরপরই নেওয়া Diagnostics #33।

## Patch 55 টেস্ট করার তালিকা (ফোনে — Diagnostics #33)
1. **সঠিক রানের APK ইনস্টল করতে হবে:** extract-triggered রান সবুজ হলে তার Artifact `CloneLab-debug-apk` ডাউনলোড করে ইনস্টল করবেন (upload-triggered রান পুরোনো কোড বানায় — P46-র শিক্ষা)।
2. Live Trace চালু করে Machat খুলুন। Email login (বা Skip) চাপুন যতক্ষণ "Network not stable" toast না আসে — **toast আসার পরপরই** Diagnostics export নিন (দেরি করলে ring buffer থেকে মুহূর্তটা হারিয়ে যাবে — #31-র শিক্ষা)।
3. Live Trace-এ `Toast.show` লাইন খুঁজুন (toast-এর text + সময়) — তার **ঠিক আগের ১০–২০ লাইনই** কারণ। দেখুন: `Net.Dns.getByName` / `NativeIO.getaddrinfo`-তে কোন hostname FAIL হয়েছে কিনা (`EAI_NONAME` / `UnknownHostException`), `Net.SocketConnect`-এ কোনো connect `ok=FAIL` হয়েছে কিনা, আর `Net.ConnectivityManager.getNetworkCapabilities`-এ `validated=false` কিনা।
4. Hook Health-এ দেখুন: `net.Toast.show`, `net.Toast.makeText`, `net.Socket.connect`, `net.SocketChannel.connect`, `net.ConnectivityManager.*`, `net.Dns.getByName`, `net.Dns.getAllByName`, `native.NativeIOHook.getaddrinfo` — সব OK হতে হবে। কোনোটা FAILED/SKIPPED হলে তার ERROR লাইনে কারণ দেখুন (FAILED মানে হুক বসেনি, তাই ওই চ্যানেলের লাইন না থাকাটাই সঠিক)।
5. Coverage লাইনে `dns=N` দেখুন (N > 0 হতে হবে — ০ মানে getaddrinfo হুক কোনো lib-এ বসেনি, DNS দেখা যাবে না)।
6. `NativeIO.redirectTarget` লাইন খুঁজুন (core_siblings ENOENT-এর পাশে) — full target PROFILE FAKE CHECK সেকশনের core_siblings পাথের সঙ্গে অক্ষরে-অক্ষরে মিলছে কিনা দেখুন। মিললে পাথ-তত্ত্ব মৃত; না মিললে ভিন্ন পাথটাই পরের ধাপের সূত্র।
7. **শূন্য/ব্যতিক্রম পড়ার নিয়ম:** toast লাইন না থাকলে Toast হুক বসেনি (Hook Health-এ `net.Toast.show` FAILED/SKIPPED দেখুন) — toast-এর মুহূর্ত ছাড়া আগের লাইনগুলোর মানে বলা যাবে না। `Net.Dns` লাইন থাকলেও `NativeIO.getaddrinfo` লাইন না থাকলে DNS Java দিক দিয়ে গেছে (স্বাভাবিক — libcore /apex-এ) — উল্টোটাও স্বাভাবিক।

## Patch 54 — core_siblings ফিক্স + getPackageInfo-তে আর কখনো EMPTY নয় + PROFILE FAKE CHECK সেলফ-চেক (2026-12-04)

## কেন
Diagnostics #29 (P53 বিল্ড, Machat ৩ ইউজারে) — তিনটে সমস্যা:
- **core_siblings ভাঙা:** `topology/physical_package_id` ৫০ বার NATIVE-REDIRECTED, কিন্তু `topology/core_siblings` ১৬ বার NATIVE-ERROR ENOENT (৮ CPU × ইউজার ১+২) — ফেক ফাইল নেই, অথচ ইনস্টল summary-তে `cpus=8 files=40 skipped=0` (সব ঠিক আছে বলে দাবি)।
- **getPackageInfo অসঙ্গত:** নিজের প্যাকেজ একই audit-এ PROFILE ৭ বার / EMPTY ৩ বার / REAL ১ বার — flag-ভেদে virtual PM-এর উত্তর বদলায়। আর আগের ফোন-২ export-এ Machat vending/gms/facebook ৭১ বার চেয়ে EMPTY পেয়েছে — ওই query-গুলো startup-এ নয়, পরে আসে।
- **ফেকের মান দেখা যায়নি:** P53-র redirect রেজিস্ট্রি হয়েছে (PROFILE লাইন), কিন্তু Machat ওই উইন্ডোতে ফাইলগুলো পড়েনি আর webview/vending/gms চায়নি — তাই generate করা মানগুলো export-এ কোথাও দেখা যায়নি ("generate+modify তো আসলোই না")।
ব্যবহারকারীর নিয়ম (2026-12-04): আর কোনো কিছু ফাঁকা (EMPTY) রাখা যাবে না; নতুন হুকগুলোর generate করা মান প্রোফাইলে দেখাতে হবে।

## core_siblings-এর মূল কারণ (যাচাই করে যা পাওয়া গেছে)
- রেজিস্ট্রি কোড ৫ ফাইলের জন্য হুবহু এক — একই লুপ, একই `writeFakeFile` + `addRedirect`, একই সেকেন্ডে; summary `files=40 skipped=0` মানে লেখা+রেজিস্ট্রি ৪০ বারই throw ছাড়া শেষ হয়েছে।
- Redirect ম্যাচিং যাচাই করা হয়েছে: native `IO::redirectPath` (strstr first-match, রেজিস্ট্রি ক্রমে) আর Java `TrieTree.search` (first-prefix-match) — পুরো rule-তালিকা ধরে হাঁটলে `core_siblings` পাথে শুধু হুবহু ওই rule-ই মেলে; ভুল rule-এ যাওয়ার কোনো পথ নেই। `writeFakeFile`-এর পাথেও কোনো redirect key prefix নয় (fake ফাইলের পাথ `/data/user/0/com.clonelab.app/blackbox/...` — enableRedirect-এর rule-গুলো ক্লোনের প্যাকেজ নামে, হোস্টের নামে নয়)।
- তাহলে ফাইল লেখা+রেজিস্ট্রি ঠিক, কিন্তু প্রথম native open-এ ফাইল নেই — লুপ কখনো ডিস্কে আছে কিনা যাচাই করেনি, তাই অনুপস্থিতিটা তার কাছে অদৃশ্য ছিল। কোডে একটাই নীরব-ক্ষতির পথ আছে: `IOCore.addRedirect`-এর `FileUtils.mkdirs(redirectPath)` fallback — redirect target ফাইলটি না থাকলে ওটা ফাইলের পাথেই একটা DIRECTORY বানিয়ে ফেলে; তারপর ওই পাথে ফাইল আর কখনো বানানো যায় না, প্রতিটা open ENOENT ফেলে, আর কোথাও exception ওঠে না (লুপ তখনো installed গোনে)। এই মেকানিজমটাই ঠিক এই লক্ষণ বানায় — একটা নির্দিষ্ট ফাইল নীরবে হারিয়ে যাওয়া, বাকিরা ঠিক থাকা।
- সৎ সীমা: স্ট্যাটিক কোড-পড়ায় ঠিক কোন ধাপে ফাইলটা হারিয়েছে তা প্রমাণ করা যায়নি (ফোনে reproduce ছাড়া); তাই P54 ওই hazard-টা তুলে দেয় (parent-only mkdirs) + প্রতিটা ফাইল ডিস্কে যাচাই করে (retry + ERROR লাইন + failed কাউন্টার) + সেলফ-চেক দিয়ে ফোনেই খুলে দেখায় — #30-তে ফলাফল প্রমাণ হবে, কারণ-অনুমান নয়।

## কী বদলানো হয়েছে (file:line)
- **`BActivityThread.java` — `redirectCpuFreqFiles` + `fakeFileOnDisk` + সেলফ-চেক কল:** প্রতিটা CPU ফাইল লেখা+রেজিস্ট্রির পর ডিস্কে আছে কিনা যাচাই (exists + length > 0); না থাকলে একবার retry, তারপরও না থাকলে `failed++` + ERROR লাইন (`IOCore.addRedirect(<realPath>)`, value-তে হুবহু fake পাথ) — installed-এ গোনা হয় না। Summary এখন `cpus=8 files=40 skipped=0 failed=0` — `files=` মানে VERIFIED ফাইল (আগে শুধু লেখা+রেজিস্ট্রি কল গুনত)। `fakeFileOnDisk` helper — fake পাথে কোনো redirect key prefix নয়, তাই hooked exists() আসল ফাইলই stat করে। `handleBindApplication`-এ `fakeProcIdentityFiles()`-এর পরেই `ProfileFakeCheck.runAndWrite(getUserId(), packageName)` — fail-open try/catch (সেলফ-চেক ফেল করলে clone start ভাঙে না)।
- **`IOCore.java` — `addRedirect`:** `FileUtils.mkdirs(redirectPath)` → শুধু parent-এর mkdirs। ফাইলের পাথে আর কখনো directory বানানো হবে না। Directory target-গুলো (base enableRedirect rule) আগেই থাকে, তাই তাদের জন্য no-op।
- **`IO.cpp` — `replace()`:** `memset(result, 0, strlen(result))` → `memset(result, 0, result_len)` — আগেরটা fresh malloc-এর uninitialised মেমরি পড়ত (undefined behaviour; reuse করা chunk-এ লম্বা পুরোনো স্ট্রিং থাকলে allocation-এর বাইরে zero লিখত)। redirect machinery-র hardening, core_siblings-এর কারণ হিসেবে দাবি করা হয়নি।
- **`FakeSystemPackages.java` — নতুন `getGenericFakePackageInfo` + `stableHash`:** যেকোনো প্যাকেজ নামের জন্য deterministic plausible PackageInfo — versionCode `10000 + (hash % 90000)`, versionName `1.<a>.<b>`, sourceDir `/data/app/<pkg>-<hash8>/base.apk` (AOSP installed layout), flags=0 (সাধারণ ইনস্টলড অ্যাপ — FLAG_SYSTEM শুধু তিন known ফেকের)। hash = `(packageName + "|" + profile serial).hashCode()` — একই ইউজারে একই প্যাকেজ সবসময় একই ভার্সন পায়, তাই hook, HookAudit আর সেলফ-চেক একমত থাকে। `isFakePackageVersion` এখন generic ফেকও চেনে (exact match → PROFILE)। `build()`-এ flags প্যারামিটার যোগ (৩ known ফেক FLAG_SYSTEM আগের মতো)।
- **`IPackageManagerProxy.java` — GetPackageInfo:** (1) virtual PM null + flag != 0 হলে flag 0 দিয়ে retry — #29-র own-package PROFILE/EMPTY/REAL ফ্লিপের ফিক্স (signatures null থাকে retried রেকর্ডে — PackageManagerCompat শুধু চাওয়া হলেই signature ভরে; null signature-সহ রেকর্ড দেওয়া null (ক্র্যাশ) বা host REAL-এর চেয়ে ভালো)। (2) শেষে generic fake — host-visible fall-through-এর পরেও null হলে `getGenericFakePackageInfo` ফেরে; শুধু null/খালি প্যাকেজ নামেই null ফেরে। ক্রম: virtual PM (flag-0 retry সহ) → known ফেক → host-visible → generic ফেক → null।
- **নতুন `ProfileFakeCheck.java` (`Bcore/.../app/`, পুরো ফাইল):** ক্লোন প্রসেসে clone start-এ চলে — `runAndWrite(userId, ownPackage)`। ফাইল চেক ৮টি: /proc/cpuinfo (Hardware লাইন), /proc/meminfo (MemTotal), /proc/version (প্রথম লাইন), /proc/net/tcp (প্রথম ডেটা লাইন), /system/build.prop (ro.build.fingerprint), cpu0 scaling_cur_freq, cpu0 core_siblings, cpu0 physical_package_id — প্রতিটা `IOCore.redirectPath` দিয়ে resolve করে fake ফাইল পড়ে (Java IO native GOT হুক bypass করে, তাই আসল পাথ খুললে আসল ফাইল পড়ত — resolve+read-ই সঠিক পথ; native open-এর প্রমাণ LiveTrace-র NATIVE-REDIRECTED লাইন)। প্যাকেজ চেক: webview/vending/gms + নিজের প্যাকেজ flags=0 আর flags=64 (GET_SIGNATURES — দুটোই লগ হয়, যাতে flag-ফ্লিপ ধরা পড়ে) — hook-এর হুবহু সিদ্ধান্ত-ক্রম (virtual record → known ফেক → host-visible REAL → generic ফেক → EMPTY)। ফল লেখে `filesDir/diagnostics/profile-fake-check-<userId>.txt` (HookHealth-এর আদলে)। প্রতিটা চেক আলাদা try/catch — কোনো চেক ফেল করলে SKIPPED/FAIL লাইন, কখনো throw নয়।
- **`LogsActivity.kt` — নতুন `buildProfileFakeCheckText()` + `readProfileFakeCheckFile()`:** export-এ নতুন সেকশন `=== PROFILE FAKE CHECK ===` (HOOK AUDIT-এর পর, LIVE TRACE-এর আগে) — প্রতি ইউজারের `profile-fake-check-<userId>.txt` হুবহু জোড়া হয় (buildHookHealthText-এর আদলে); ফাইল না থাকলে "no clone started yet" লাইন। Clear-এ hook-health ফাইলের পাশাপাশি fake-check ফাইলও মোছা হয় (পরের clone start-এ নতুন লেখা হয়)।
- **`LiveTrace.java` — HEADER:** Patch 54 লাইন — verify করা install summary, never-EMPTY getPackageInfo, PROFILE FAKE CHECK সেকশন।

## এই প্যাচ যা স্পষ্ট করে বলে
- **generic ফেক "ইনস্টল আছে" বলে — এটাই ব্যবহারকারীর আদেশের trade-off।** "is X installed?" ব্রাঞ্চ করা অ্যাপ এখন সব X-কেই ইনস্টলড দেখবে (katana-সহ)। P53-তে katana ইচ্ছা করে EMPTY রাখা হয়েছিল; P54-তে ব্যবহারকারী স্পষ্ট নিয়ম দিয়েছেন (কিছুই ফাঁকা নয়), তাই generic ফেকই সঠিক — কিন্তু এটা জেনে রাখা দরকার: ফেক ইনস্টলড-তালিকা নয়, শুধু getPackageInfo-র উত্তর।
- **flag-0 retry-তে signatures null থাকে।** GET_SIGNATURES চেয়ে null signature-সহ PackageInfo পাওয়া — null PackageInfo (ক্র্যাশ) বা host REAL-এর চেয়ে ভালো, কিন্তু signature-নির্ভর অ্যাপের কাছে ধরা পড়তে পারে।
- **generic ফেকের versionName/versionCode (যেমন `1.3.42` / 5-অঙ্কের code) আসল রিলিজের নয়।** (packageName + profile serial)-এর hash থেকে বানানো — শুধু স্থিতিশীলতা আর plausibility-র জন্য। নিজের প্যাকেজে flag-0 virtual lookup সফল হলে আসল ভার্সনই ফেরে; generic শুধু শেষ উপায়।
- **OsStub.stat .prof EMPTY-ই থাকে — ইচ্ছা করেই।** #29-তে ১১ বার .prof ফাইল stat EMPTY — ওই ফাইল virtual space-এ আসলেই নেই; না-থাকা ফাইলকে "আছে" বানালে পরের read-ই ভাঙত (stat true → open ENOENT — আরও খারাপ অসঙ্গতি)। getPackageInfo-র মতো ফেক করা যায় না, কারণ stat-এর উত্তর ফাইলের অস্তিত্বের সত্য — তাই এই একটা জায়গায় EMPTY সঠিক থাকে (NOT_DONE.md Patch 54 দেখুন)।
- **সেলফ-চেক Java IO দিয়ে fake ফাইল পড়ে — native open দিয়ে নয়।** Java IO GOT হুক bypass করে (BActivityThread-এর readSmallFile কমেন্ট), তাই আসল পাথ খুললে আসল ফাইল পড়ত। resolve (IOCore.redirectPath — native হুকেরই rule table) + fake ফাইল পড়া — এই জোড়াই দেখায় native open কী পায়; আর LiveTrace-র NATIVE-REDIRECTED লাইন native দিকের প্রমাণ।
- **ছোঁয়া হয়নি:** vcam provider UID-চেক ফিক্স, DNS/getaddrinfo লগিং, /proc/self/maps, /proc/self/auxv, পাবলিক IP, /dev/__properties__ redirect, LinkProperties, build.yml, xCam / C Lab, NewsBot, Live Trace sampling/cap।

## নতুন লগ লাইনের উদাহরণ (export-এ যেমন দেখাবে)
- `=== PROFILE FAKE CHECK ===` সেকশনে, প্রতি ইউজারে: `PROFILE | /proc/meminfo | MemTotal: 8126464 kB` — meminfo-র generate করা মান (আগে শুধু install লাইন ছিল)।
- `PROFILE | /sys/devices/system/cpu/cpu0/topology/core_siblings | 01` — core_siblings-এর মান (আগে ENOENT ছিল)।
- `PROFILE | getPackageInfo com.google.android.webview flags=0 | versionName=124.0.6562.72 versionCode=656207230 (profile fake)` — WebView ফেকের মান।
- `PROFILE | getPackageInfo com.matchu.machat flags=0 | versionName=... versionCode=... (virtual record)` আর `flags=64` লাইনেও একই ভার্সন — flag-ফ্লিপ ঠিক হয়েছে।
- `PROFILE | getPackageInfo com.facebook.katana flags=0 | versionName=1.x.xx versionCode=xxxxx (generic fake (never EMPTY))` — katana আর EMPTY নয়।
- Hook audit-এ: `IOCore.addRedirect(/sys/devices/system/cpu/cpu*/cpufreq/*) | PROFILE | cpus=8 files=40 skipped=0 failed=0` — `files=` এখন VERIFIED ফাইল। কোনো ফাইল ভেরিফাই না হলে আলাদা ERROR লাইন: `IOCore.addRedirect(/sys/.../core_siblings) | ERROR | fake file missing after write+retry: /data/.../fake_sys_cpu7_topology_core_siblings`।

## যাচাই (এখানে — কম্পাইল নয়)
- মার্কার: `fakeFileOnDisk` / `failed=` / `ProfileFakeCheck.runAndWrite` BActivityThread.java-তে, parent-only mkdirs IOCore.java-তে, `memset(result, 0, result_len)` IO.cpp-তে, `getGenericFakePackageInfo` / `stableHash` FakeSystemPackages.java-তে, flag-0 retry + generic fallback IPackageManagerProxy.java-তে, `ProfileFakeCheck.java` নতুন ফাইল, `buildProfileFakeCheckText` / `PROFILE FAKE CHECK` LogsActivity.kt-তে, Patch 54 লাইন LiveTrace HEADER-এ, CHANGES/NOT_DONE Patch 54 সেকশন আছে।
- বন্ধনী-ব্যালান্স (string/comment বাদ দিয়ে): ছোঁয়া ফাইলগুলোতে `{}`/`()`/`[]` সমান — নিচে স্ক্যান ফল দেখুন।
- Hidden API স্ক্যান: নতুন direct hidden কল **০** — Java-তে শুধু public API + নিজেদের ক্লাস (PackageInfo/ApplicationInfo, File IO, IOCore/BlackBoxCore/BPackageManager — HookAudit-ই আগে ব্যবহার করে); Kotlin-এ শুধু StringBuilder/loop/try-catch (≤1.4); strings.xml ছোঁয়া হয়নি (apostrophe স্ক্যান প্রযোজ্য নয়)।
- এখানে কম্পাইল করা হয়নি — প্রমাণ শুধু পরের সবুজ **extract-triggered** GitHub Actions বিল্ড + Diagnostics #30।

## Patch 54 টেস্ট করার তালিকা (ফোনে — Diagnostics #30)
1. **সঠিক রানের APK ইনস্টল করতে হবে:** extract-triggered রান সবুজ হলে তার Artifact `CloneLab-debug-apk` ডাউনলোড করে ইনস্টল করবেন (upload-triggered রান পুরোনো কোড বানায় — P46-র শিক্ষা)।
2. যেকোনো ক্লোন অ্যাপ (যেমন Machat) খুলুন — সেলফ-চেক clone start-এ চলে। তারপর Diagnostics export নিন।
3. নতুন `=== PROFILE FAKE CHECK ===` সেকশন খুঁজুন (HOOK AUDIT-এর পর): প্রতি ইউজারে ৮ ফাইল লাইন + ৫ প্যাকেজ লাইন, সব PROFILE হতে হবে — বিশেষ করে `core_siblings | 01` (cpu0-র mask) আর `getPackageInfo com.facebook.katana ... (generic fake (never EMPTY))`। কোনো লাইনে EMPTY থাকলে সেটাই বাগ।
4. Hook audit-এ CPU summary: `cpus=8 files=40 skipped=0 failed=0` — `failed=0` হতে হবে; failed > 0 হলে তার ERROR লাইনে হুবহু fake পাথ দেখুন।
5. Live Trace-এ `topology/core_siblings` এখন **NATIVE-REDIRECTED** (আগে NATIVE-ERROR ENOENT) হতে হবে; `IPackageManagerProxy.getPackageInfo` নিজের প্যাকেজে আর EMPTY/REAL ফ্লিপ করবে না (সব PROFILE)।
6. **শূন্য/ব্যতিক্রম পড়ার নিয়ম:** PROFILE FAKE CHECK সেকশনে "no data — no clone started yet" থাকলে ওই ইউজারে এখনো ক্লোন খোলা হয়নি — আগে ক্লোন খুলুন, তারপর Refresh। কোনো ফাইল লাইনে SKIPPED + "no redirect installed" থাকলে ওই redirect ইনস্টল হয়নি (যেমন টেবিলের বাইরে মডেল) — সেলফ-চেকের দোষ নয়, ইনস্টলের তথ্য।

## Patch 53 — প্রোফাইল-সঙ্গত ফেক: WebView/PackageInfo + CPU ফাইল + meminfo + build.prop/version/tcp (ফেক প্যাচ) (2026-12-04)

## কেন
Second-phone export (Machat fingerprint audit, ফাইল `CloneLab-diagnostics__1-b3bb96a3.txt`) — Java API, native property, native open, ioctl, netlink, MediaStore, LinkProperties সব বাতিল হওয়ার পরও যেসব আসল/খালি জায়গা রয়ে গেছে, সেগুলোই এই প্যাচ ফেক করে:
- **WebView getPackageInfo REAL** — হোস্টের আসল WebView ভার্সন ফিরত, যা প্রোফাইলের WebView UA-র সঙ্গে মেলে না।
- **vending / GMS / katana getPackageInfo EMPTY (×71)** — অথচ প্রোফাইল বলে installer=`com.android.vending` — "Play Store ইনস্টল আছে?" আর installer নাম — দুটো উত্তর মেলে না।
- **CPU ফাইল REAL** — `/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq` fopen NATIVE-REAL, `topology/core_siblings` (cpu3..cpu7) open NATIVE-REAL।
- **/proc/meminfo REAL** — হোস্টের RAM সাইজ (প্রোফাইল মডেলের RAM নয়)।
- **EACCES** — `/system/build.prop`, `/proc/version`, `/proc/net/tcp` — ক্লোন প্রসেসে denied, অথচ আসল ফোনে এগুলো world-readable — denial-টাই নিজে একটা অসঙ্গতি।
ব্যবহারকারী সম্ভবগুলো ফেক করতে অনুমোদন দিয়েছেন (Patch 53)। সব জায়গায় fail-open: কোনো ফেক বানাতে না পারলে আগের আচরণই থাকে (REAL/EMPTY/EACCES), কখনো ক্র্যাশ নয়, কখনো নষ্ট কনটেন্ট নয়।

## কী বদলানো হয়েছে (file:line)
- **নতুন `FakeSystemPackages.java` (`Bcore/.../app/`, পুরো ফাইল):** প্রোফাইল-ইঙ্গিত করা সিস্টেম প্যাকেজের ফেক PackageInfo বানায় — `getFakePackageInfo` (`:81`), `isFakePackageVersion` (`:122`), `webViewVersion` (`:147`), `webViewVersionCode` (`:203`)। শুধু এই তিন নাম: `com.google.android.webview` — সবসময়, versionName প্রোফাইলের নিজের UA থেকে পার্স করা Chrome ভার্সন (যেমন Pixel 7a প্রোফাইলে `124.0.6562.72`), versionCode Chromium সূত্রে (`build*100000 + patch*100 + 30` — APKMirror তালিকা দিয়ে যাচাই: 144.0.7559.21 → 755902113/755902110, 142.0.7444.174 → 744417430, 105.0.5195.124 → 519512400, 124.0.6367.37 → 636703733); `com.android.vending` — সবসময় (installer হুক সবসময় vending ফেরে), আসল Play Store রিলিজ (APKMirror-যাচাই): `43.9.17-23 [0] [PR] 700738295`, versionCode `84391700`; `com.google.android.gms` — শুধু DEVICE_TABLE মডেলে (৬টি রো-ই GMS-সহ Google-certified ফোন), আসল GMS রিলিজ (apk.now-যাচাই): `24.20.13 (040400-633713831)`, versionCode `242013013`। রেকর্ডে আছে packageName + versionName + versionCode + ApplicationInfo (FLAG_SYSTEM, enabled, স্ট্যান্ডার্ড AOSP sourceDir)। ইচ্ছা করে নেই: signatures (null — ভুয়া signature না থাকার চেয়ে খারাপ) আর firstInstallTime/lastUpdateTime (0 — ক্লোনে কখনো ইনস্টলই হয়নি)। `com.facebook.katana` ফেক করা হয় না — প্রোফাইল ওটা নিয়ে কিছু বলে না, তাই আগের মতো EMPTY থাকে। কল করা অ্যাপের নিজের প্যাকেজ কখনো এই তিন নামের একটা নয়, তাই নিজের পরিচয় কখনো ফেক হয় না।
- **`IPackageManagerProxy.java` — GetPackageInfo (`:215`):** virtual PM null ফেরার পর, host-visible fall-through-এর আগে `FakeSystemPackages.getFakePackageInfo` ডাকা হয় — WebView আর host-এ leak করে না, vending/GMS আর EMPTY থাকে না। null ফেরলে আগের আচরণ (host-visible → আসল, নইলে null) হুবহু থাকে।
- **`HookAudit.java` — getPackageInfo শাখা (`:694`):** virtual record null হলে আগে সরাসরি `false` (REAL) ফিরত — এখন `FakeSystemPackages.isFakePackageVersion(info)` চেক করে: ফেকের সঙ্গে হুবহু মিললে PROFILE, নইলে REAL (যেমন WebView-তে host fall-through হলে এখনো REAL ধরা পড়ে)।
- **`VirtualUserSettings.java` — CPU_TABLE (`:2523`) + getter (`:2539–2622`):** DEVICE_TABLE/BUILD_TABLE-র আদলে নতুন টেবিল — কলাম: 0 মডেল, 1 প্রতি-CPU max freq kHz (কমা-তালিকা, CPU ক্রমে), 2 min freq kHz, 3 মোট RAM MB, 4 kernel ভার্সন। Getter: `cpuTableRowForModel` (`:2539`), `effectiveCpuCount` (`:2556`), `effectiveCpuMaxFreqKHz` (`:2569`), `effectiveCpuMinFreqKHz`, `effectiveTotalRamMB`, `effectiveKernelVersion` — সব fail-open (অজানা মডেলে 0/-1/null)। ডেটা: max freq **যাচাই করা public chipset spec** (Exynos 1380 4×A78 2.4 + 4×A55 2.0 GHz; Tensor G2 2×X1 2.85 + 2×A78 2.35 + 4×A55 1.8; SD 685 4×A73 2.8 + 4×A53 1.9; SD 8 Gen 2 1×X3 3.36 + 2×A715 2.8 + 2×A710 2.8 + 3×A510 2.0; Helio G85 2×A75 2.0 + 6×A55 1.8; SD 8+ Gen 1 1×X2 3.19 + 3×A710 2.75 + 4×A510 2.0 — সব রো 8 কোর); RAM **যাচাই করা public spec, সাধারণ ভ্যারিয়েন্ট** (A54 8 GB, Pixel 7a 8 GB, Redmi Note 12 8 GB, S23 8 GB, Y17s 4 GB, 11R 8 GB); min freq 400000 kHz আর kernel স্ট্রিং (5.15/5.10/4.19 সিরিজ) **plausible, আসল sysfs dump থেকে পড়া নয়** — NOT_DONE.md Patch 53 দেখুন।
- **`BActivityThread.java` — `fakeProcIdentityFiles` (`:1339–1361`) + ৪ নতুন redirect + `redirectProcVersion` fallback (`:1432`):** পুরোনো /proc/cpuinfo + /proc/version + /sys serial-এর পাশে এখন: `redirectProcMeminfo` (`:1505`, `meminfoContent` `:1524` — MemTotal = টেবিল RAM − 256 MB, বাকি লাইন তার স্থির plausible ভগ্নাংশ: MemFree 1/4, MemAvailable 45%, Cached 1/4, SwapTotal 0); `redirectProcNetTcp` (`:1584`, `tcpContent` `:1607` — Patch 21-র arp/route টেবিলের আদলে: loopback listener + একটা ESTABLISHED এন্ট্রি, local = প্রোফাইল local IP, remote = gateway :443, `ipv4ToProcHex` `:1630`, `gatewayIpFor` `:1618`); `redirectSystemBuildProp` (`:1664`, `buildPropContent` `:1680` — শুধু প্রোফাইলের effective* getter থেকে: fingerprint, model/brand/device/manufacturer/product, release, build id, incremental, type, tags, user, host, serial); `redirectCpuFreqFiles` (`:1730` — প্রতি CPU-তে ৫ ফাইল: `cpufreq/scaling_cur_freq` (min+max-এর মাঝামাঝি), `cpuinfo_max_freq`/`cpuinfo_min_freq` (টেবিল মান), `topology/core_siblings` (single-bit mask — ARM-এ SMT নেই, তাই প্রতিটি CPU নিজেরই sibling), `topology/physical_package_id` (0) — শুধু ফোনে আসলে আছে এমন পাথ redirect হয়, না থাকলে skip, কখনো conjure নয়; গ্রুপে একটাই summary PROFILE লাইন `cpus=N files=M skipped=K`, যাতে HookAudit ভরে না যায়)। `redirectProcVersion`-এ নতুন নিয়ম: আসল ফাইল পড়া গেলে আগের মতো আসল kernel token থাকে; পড়া না গেলে (second-phone-এ EACCES) টেবিলের kernel দিয়ে ফেক বানানো হয় — টেবিলে kernel না থাকলেই শুধু পুরোনো skip (BY_DESIGN) থাকে, অর্থাৎ denial তখনই থাকে যখন ফেক বানানোর মতো তথ্যই নেই।
- **`LiveTrace.java` — HEADER (`:115`):** Patch 53 লাইন — নতুন ফেকগুলো export-এ PROFILE / NATIVE-REDIRECTED হিসেবে দেখাবে, আর ইনস্টল লাইন `IOCore.addRedirect(...)` PROFILE (Hook audit-এ)।
- **ছোঁয়া হয়নি:** LinkProperties, build.yml, xCam / C Lab, NewsBot, Live Trace sampling/cap কিছু নয়; vcam provider UID-চেক ফিক্স আর DNS/getaddrinfo লগিং — আলাদা Patch 54+ প্রার্থী, এখানে নেই।

## এই প্যাচ যা স্পষ্ট করে বলে
- **WebView versionCode-র variant (শেষ ২ ডিজিট) একটা ধ্রুবক (30), আসল build-এর variant নয়।** Chromium সূত্র (build×100000 + patch×100 + variant) APKMirror-যাচাই, কিন্তু variant ABI/API ভেদে 10–40 বদলায় আর UA থেকে জানা যায় না — তাই 30 একটা plausible ধ্রুবক (NOT_DONE.md Patch 53 দেখুন)।
- **meminfo-র MemFree/MemAvailable স্থির মান, লাইভ নয়।** আসল kernel প্রতি মুহূর্তে বদলায়; এই ফেক শুধু MemTotal-টাই প্রোফাইল-সঠিক দেয়, বাকি লাইন স্থির plausible ভগ্নাংশ — হোস্টের আসল মোট RAM দেখানোর চেয়ে এটাই ভালো, কিন্তু "লাইভ মেমরি" নয়।
- **scaling_cur_freq স্থির মাঝামাঝি মান।** আসল ফোনে এটা প্রতি মুহূর্তে বদলায়; ফেক min আর max-এর মাঝখানের একটা মান দেয় — সীমার ভেতরে থাকা মানই এখানে প্রমাণ, লাইভ ওঠানামা নয়।
- **katana এখনো EMPTY — ইচ্ছা করেই।** প্রোফাইল Facebook ইনস্টল আছে বলে না, তাই ওটা ফেক করলে "ইনস্টল আছে" বলে মিথ্যা দাবি হতো।
- **getApplicationInfo ফেক করা হয়নি।** শুধু getPackageInfo ফেক — একই প্যাকেজে getApplicationInfo ডাকলে আগের আচরণই থাকে (WebView-তে host-visible fall-through → আসল) — NOT_DONE.md Patch 53 দেখুন।

## নতুন লগ লাইনের উদাহরণ (Live Trace / Hook audit-এ যেমন দেখাবে)
- `09:06:02 | user=0 | pkg=com.matchu.machat | api=IPackageManagerProxy.getPackageInfo | source=PROFILE | value=pkg=com.google.android.webview flags=9216 | PackageInfo{... com.google.android.webview}` — WebView এখন প্রোফাইল ফেক (আগে REAL)।
- `09:06:02 | user=0 | pkg=com.matchu.machat | api=IPackageManagerProxy.getPackageInfo | source=PROFILE | value=pkg=com.android.vending flags=134225984 | PackageInfo{... com.android.vending}` — vending এখন PROFILE (আগে EMPTY)।
- `09:06:02 | user=0 | pkg=com.matchu.machat | api=IPackageManagerProxy.getPackageInfo | source=PROFILE | value=pkg=com.google.android.gms flags=0 | PackageInfo{... com.google.android.gms}` — GMS এখন PROFILE (আগে EMPTY)।
- `09:06:15 | user=0 | pkg=com.matchu.machat | api=NativeIO.fopen | source=NATIVE-REDIRECTED | value=/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq -> /data/.../fake_sys_cpu0_cpufreq_scaling_cur_freq` — CPU ফাইল এখন redirect (আগে NATIVE-REAL)।
- `09:06:15 | user=0 | pkg=com.matchu.machat | api=NativeIO.fopen | source=NATIVE-REDIRECTED | value=/proc/meminfo -> /data/.../fake_proc_meminfo` — meminfo এখন redirect (আগে NATIVE-REAL)।
- `09:06:02 | user=0 | pkg=com.matchu.machat | api=NativeIO.access | source=NATIVE-REDIRECTED | value=/system/build.prop -> /data/.../fake_system_build_prop` — build.prop এখন সার্ভ হয় (আগে EACCES)।
- `09:06:02 | user=0 | pkg=com.matchu.machat | api=IOCore.addRedirect(/sys/devices/system/cpu/cpu*/cpufreq/*) | source=PROFILE | value=cpus=8 files=40 skipped=0` — CPU redirect ইনস্টল (summary লাইন)।

## যাচাই (এখানে — কম্পাইল নয়)
- মার্কার: `FakeSystemPackages` / `getFakePackageInfo` / `webViewVersionCode` নতুন ফাইলে, `FakeSystemPackages.getFakePackageInfo` IPackageManagerProxy.java-তে, `isFakePackageVersion` HookAudit.java-তে, `CPU_TABLE` / `effectiveCpuMaxFreqKHz` / `effectiveTotalRamMB` / `effectiveKernelVersion` VirtualUserSettings.java-তে, `redirectProcMeminfo` / `redirectProcNetTcp` / `redirectSystemBuildProp` / `redirectCpuFreqFiles` / `meminfoContent` / `tcpContent` / `buildPropContent` / `ipv4ToProcHex` BActivityThread.java-তে, Patch 53 লাইন LiveTrace HEADER-এ, CHANGES/NOT_DONE Patch 53 সেকশন আছে।
- বন্ধনী-ব্যালান্স (string/comment বাদ দিয়ে): ছোঁয়া ফাইলগুলোতে `{}`/`()`/`[]` সমান — নিচে স্ক্যান ফল দেখুন।
- Hidden API স্ক্যান: নতুন direct hidden কল **০** — Java-তে শুধু public API (`PackageInfo`/`ApplicationInfo` field, `Build`-getter, `File` IO) + নিজেদের ক্লাস; Kotlin ফাইল ছোঁয়া হয়নি (Kotlin ≤1.4 স্ক্যান প্রযোজ্য নয়), strings.xml ছোঁয়া হয়নি (apostrophe স্ক্যান প্রযোজ্য নয়)।
- এখানে কম্পাইল করা হয়নি — প্রমাণ শুধু পরের সবুজ **extract-triggered** GitHub Actions বিল্ড + Diagnostics #29।

## Patch 53 টেস্ট করার তালিকা (ফোনে — Diagnostics #29)
1. **সঠিক রানের APK ইনস্টল করতে হবে:** extract-triggered রান সবুজ হলে তার Artifact `CloneLab-debug-apk` ডাউনলোড করে ইনস্টল করবেন (upload-triggered রান পুরোনো কোড বানায় — P46-র শিক্ষা)।
2. Live Trace চালু করে Meto/Machat খুলুন। Hook audit-এ `IOCore.addRedirect(/proc/meminfo)` / `(/proc/net/tcp)` / `(/system/build.prop)` / `(/proc/version)` / `(/sys/devices/system/cpu/cpu*/cpufreq/*)` লাইন খুঁজুন — সব PROFILE হতে হবে (`cpus=8 files=40 skipped=0` — হোস্টে 8 কোর থাকলে)। `/proc/version` লাইনে `(table fallback — real file unreadable)` থাকলে EACCES-ফলব্যাক কাজ করেছে।
3. `IPackageManagerProxy.getPackageInfo` লাইন খুঁজুন — `pkg=com.google.android.webview` PROFILE (আগে REAL), `pkg=com.android.vending` PROFILE (আগে EMPTY), `pkg=com.google.android.gms` PROFILE (আগে EMPTY) হতে হবে। `pkg=com.facebook.katana` EMPTY-ই থাকবে — এটাই সঠিক। WebView লাইনের versionName UA-র Chrome ভার্সনের সঙ্গে মিলছে কিনা Persona view-এর UA লাইনের সঙ্গে মিলিয়ে দেখুন।
4. `NativeIO.fopen` / `NativeIO.__open_2` লাইন খুঁজুন — `/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq`, `/proc/meminfo`, `/system/build.prop`, `/proc/version`, `/proc/net/tcp` এখন **NATIVE-REDIRECTED** (আগে NATIVE-REAL / NATIVE-ERROR) হতে হবে। `core_siblings` লাইনেও NATIVE-REDIRECTED দেখুন।
5. **শূন্য/ব্যতিক্রম পড়ার নিয়ম:** কোনো redirect লাইনে BY_DESIGN + "no CPU table row" থাকলে প্রোফাইল মডেল টেবিলের বাইরে (হাতে-টাইপ করা মডেল) — ফেক ইচ্ছা করেই বসেনি, বাগ নয়। `files=` 40-এর কম + `skipped=` বেশি থাকলে হোস্ট ফোনে ওই CPU ফাইল নেই (যেমন কম কোরের ফোন) — তাও সঠিক আচরণ। WebView লাইন PROFILE কিন্তু versionName UA-র সঙ্গে না মিললে `webViewVersion()` পার্স-ফলব্যাক (124.0.6562.72) চলেছে — হাতে-টাইপ করা UA-র ক্ষেত্রে স্বাভাবিক।
6. পুরোনো অ্যাকাউন্ট এবারও এলে আর এই লাইনগুলো সব PROFILE/NATIVE-REDIRECTED থাকলে — চ্যানেল hardware keybox / নেটওয়ার্ক payload / raw syscall-এর দিকে সরে যায় (NOT_DONE.md Patch 53 দেখুন) — এই প্যাচের ফেকগুলো তখন বাতিল।

## Patch 52 — নেটওয়ার্ক payload: কী host/path-এ যায়, সেটাই দেখা যাবে (শুধু মাপা, কিছু ফেক করা হয়নি) (2026-12-04)

## কেন
Diagnostics #27 (P51 বিল্ড): **netlink প্রমাণসহ বাতিল** (coverage netlink=5, তবু sendmsg/recvmsg লাইন ০) আর **MediaStore বাতিল** (stub প্রমাণিত live, শেয়ার্ড-স্টোরেজ URI ০) — তবু পুরোনো অ্যাকাউন্ট ফিরেছে (ব্যবহারকারী ২০২৬-১২-০৪ নিশ্চিত করেছেন — #23–#26; #27-র রানেও ফিরেছে কিনা সেটা এই প্যাচের প্রমাণ নয়, ফোন-টেস্টে দেখা যাবে)। এখন যা কিছু মাপা যায়, সব মাপা হয়েছে — Java API, native property, native open, ioctl, netlink, MediaStore, LinkProperties। **বাকি একমাত্র অদেখা জায়গা: নেটওয়ার্ক request-এর ভেতরটা (payload)** — Meto প্রথম খোলার সময় সার্ভারে কী পাঠায়, সেটা আজ কেউ দেখেনি। এই প্যাচ সেই payload-এর **ঠিকানাটা** (কোন host, কোন path, কোন method, direct নাকি proxy দিয়ে) মাপে — ভেতরের ডেটা নয়। ব্যবহারকারী এই প্যাচটাকেই second-phone টেস্টের আগে বেছে নিয়েছেন — **second-phone টেস্ট বন্ধ হয়নি, খোলাই আছে** (NOT_DONE.md Patch 52 দেখুন): hardware keybox-কে বাতিল করার একমাত্র বিনামূল্যের চূড়ান্ত টেস্ট ওটাই।

## কী বদলানো হয়েছে (file:line)
- **`ProxyHook.java` — Net.Http (`traceHttp`, `:395`; `select()` wrapper `:334`):** interception point খোঁজার ফল — নতুন hooking framework বানানো হয়নি: CloneLab-এর নিজের `CloneProxySelector.select(URI)`-ই interception point, কারণ HttpURLConnection আর default OkHttp client — দুটোই `ProxySelector.getDefault()`-কে জিজ্ঞেস করে connect-এর আগে (Patch 31-র নকশা)। `select()`-এর সিদ্ধান্ত-অংশ এখন `selectInternal()` (`:340` আশেপাশে), আর wrapper শুধু সিদ্ধান্তের পর `traceHttp` ডাকে — সিদ্ধান্তের আচরণ হুবহু আগের মতো (DIRECT/proxy, fail-open)। লগ হয়: scheme + host + path + `via=profile-proxy` / `via=direct` — `LiveTrace.recordSampled("Net.Http", "BY_DESIGN", ...)` (sample key `Net.Http|host|path`, ১/সেকেন্ড)। **কখনো লগ হয় না:** query string (`getRawQuery()` কোথাও ডাকা হয় না — `?...`-এ লগইন টোকেন বা restore কোড থাকলে সেটা export-এ আসে না), header (Authorization/Cookie), body, টোকেন, কুকি, প্রক্সি credentials।
- **`ProxyHook.java` — Net.HttpURLConnection (`installHttpMethodHook`, `:226`; `install()` থেকে ডাকা `:177`):** method selector-এ পাওয়া যায় না (selector শুধু URI পায়, connection object পায় না) — তাই method-এর জন্য দ্বিতীয়, সরু হুক: framework-এর HttpURLConnection impl-এর `connect()`-এ Pine hook (beforeCall only, log-only, কখনো setResult নয়)। impl ক্লাসের নাম Android ভার্সনভেদে বদলায়, তাই দুটো নাম চেষ্টা করা হয় (`com.android.okhttp.internal.huc.HttpURLConnectionImpl`, তারপর `com.android.okhttp.HttpURLConnectionImpl`); একটাও না পেলে HookHealth-এ SKIPPED (fail-open — ওই রানে method লাইন থাকবে না, Net.Http লাইন থাকবেই)। connection থেকে শুধু public java.net API পড়া হয় (`getRequestMethod()` / `getURL()` / `getHost()` / `getPath()`) — কোনো hidden API নয়, impl-এর field-এ reflection নয়। লগ হয়: `METHOD scheme://host/path` (query/header/body — একই never-লগ তালিকা)। Sample key `Net.HttpURLConnection|method|host|path`, ১/সেকেন্ড। একবারই চেষ্টা হয় প্রতি প্রসেসে (AtomicBoolean guard — recycled প্রসেসে install() আবার চললেও Pine.hook দুবার চেষ্টা হয় না)। HookHealth কী `net.HttpURLConnection.connect` — OK = hook বসেছে (ক্লাস নামসহ), SKIPPED = impl ক্লাস নেই, FAILED = Pine.hook throw করেছে।
- **`NativeIOHook.cpp` — NativeIO.connect (`my_connect` `:1617`, `traceConnect` `:1571`, `real_connect` `:467`, `g_entries` `:1744`):** একই GOT patcher-এ নতুন সিম্বল `connect`। শুধু AF_INET/AF_INET6 লগ হয় (AF_UNIX local IPC-তে নেটওয়ার্ক গন্তব্য নেই, লাইন হয় না)। লগ হয়: `tcp`/`udp` + destination IP:port — IP:port-ই, reverse DNS lookup নেই (lookup নিজেই connection খুলত আর block করতে পারত)। tcp/udp ভেদ `::getsockopt(SO_TYPE)` দিয়ে, সরাসরি libc-তে (getsockopt হুক করা সিম্বল নয় — recursion নেই); getsockopt ফেল করলে kind "?" হয়, লাইন তবু আসে। ফেল করা connect-ও লগ হয় (`errno=ECONNREFUSED` ইত্যাদি — চেষ্টাটাই প্রমাণ)। sampling আগের মতোই — প্রতি (ip, port) ১/সেকেন্ড, একই ২০০০/প্রসেস cap। UDP connect() একই wrapper-এ ধরা পড়ে (connect UDP-তেও চলে — default peer সেট করে), তাই আলাদা UDP হুক লাগেনি। সব fail-open: real null হলে ENOSYS, errno সেভ/রিস্টোর করা হয় (JNI up-call errno বদলে দিতে পারে)।
- **`NativeIOHook.cpp` — coverage লাইনে conn (`:2214`, `:2238`) + aggregate (`:2426`):** `conn=N` = connect GOT slot-এর সংখ্যা; শুধু connect slot বাড়লেও coverage লাইন আসে (নিজের last-value `s_lastConnect`)। ফরম্যাটে conn netlink-এর পরে, gif-এর আগে — ১২০ অক্ষরের cap-এ truncate হলে gif (Patch 49 থেকে জানা) হারায়, নতুন conn নয়। aggregate লাইন (HookHealth install কী, ২৫৬ বাইট buf) পূর্ণ লেবেলেই `connect=N` পায়।
- **`NativeIOHook.h`:** Patch 52 নোট — connect এখন একই GOT patcher-এ, শুধু IP:port লগ হয়।
- **`BoxCore.cpp` — `enableIO`:** নতুন HookHealth কী `native.NativeIOHook.connect` — `recordNativeSymbolHealth(..., "connect")` (`:338`); non-ARM (`:348`) আর libc-hook-বন্ধ (`:392`) শাখায় SKIPPED লাইনও যোগ হয়েছে।
- **`HookHealth.java`:** EXPECTED-এ দুটো নতুন কী — `native.NativeIOHook.connect` (`:181`, "System properties / native" গ্রুপ) আর `net.HttpURLConnection.connect` (`:200`, নতুন "Network" গ্রুপ); `NATIVE_IO_HOOK_CONNECT_KEY` (`:263`) + `refreshNativeIOHookLocked()`-এ connect-এর live লাইন (`:662`) + `putLocked()`-এ এই কী-ও `NATIVE_REASON_MAX` (600) cap পায় (`:489`) — শুধু OK লাইন বদলায়, FAILED/SKIPPED আগের মতোই নিজের কারণ রাখে (P50-র নিয়ম)।
- **`LiveTrace.java` — HEADER + sample-key guard:** `Net.Http` / `Net.HttpURLConnection` / `NativeIO.connect` লাইনের ব্যাখ্যা + coverage লাইনের নতুন ফরম্যাট (`conn=N`) (`:111–114`) — export করা ফাইল নিজেই বোঝা যায়। `recordSampled`-এর flood guard এখন `Net.*` কী-তেও লাগে (`:286–292`) — Net.Http কী per-(host,path) বলে distinct পাথ sample map না বাড়িয়ে overflow aggregate-এ ভাঁজ হয় (api লাইনে অপরিবর্তিত, শুধু sample key ভাঁজ হয়)।
- **ছোঁয়া হয়নি:** কোনো নতুন fake/redirect/block নেই (LOG-ONLY — request আটকানো হয় না, response বদলানো হয় না, proxy আচরণ হুবহু আগের মতো), LinkProperties, build.yml, xCam / C Lab, NewsBot কিছু নয়।

## এই প্যাচ যা স্পষ্ট করে বলে (আগের প্যাচে ভুল বোঝার জায়গা ছিল)
- **Method শুধু HttpURLConnection-এই পাওয়া যায় — OkHttp-তে নয়।** OkHttp-র Request object অ্যাপের dex-এ থাকে, Pine সেটা নির্ভরযোগ্যভাবে হুক করতে পারে না (Patch 31-র class comment-এর একই কারণ) — OkHttp request Net.Http-তে host/path/via-সহ আসবে, method ছাড়া। এটা ফাঁক নয়, নকশা-সীমা — NOT_DONE.md Patch 52 দেখুন।
- **WebView পেজ লোড দুই লাইনের কোনোটাতেই আসে না।** Chromium-এর network stack ProxySelector-কে জিজ্ঞেস করে না (WebView-র proxy আসে `WebViewUserAgentHook.applyProxyOverride` দিয়ে) — তাই WebView-র পেজ লোড Net.Http / Net.HttpURLConnection — কোনোটাতেই লগ হয় না। WebView ট্রাফিক দেখতে চাইলে Chromium-স্তরের হুক লাগবে (NOT_DONE.md Patch 52 দেখুন)।
- **NativeIO.connect লাইন Java stack-এর TCP connect দেখে না।** Java-র `Socket.connect` libcore দিয়ে যায় (/apex lib — GOT patcher-এর /data scope-এর বাইরে), তাই ওই connect-গুলো native লাইনে আসে না — ওগুলো এক ধাপ ওপরে Net.Http / Net.HttpURLConnection-এ host/path হিসেবে আসে। NativeIO.connect ধরে শুধু অ্যাপের নিজের `.so`-র সরাসরি connect() (যেমন native networking / Cronet-জাতীয় lib) আর non-HTTP TCP/UDP।
- **connect লাইনের IP proxy-র IP হতে পারে, origin-এর নয়।** profile proxy দিয়ে গেলে socket-এর immediate destination প্রক্সি — তাই একটা `tcp <proxy-ip>:<port>` লাইন মানেই "Meto সরাসরি ওই সার্ভারে গেছে" নয়। direct বনাম proxied বোঝার চাবি Net.Http-র `via=` লেবেল — দুটো লাইন একসঙ্গে পড়তে হয়।

## নতুন লগ লাইনের উদাহরণ (Live Trace-এ যেমন দেখাবে)
- `18:42:11.203 | user=1 | pkg=com.metokj.meto | api=Net.Http | source=BY_DESIGN | ok=OK | reason=ok | value=https://api.meto.example/v2/account/restore via=direct` — Meto এই host/path-এ HTTP request পাঠিয়েছে (query থাকলে সেটা লাইনে নেই)।
- `18:42:11.204 | user=1 | pkg=com.metokj.meto | api=Net.HttpURLConnection | source=BY_DESIGN | ok=OK | reason=ok | value=POST https://api.meto.example/v2/account/restore` — একই request-এর method (HttpURLConnection হলে)।
- `18:42:11.205 | user=1 | pkg=com.metokj.meto | api=NativeIO.connect | source=NATIVE-REAL | ok=OK | reason=ok | value=tcp 203.0.113.45:443` — native lib সরাসরি এই IP:port-এ TCP connect করেছে (host নাম লাইনে নেই, শুধু IP:port)।
- `18:42:11.206 | user=1 | pkg=com.metokj.meto | api=NativeIO.coverage | source=BY_DESIGN | ok=OK | reason=coverage | value=installs=24 resc=23 scanned=280 patched=112 skipped=0 open=8 openat=1 fopen=10 ioctl=5 netlink=5 conn=3 gif=1` — connect হুক ৩টি slot-এ বসেছে (প্রমাণ)।

## যাচাই (এখানে — কম্পাইল নয়)
- মার্কার: `traceHttp` / `installHttpMethodHook` / `Net.HttpURLConnection` ProxyHook.java-তে, `my_connect` / `traceConnect` / `conn=%d` coverage লাইনে NativeIOHook.cpp-তে, `native.NativeIOHook.connect` BoxCore.cpp + HookHealth.java EXPECTED + refresh-এ, `net.HttpURLConnection.connect` HookHealth.java EXPECTED-এ, LiveTrace HEADER-এ Patch 52 লাইন, CHANGES/NOT_DONE Patch 52 সেকশন আছে।
- বন্ধনী-ব্যালান্স (string/comment বাদ দিয়ে): ছোঁয়া ফাইলগুলোতে `{}`/`()`/`[]` সমান — নিচে স্ক্যান ফল দেখুন।
- Hidden API স্ক্যান: নতুন direct hidden কল **০** — Java-তে শুধু নিজেদের `LiveTrace.recordSampled` + `HookHealth.recordOk/Skipped/Failed` + public `java.net.HttpURLConnection` API + Pine (আগেই ব্যবহৃত); native-তে শুধু libc (`connect/getsockopt/inet_ntop`) + JNI। Kotlin ফাইল ছোঁয়া হয়নি (Kotlin ≤1.4 স্ক্যান প্রযোজ্য নয়), strings.xml ছোঁয়া হয়নি (apostrophe স্ক্যান প্রযোজ্য নয়)।
- এখানে কম্পাইল করা হয়নি — প্রমাণ শুধু পরের সবুজ **extract-triggered** GitHub Actions বিল্ড + Diagnostics #28।

## Patch 52 টেস্ট করার তালিকা (ফোনে — Diagnostics #28)
1. **সঠিক রানের APK ইনস্টল করতে হবে:** extract-triggered রান সবুজ হলে তার Artifact `CloneLab-debug-apk` ডাউনলোড করে ইনস্টল করবেন (upload-triggered রান পুরোনো কোড বানায় — P46-র শিক্ষা)।
2. Live Trace চালু করে **ফ্রেশ Meto** (নতুন ইউজারে নতুন করে ইনস্টল করা — আগের ইউজারের Meto খুললে পুরোনো অ্যাকাউন্ট এমনিতেই আসে, সেটা এই টেস্ট নয়) খুলুন। `=== LIVE TRACE ===`-এ `api=NativeIO.coverage` লাইন খুঁজুন — `conn=N` দেখুন। **N>0 মানে connect হুক Meto-র lib-এ পৌঁছেছে** (প্রমাণ সম্পূর্ণ)। HookHealth-এ `native.NativeIOHook.connect` লাইনেও live সংখ্যা থাকবে (`connect slots patched: N total ...`) আর `net.HttpURLConnection.connect` লাইনে OK (hook বসেছে) নাকি SKIPPED (এই Android ভার্সনে impl ক্লাস নেই) দেখুন।
3. `Net.Http` লাইন খুঁজুন — প্রথম রানে Meto কোন host/path-এ গেছে, `via=` কী (direct / profile-proxy)। তারপর `Net.HttpURLConnection` লাইনে method দেখুন (POST/GET)। **শূন্য পড়ার নিয়ম (P50-র শিক্ষা):** `conn=N>0` + `NativeIO.connect` লাইন ০ থাকলে — হুক বসেছে, Meto-র native lib connect ডাকে না — native-TCP চ্যানেল বাতিল। `Net.Http` লাইন ০ থাকলে দুটো অর্থ হতে পারে — Meto এই রানে Java-stack HTTP ডাকেনি, বা selector-এর বাইরে দিয়ে গেছে (WebView / native stack) — শুধু Net.Http-র শূন্য দিয়ে "Meto নেটওয়ার্কে যায়নি" বলা যায় না; NativeIO.connect লাইনের সঙ্গে মিলিয়ে পড়তে হয়।
4. **endpoint-তালিকা পড়ার নিয়ম (এই প্যাচের আসল ফল):** প্রথম রানে কোনো device-lookup / login / restore-জাতীয় endpoint (যেমন `/v2/account/restore`, `/auth/login`, `/device/check` — path-এর নাম যা-ই হোক, account/device/restore-জাতীয় শব্দ) থাকলে — ওটাই restore mechanism-এর দিকে আঙুল তোলে: Meto খোলার সঙ্গে সঙ্গে সার্ভারকে কিছু জিজ্ঞেস করছে, আর সার্ভারের উত্তরেই পুরোনো অ্যাকাউন্ট ফিরছে (তখন পরের ধাপ: ওই endpoint-এ কী পাঠানো হচ্ছে, সেটা বোঝা — body দেখা যায় না, তাই শুধু endpoint-এর উপস্থিতি + সময়ই প্রমাণ)। শুধু generic host (CDN, analytics, config — যেমন `*.googleapis.com`, `graph.facebook.com`, Firebase-জাতীয়) থাকলে — নেটওয়ার্ক payload সন্দেহ দুর্বল হয়, আর বাকি থাকে hardware keybox / raw syscall / public IP (NOT_DONE.md Patch 52 দেখুন) — তখন second-phone টেস্টই পরের চূড়ান্ত ধাপ।
5. পুরোনো অ্যাকাউন্ট এবারও এলে আর Net.Http / NativeIO.connect লাইনে restore-জাতীয় endpoint না থাকলে — চ্যানেল hardware keybox / raw syscall / public IP-র দিকে সরে যায় (NOT_DONE.md Patch 52 দেখুন)।

## Patch 51 — netlink + MediaStore: ioctl-র পরের দুই অন্ধ জায়গা এখন মাপা যাবে (শুধু মাপা, কিছু ফেক করা হয়নি) (2026-12-04)

## কেন
Diagnostics #26 (P50 বিল্ড): **ioctl প্রমাণসহ বাতিল** — coverage লাইনে `ioctl=5` slot প্যাচ (rescan chain ফোনে কাজ করেছে — HookHealth-এ `ioctl slots patched: 1 total (install-time: 0), libs scanned: 69, libs newly patched: 41, rescans: 8`), তবু `NativeIO.ioctl` / `getifaddrs` / `SIOCGIFHWADDR` লাইন শূন্য — Meto ioctl ডাকেই না। আর পুরোনো অ্যাকাউন্ট #26-র রানেও ফিরেছে (ব্যবহারকারী ২০২৬-১২-০৪ ~০৬:৫৮ EET নিশ্চিত করেছেন — #23, #24, #25, #26 চারবার)। বাকি দুটো অন্ধ জায়গা এই প্যাচে মাপা হবে:
- **(A) NETLINK:** ioctl ছাড়া MAC/IP পড়ার আধুনিক পথ — NETLINK_ROUTE সকেটে RTM_GETLINK (লিংক + হার্ডওয়্যার ঠিকানা) / RTM_GETADDR (ঠিকানা)। P49/P50-র ioctl হুক এটা দেখতে পায় না।
- **(B) MEDIASTORE / CONTENT PROVIDER:** ContentResolver কোয়েরি (`content://media/...`, `content://com.android.externalstorage.documents/...`) binder দিয়ে যায় — ফাইল পাথ নয়, তাই ফাইল redirect আর native-open লগিং কোনোটাই দেখে না। ComponentResolver এখনো NOT_DONE। Meto এখানে টোকেন রাখলে/পড়লে তা uninstall-এর পরেও বাঁচে (ভার্চুয়াল redirect-এর বাইরের শেয়ার্ড স্টোরেজ) আর আজ অদৃশ্য।

## সংশোধন — ব্রিফের একটা ভুল ধরা পড়েছে
ব্রিফে লেখা ছিল "RTM_GETLINK (16)" — এটা **ভুল**: kernel UAPI হেডার (`linux/rtnetlink.h`, এই মেশিনের `/usr/include/linux/rtnetlink.h` দিয়েও যাচাই করা) অনুযায়ী `RTM_NEWLINK=16, RTM_DELLINK=17, RTM_GETLINK=18, RTM_SETLINK=19, RTM_NEWADDR=20, RTM_DELADDR=21, RTM_GETADDR=22, RTM_NEWROUTE=24, RTM_DELROUTE=25, RTM_GETROUTE=26, RTM_NEWNEIGH=28, RTM_DELNEIGH=29, RTM_GETNEIGH=30`। ১৬ হলো reply (NEWLINK), request (GETLINK) হলো ১৮। ডিকোডার ব্রিফের সংখ্যা নয়, হেডারের সংখ্যা ব্যবহার করে — ১৬ দেখলে reply হিসেবে RTM_NEWLINK লেখা হয়, request হিসেবে নয়।

## কী বদলানো হয়েছে (file:line)
- **`NativeIOHook.cpp` — netlink হুক (`my_getifaddrs`-এর পরে, নতুন সেকশন):** একই GOT patcher-এ ৫টি নতুন সিম্বল (`g_entries`-তে `socket` / `sendmsg` / `sendto` / `recvmsg` / `recv`)। `my_socket` শুধু `AF_NETLINK + NETLINK_ROUTE` fd মনে রাখে (সর্বোচ্চ ৬৪, round-robin eviction — netlink সকেট বিরল, তাই টেবিল ট্রাফিকের সঙ্গে বাড়ে না); সাধারণ সকেটে শুধু একটা integer compare খরচ। `my_sendmsg` / `my_sendto` / `my_recvmsg` / `my_recv` — প্রতিটা লগের আগে fd যাচাই করে: (a) টেবিলে আছে কিনা, (b) `::getsockopt(SO_DOMAIN)` এখনো AF_NETLINK কিনা — বন্ধ হওয়া netlink fd TCP সকেট হিসেবে recycle হলে ভুল শ্রেণিবিভাগ হতো, এই যাচাই সেটা আটকায়। `getsockopt`/`if_indextoname` libblackbox.so থেকে সরাসরি libc-তে যায় (libblackbox.so কখনো GOT-প্যাচ হয় না), তাই wrapper-এ recursion হয় না। ডিকোড শুধু প্রথম nlmsghdr-এর হেডার (হাতে memcpy — `linux/netlink.h` NDK-তে থাকার ওপর নির্ভর নেই): টাইপ নাম (দিক অনুযায়ী — request-এ ১৬=RTM_GETLINK, reply-তে ১৬=RTM_NEWLINK; অচেনা টাইপ `RTM_<n>`) + LINK/ADDR/NEIGH হলে ifindex (ifinfomsg/ifaddrmsg/ndmsg — তিনটেতেই index প্রথম u32, nlmsghdr-এর ১৬ বাইটের পর +৪) + `if_indextoname` দিয়ে ইন্টারফেস নাম (না পেলে শুধু index)। attribute, পেলোড, MAC/ঠিকানা কখনো লগ হয় না। ফেল করা send-ও লগ হয় (request টাইপটাই প্রমাণ); recv শুধু বাইট এলে লগ হয় (ফেল করা recv-এ ডিকোড করার reply নেই)। sampling আগের মতোই — প্রতি (api, টাইপ) ১/সেকেন্ড, একই ২০০০/প্রসেস cap। সব fail-open: real null হলে ENOSYS, getsockopt ফেল করলে লাইন নেই (কল চলে আগের মতো)।
- **`NativeIOHook.cpp` — coverage লাইনে netlink (`emitCoverageIfChanged` + `coverageStatus`):** `netlink=N` = sendmsg+sendto+recvmsg+recv slot-এর যোগফল; শুধু netlink slot বাড়লেও coverage লাইন আসে (নিজের last-value)। ১২০ অক্ষরের cap-এ ধরাতে সংক্ষিপ্ত লেবেল — `resc` (= rescans), `gif` (= getifaddrs slot); netlink gif-এর আগে, যাতে সবচেয়ে খারাপ ক্ষেত্রে truncate হলে পুরোনো gif হারায়, নতুন netlink নয়। aggregate লাইন (HookHealth install কী, ২৫৬ বাইট buf) পূর্ণ লেবেলেই `netlink=N` পায়।
- **`NativeIOHook.h`:** Patch 51 নোট — netlink এখন একই GOT patcher-এ, শুধু হেডার লগ হয়।
- **`BoxCore.cpp` — `enableIO`:** নতুন HookHealth কী `native.NativeIOHook.netlink` — `recordNativeSymbolHealth(..., "sendmsg")` (sendmsg এই family-র প্রতিনিধি সিম্বল; চার সিম্বল একই patcher-এ, coverage লাইনের netlink=N চারটির যোগফল)। non-ARM আর libc-hook-বন্ধ শাখায় SKIPPED লাইনও যোগ হয়েছে।
- **`HookHealth.java`:** EXPECTED-এ `native.NativeIOHook.netlink` কী; `NATIVE_IO_HOOK_NETLINK_KEY` + `refreshNativeIOHookLocked()`-এ sendmsg-র live লাইন (শুধু OK লাইন বদলায় — FAILED/SKIPPED আগের মতোই নিজের কারণ রাখে); `putLocked()`-এ এই কী-ও `NATIVE_REASON_MAX` (600) cap পায়।
- **`LiveTrace.java` — HEADER:** `NativeIO.sendmsg/sendto/recvmsg/recv` লাইনের ব্যাখ্যা (শুধু NETLINK_ROUTE, টাইপ সংখ্যাসহ, RTM_GETLINK=18 সংশোধনসহ) + coverage লাইনের নতুন ফরম্যাট (`netlink=N`, `resc`/`gif`) + `ContentProvider.*` লাইনের ব্যাখ্যা।
- **`ContentProviderStub.java` — MediaStore লগিং (`traceProviderCall`, `invoke()` থেকে):** interception point খোঁজার ফল — কোনো নতুন hooking framework বানানো হয়নি: `ContentProviderDelegate` আগেই ক্লোনের acquire করা **সব** provider wrap করে (update() নতুন holder-এ, init() mProviderMap-এ থাকা provider-এ, IActivityManagerProxy অ্যাপের নিজের provider-এ) — আর `media` authority যায় `SystemProviderStub`-এ, বাকি সব `ContentProviderStub`-এ। তাই দুই stub-এর `invoke()`-ই interception point; লগিং একটাই shared static হেল্পার (`ContentProviderStub.traceProviderCall`), SystemProviderStub সেটাই ডাকে। লগ হয়: operation + URI authority + path **শুধু** (row content, column value, selection arg, ফাইল বাইট কখনো নয়)। URI args-এ প্রথম `android.net.Uri` খুঁজে বের করা হয় (position-independent — Android ভার্সনভেদে layout বদলায়, fixProviderArgs-এর শিক্ষা)। `call()`-এ Uri প্যারামিটারই নেই (IContentProvider.call-এ Uri থাকে না), তাই call-এর ক্ষেত্রে মেথড নাম লগ হয়, authority "?"। source: REAL = শেয়ার্ড-স্টোরেজ authority (`media`, `downloads`, `com.android.externalstorage.documents`, `com.android.providers.media.documents`, `com.android.providers.downloads.documents` — ফোনের শেয়ার্ড স্টোরেজ, ভার্চুয়াল redirect-এর বাইরে); BY_DESIGN = বাকি সব provider (কল অপরিবর্তিত পাস হয়)। sampling: প্রতি (operation, authority) ১/সেকেন্ড — কী-র সেট সীমাবদ্ধ (operation × authority), তাই sample map distinct পাথের সঙ্গে বাড়ে না। SystemProviderStub-এ android_id / device-name intercept আগেই return করে, তাই সেগুলো এখানে double-log হয় না (ওদের PROFILE HookAudit লাইন আগেই আছে)। `invoke()`-র try/catch-এ বসানো — সফল কলে ok=true, ফেল করলে ok=false লাইন; logging-এর কোনো ব্যর্থতা কখনো provider কল ফেল করে না।
- **`SystemProviderStub.java` — `invoke()`:** `method.invoke` ঘিরে `ContentProviderStub.traceProviderCall` ডাকা হয় (একই হেল্পার, একই নিয়ম)। এটাই MediaStore পথ — `media` authority এখানে আসে।
- **ছোঁয়া হয়নি:** কোনো নতুন fake/redirect নেই (LOG-ONLY — netlink রেজাল্ট ফেক করা হয়নি, MediaStore রেজাল্ট ফেক করা হয়নি), sampling/cap নীতি অপরিবর্তিত (নতুন লাইন আগের cap-এই গোনা হয়), LinkProperties, build.yml, xCam / C Lab, NewsBot কিছু নয়।

## নতুন লগ লাইনের উদাহরণ (Live Trace-এ যেমন দেখাবে)
- `18:42:11.203 | user=1 | pkg=com.metokj.meto | api=NativeIO.sendmsg | source=NATIVE-REAL | ok=OK | reason=ok | value=RTM_GETLINK ifindex=3 (wlan0)` — Meto netlink-এ লিংক তথ্য চেয়েছে (MAC-টা লাইনে নেই, শুধু চাওয়ার ঘটনা)।
- `18:42:11.204 | user=1 | pkg=com.metokj.meto | api=NativeIO.recvmsg | source=NATIVE-REAL | ok=OK | reason=ok | value=RTM_NEWLINK ifindex=3 (wlan0)` — kernel-এর reply, একই লিংক।
- `18:42:11.205 | user=1 | pkg=com.metokj.meto | api=NativeIO.coverage | source=BY_DESIGN | ok=OK | reason=coverage | value=installs=24 resc=23 scanned=280 patched=112 skipped=0 open=8 openat=1 fopen=10 ioctl=5 netlink=4 gif=1` — netlink হুক ৪টি slot-এ বসেছে (প্রমাণ)।
- `18:42:11.206 | user=1 | pkg=com.metokj.meto | api=ContentProvider.query | source=REAL | ok=OK | reason=ok | value=query content://media/external/images/media` — Meto ফোনের শেয়ার্ড MediaStore পড়েছে (row content লাইনে নেই, শুধু URI)।

## যাচাই (এখানে — কম্পাইল নয়)
- মার্কার: `my_sendmsg` / `my_recvmsg` / `netlinkTypeName` / `decodeNetlinkMsg` / `isNetlinkRouteSocket` NativeIOHook.cpp-তে, `netlink=%d` coverage লাইনে + `coverageStatus` aggregate-এ, `native.NativeIOHook.netlink` BoxCore.cpp + HookHealth.java EXPECTED + refresh-এ, `traceProviderCall` ContentProviderStub.java + SystemProviderStub.java-তে, LiveTrace HEADER-এ Patch 51 লাইন, CHANGES/NOT_DONE Patch 51 সেকশন আছে।
- বন্ধনী-ব্যালান্স (string/comment বাদ দিয়ে): ছোঁয়া ফাইলগুলোতে `{}`/`()`/`[]` সমান — নিচে স্ক্যান ফল দেখুন।
- Hidden API স্ক্যান: নতুন direct hidden কল **০** — Java-তে শুধু নিজেদের `LiveTrace.recordSampled` + public `Uri.getAuthority()/getPath()`; native-তে শুধু libc (`socket/sendmsg/getsockopt/if_indextoname`) + JNI। Kotlin ফাইল ছোঁয়া হয়নি (Kotlin ≤1.4 স্ক্যান প্রযোজ্য নয়), strings.xml ছোঁয়া হয়নি (apostrophe স্ক্যান প্রযোজ্য নয়)।
- এখানে কম্পাইল করা হয়নি — প্রমাণ শুধু পরের সবুজ **extract-triggered** GitHub Actions বিল্ড + Diagnostics #27।

## Patch 51 টেস্ট করার তালিকা (ফোনে — Diagnostics #27)
1. **সঠিক রানের APK ইনস্টল করতে হবে:** extract-triggered রান সবুজ হলে তার Artifact `CloneLab-debug-apk` ডাউনলোড করে ইনস্টল করবেন (upload-triggered রান পুরোনো কোড বানায় — P46-র শিক্ষা)।
2. Live Trace চালু করে Meto খুলুন। `=== LIVE TRACE ===`-এ `api=NativeIO.coverage` লাইন খুঁজুন — `netlink=N` দেখুন। **N>0 মানে netlink হুক Meto-র lib-এ পৌঁছেছে** (প্রমাণ সম্পূর্ণ); তারপর `NativeIO.sendmsg` / `NativeIO.recvmsg` লাইন আছে কিনা দেখুন — `RTM_GETLINK ifindex=3 (wlan0)` থাকলে Meto netlink-এ আসল Wi-Fi MAC চাইছে (MAC-টা লাইনে নেই, শুধু চাওয়ার ঘটনা)। HookHealth-এ `native.NativeIOHook.netlink` লাইনেও live সংখ্যা থাকবে (`sendmsg slots patched: N total ...`)।
3. `ContentProvider.query` লাইন খুঁজুন — `source=REAL` + `content://media/...` থাকলে Meto ফোনের শেয়ার্ড MediaStore পড়ছে; `content://com.android.externalstorage.documents/...` থাকলে SAF documents পথে যাচ্ছে। `query` ছাড়া `openFile`/`insert` লাইনও দেখুন।
4. **শূন্য পড়ার নিয়ম (P50-র শিক্ষা):** `netlink=N>0` + `NativeIO.sendmsg` লাইন ০ থাকলে — হুক বসেছে, Meto netlink ডাকে না — netlink চ্যানেল বাতিল। MediaStore-র শূন্য দুর্বল প্রমাণ: provider stub-এর আলাদা HookHealth কী এই প্যাচে যোগ হয়নি (NOT_DONE.md Patch 51 দেখুন) — তাই `ContentProvider.query` লাইন ০ থাকলে শুধু এটুকু বলা যায় যে Meto এই রানে কোনো provider কোয়েরি করেনি; stub বসেছে কিনা তার পরোক্ষ প্রমাণ হলো একই export-এ **যেকোনো** `ContentProvider.*` লাইন (যেমন settings কোয়েরি) বা provider-সংক্রান্ত HookAudit লাইন থাকা — একটাও না থাকলে stub-ও অপ্রমাণিত থাকে। দুটো চ্যানেলই বাতিল + পুরোনো অ্যাকাউন্ট এবারও এলে — বাকি hardware keybox / নেটওয়ার্ক payload / raw syscall (NOT_DONE.md Patch 51 দেখুন)।
5. পুরোনো অ্যাকাউন্ট এবারও এলে আর netlink/MediaStore লাইনে `NATIVE-REAL`/`REAL` কিছু না থাকলে — চ্যানেল keybox / নেটওয়ার্ক payload / প্রসেসের বাইরের কিছু (NOT_DONE.md Patch 51 দেখুন)।

## Patch 50 — ioctl কভারেজ এখন প্রমাণযোগ্য: লাইভ কাউন্টার + coverage লাইন (শুধু মাপা, কিছু ফেক করা হয়নি) (2026-12-04)

## কেন
Diagnostics #25 (P49 বিল্ড): native tracing কাজ করে (৩১৫ NativeIO লাইন), LinkProperties ১৮/১৮ PROFILE — কিন্তু ioctl/getifaddrs নিয়ে **কিছুই প্রমাণ করা যায় না**: HookHealth-এ দুটোতেই লেখা "0 GOT slots patched at install", export-এ ioctl/getifaddrs লাইন ০, logcat-এ "scanned N libraries" লাইন ০। Meto ioctl ডাকে না, নাকি hook Meto-র lib-এ পৌঁছায়নি — বোঝার কোনো উপায় নেই। আর পুরোনো অ্যাকাউন্ট #25-র রানেও ফিরেছে (ব্যবহারকারী ২০২৬-১২-০৪ নিশ্চিত করেছেন — #23, #24, #25 তিনবার) — তাই এই গর্তটাই এখন প্রধান অজানা। এই প্যাচ hook-এর আচরণ বদলায় না, শুধু তার **কভারেজ দৃশ্যমান** করে।

## তদন্তের ফল — rescan chain সুস্থ, গর্ত শুধু visibility-তে
কোড পড়ে end-to-end যাচাই করা হয়েছে — chain-এ আসল ভাঙন নেই:
- **Install-time scan আছে:** `NativeIOHook::install()` → `doInstallLocked()` → `dl_iterate_phdr(hookCallback, ...)` (NativeIOHook.cpp ~:1690)। Install-সময়ে Meto-র lib এখনো লোড হয়নি, তাই "install-সময়ে 0" **স্বাভাবিক**, বাগ নয়। বাগ হলো health স্ট্রিংটা install-time snapshot, যা আর কখনো আপডেট হয় না।
- **dlopen-only প্যাচ আছে:** `isDlopenOnlyLibPath` (NativeIOHook.cpp:1486) — `/apex/com.android.art/`-এর `libart.so` / `libnativeloader.so`-তে শুধু `dlopen` / `android_dlopen_ext` প্যাচ হয়। libart প্রসেসে সবসময় লোড থাকে, তাই install-সময়ের scan-এই এই দুটো ধরা পড়ে।
- **Rescan আছে:** `my_dlopen` / `my_android_dlopen_ext` (:1234/:1250) আসল dlopen ফেরার পর `NativeIOHook::install()` ডাকে। `System.loadLibrary` → libnativeloader-এর `android_dlopen_ext` দিয়েই যায়, তাই Meto-র lib লোড হলেই rescan হয়। এছাড়া `BActivityThread` থেকে আরও দুটো স্পষ্ট rescan আছে — Xposed মডিউল লোডের পর (:1591) ও Application.onCreate-এর পর (:1764)।
- **ক্লোন lib-এর পাথ ফিল্টারে পড়ে:** ক্লোনের lib থাকে virtual root-এর নিচে (`BEnvironment.getDataLibDir` — `sVirtualRoot/data/user/<id>/<pkg>/lib`, `sVirtualRoot` হোস্টের `/data/...` ডিরেক্টরির নিচে), আর `isDataLibPath` (:1473) `/data/` দিয়ে শুরু হলেই প্যাচ করে (শুধু libblackbox.so বাদ)।
- **Sentinel cache ঠিক আছে:** `findPatched`/`upsertPatched` (:1446/:1453) আগে-প্যাচ-করা lib বাদ দেয়; dlclose-র পর GOT ফিরে গেলে sentinel মেলে না, আবার প্যাচ হয়। `g_entryPatchCounts` (:1322) প্রতিটা scan-এই বাড়ে — শুধু install-এর পর কেউ তা পড়ত না।
- **তাই ফিক্স শুধু visibility:** (a) কাউন্টারগুলো install-এর পর কেউ পড়ত না, (b) `ALOGD("scanned %d libraries")` শুধু logcat-এ যায়, export-এ নয়, (c) HookHealth-এর স্ট্রিং install-সময়ের snapshot।

## কী বদলানো হয়েছে (file:line)
- **`NativeIOHook.cpp` — cumulative কাউন্টার (`:176–190` আশেপাশে):** সব atomic — `s_installCount` (install() কতবার), `s_libsScannedTotal` / `s_libsPatchedTotal` (সব scan মিলিয়ে কত lib দেখা/নতুন প্যাচ হলো), `s_libsSkippedTotal` (dynamic section নেই বলে প্যাচ করা যায়নি — প্রতি lib একবারই গোনা হয়, `g_skippedLibBases` দিয়ে), `s_installRan`, `s_coverageEmitted` (প্রতি প্রসেসে সর্বোচ্চ ৬৪ coverage লাইন)। `g_entryPatchCounts` এখন `std::atomic<int>` — JNI accessor লক ছাড়াই পড়ে। প্রথম scan-এর পর per-symbol কাউন্টের snapshot `g_entryPatchCountsAtInstall`-এ থাকে (`doInstallLocked`, `:1690` আশেপাশে; `s_installRan` release-store-এর আগে লেখা হয়, তাই reader-রা সম্পূর্ণ snapshot দেখে)।
- **`NativeIOHook.cpp` — `coverageStatus(symbol)` (`patchedCount`-এর পর):** live স্ট্রিং বানায়। install() কখনো চলেনি → `"NOT_ATTEMPTED"`; symbol-এর real resolve হয়নি → `"NOT_RESOLVED"`; নইলে per-symbol লাইন — `"real resolved; ioctl slots patched: 5 total (install-time: 0), libs scanned: 47, libs newly patched: 12, rescans: 2, libs skipped: 0"`; symbol খালি/null হলে aggregate লাইন (সব সিম্বলের slot)। কখনো throw করে না, কখনো block করে না (শুধু atomic read)।
- **`NativeIOHook.cpp` — `NativeIO.coverage` Live Trace লাইন (`emitCoverageTrace` + `emitCoverageIfChanged`, `doInstallLocked`-এর আগে):** প্রতিটা scan-এর পর, শুধু যখন totals বদলেছে (বা প্রথম install — baseline যাতে 0 slot-ও দেখা যায়)। value: `"installs=3 rescans=2 scanned=47 patched=12 skipped=0 open=30 openat=28 fopen=9 ioctl=5 getifaddrs=5"` (১২০ অক্ষরের native preview cap-এর ভেতরে)। sample key null — তাই ১/সেকেন্ড folding-এ হারায় না; ২০০০-লাইনের native cap-এও গোনা হয় না (প্রতি প্রসেসে মুষ্টিমেয় summary লাইন)। tracing বন্ধ থাকলে লাইন যায় না, কিন্তু snapshot আপডেটও হয় না — পরের rescan-এ আবার চেষ্টা হয়, তাই লাইন হারায় না।
- **`NativeIOHook.h`:** `coverageStatus(const char *symbol)` ঘোষণা + `<string>` include + Patch 50 নোট। non-ARM ফলব্যাকেও `coverageStatus` আছে — সবসময় `"NOT_ATTEMPTED"` ফেরে।
- **`NativeCore.java`:** `public static native String getNativeIOHookCoverageStatus(String symbol)` — Patch 41-র `getNativePropertyHookStatus`-এর মতোই JNI, reflection থেকে ডাকা হয় বলে HookHealth কম্পাইল হয় মেথড না থাকলেও।
- **`BoxCore.cpp`:** `getNativeIOHookCoverageStatus` JNI (`getNativePropertyHookStatus`-এর ঠিক পাশে) + `gMethods`-এ রেজিস্ট্রি। `recordNativeSymbolHealth`-এর কমেন্টে নোট — install-time স্ট্রিং শুধু প্রথম মান, HookHealth-ই live-তে আপডেট করে।
- **`HookHealth.java` — `refreshNativeIOHookLocked()` (`writeLocked()` থেকে, property-hook refresh-এর পাশে):** প্রতি file write-এ `native.NativeIOHook.ioctl` / `.getifaddrs` / `.install`-এর OK লাইন live coverage দিয়ে আবার লেখে — যেমন ioctl লাইন এখন বলে `"real resolved; ioctl slots patched: 5 total (install-time: 0), libs scanned: 47, libs newly patched: 12, rescans: 2, libs skipped: 0"`। শুধু OK লাইনই বদলায় — FAILED (real resolve হয়নি) ও SKIPPED (hook বন্ধ / ভুল arch) নিজের কারণই রাখে; `"NOT_ATTEMPTED"` / `"NOT_RESOLVED"` / খালি উত্তর কখনো পুরোনো কারণ মুছে দেয় না — সংখ্যা বানানো হয় না। মেথড না থাকলে (পুরোনো বিল্ড) install-time স্ট্রিংটাই থাকে। `putLocked()`-এ এই তিনটি কী-ও এখন `NATIVE_REASON_MAX` (600) cap পায় — ১২০ cap-এ live লাইন মাঝখানে কাটা যেত।
- **`LiveTrace.java` — HEADER-এ এক লাইন:** `NativeIO.coverage` লাইনের ব্যাখ্যা — এটা কোনো কল নয়, summary; `ioctl=0` + শূন্য `NativeIO.ioctl` লাইন মানে hook কোনো লোড হওয়া lib-এ পৌঁছায়নি, Meto ioctl ডাকে না — সেটা নয়।
- **ছোঁয়া হয়নি:** logging policy (এখনো log-only — ioctl রেজাল্ট / MAC ফেক করা হয়নি), sampling/cap (২০০০ লাইন cap আগের মতো; coverage লাইন তার বাইরে), LinkProperties, build.yml, xCam / C Lab, NewsBot কিছু নয়।

## যাচাই (এখানে — কম্পাইল নয়)
- মার্কার: `coverageStatus` NativeIOHook.h + .cpp, `getNativeIOHookCoverageStatus` NativeCore.java + BoxCore.cpp gMethods, `refreshNativeIOHookLocked` HookHealth.java, `NativeIO.coverage` emit + LiveTrace HEADER, CHANGES/NOT_DONE Patch 50 সেকশন আছে।
- বন্ধনী-ব্যালান্স (string/comment বাদ দিয়ে): ছোঁয়া ৬ ফাইলেই `{}`/`()`/`[]` সমান — OK।
- Hidden API স্ক্যান: নতুন direct hidden কল **০** — Java-তে শুধু নিজেদের `NativeCore` মেথড reflection-এ; native-তে শুধু libc + JNI। Kotlin ফাইল ছোঁয়া হয়নি, strings.xml ছোঁয়া হয়নি।
- এখানে কম্পাইল করা হয়নি — প্রমাণ শুধু পরের সবুজ **extract-triggered** GitHub Actions বিল্ড + Diagnostics #26।

## Patch 50 টেস্ট করার তালিকা (ফোনে — Diagnostics #26)
1. **সঠিক রানের APK ইনস্টল করতে হবে:** extract-triggered রান সবুজ হলে তার Artifact `CloneLab-debug-apk` ডাউনলোড করে ইনস্টল করবেন (upload-triggered রান পুরোনো কোড বানায় — P46-র শিক্ষা)।
2. Live Trace চালু করে Meto খুলুন। `=== LIVE TRACE ===`-এ `api=NativeIO.coverage` লাইন খুঁজুন — `ioctl=N` দেখুন। **N>0 মানে ioctl hook Meto-র lib-এ পৌঁছেছে** (প্রমাণ সম্পূর্ণ); তারপর `NativeIO.ioctl` লাইন আছে কিনা দেখুন — থাকলে Meto native-ভাবে ioctl ডাকছে, `wlan0 SIOCGIFHWADDR` থাকলে আসল Wi-Fi MAC পড়ছে।
3. HookHealth-এ `native.NativeIOHook.ioctl` লাইন দেখুন — এখন লেখা থাকবে `"real resolved; ioctl slots patched: N total (install-time: M), libs scanned: S, libs newly patched: L, rescans: R, libs skipped: K"`। **install-time 0 + total N>0 + rescans R>0 মানে rescan chain ফোনে কাজ করেছে** — এটাই এই প্যাচের প্রমাণ।
4. `ioctl=0` + `rescans=0` + `libs scanned` ছোট থাকলে — rescan-ই হয়নি (Meto-র lib dlopen-এর বাইরে অন্য পথে লোড হচ্ছে, বা libart dlopen প্যাচ পড়েনি); `ioctl=0` + `rescans>0` + `libs newly patched` বড় থাকলে — rescan চলছে কিন্তু কোনো lib-ই ioctl import করে না (Meto ioctl ডাকে না, বা static/syscall পথে যায়)। দুটোই সৎ ফল — কোনোটাই "hook ভাঙা" নয়, শুধু পরের ধাপ আলাদা।
5. পুরোনো অ্যাকাউন্ট এবারও এলে আর `ioctl=0` + `NativeIO.ioctl` লাইন ০ থাকলে — ioctl চ্যানেল বাতিল; বাকি hardware keybox / নেটওয়ার্ক payload / প্রসেসের বাইরের চ্যানেল (NOT_DONE.md Patch 50 দেখুন)।

## Patch 49 — Native রিড এখন Live Trace-এ দেখা যাবে (শুধু মাপা, কিছু ফেক করা হয়নি) (2026-12-03)

## কেন
Diagnostics #23/#24: Java API-গুলো সব PROFILE দেয়, native property hook installed=1, Live Trace-এ Meto আসল কিছু নেয়নি — তবু পুরোনো অ্যাকাউন্ট (Mahia2837) ফেরে। বাকি সন্দেহভাজন পথটা native: Meto-র নিজের `.so` সরাসরি libc-র `open`/`ioctl`/`getifaddrs` ডাকলে কোনো Java hook তা দেখতে পায় না। এই প্যাচ সেই native পাঠগুলোকে শুধু **দৃশ্যমান** করে — Live Trace-এ লাইন লেখে। **কিছুই ফেক করে না, কোনো নতুন redirect যোগ করে না।** আগের redirect নিয়ম হুবহু আগের মতোই আছে।

## কী বদলানো হয়েছে (file:line)
- **`NativeIOHook.cpp` — ট্রেস হেল্পার (`:135–385`):** `traceGate()` (`:245`) — tracing বন্ধ থাকলে প্রতি wrapped কলে শুধু একটা `clock_gettime` + দুটো cached atomic read; flag ফাইল (`live-trace.enabled`) সর্বোচ্চ ১/সেকেন্ডে poll হয়, `::access` সরাসরি libc-তে যায় (libblackbox.so GOT patching-এর বাইরে, তাই wrap হতে পারে না)। `emitNativeTrace()` (`:281`) — `LiveTrace.recordSampled` JNI up-call, BoxCore-এর `recordHookHealth`-এর মতোই fail-silent প্যাটার্ন, তবে ক্লাস + মেথড আইডি `initTrace`-এ একবার cache করা হয় বলে hot path-এ কোনো class loading হয় না। `traceOpen()` (`:352`) / `traceSensitivePath()` (`:372`) — value বানায়: পাথ (৪৮ অক্ষর) + redirect থাকলে `-> <fake পাথ>` + ফেল করলে `errno=<NAME>`। ফাইলের ভেতরের কনটেন্ট কখনো লগ হয় না।
- **`NativeIOHook.cpp` — open ফ্যামিলি (`:571–987`):** `my_open` (`:573`), `my_openat` (`:599`), `my___open_2` (`:611`), `my___openat_2` (`:629`), `my_fopen` (`:641`), `my___openat` (`:928`), `my___open` (`:954`), `my_creat` (`:972`), `my_freopen` (`:987`) — প্রতিটায় আসল কলের পর `errno` সেভ করে লগিং, তারপর `errno` ফিরিয়ে দেওয়া হয় (JNI up-call errno বদলে দিতে পারে)। open64 → `NativeIO.open`, openat64 → `NativeIO.openat` হিসেবে লগ হয় (একই wrapper শেয়ার করে)।
- **`NativeIOHook.cpp` — stat/access, শুধু sensitive পাথ (`:676–887`):** `my_access`, `my_faccessat`, `my_fstatat`, `my_fstatat64`, `my_stat`, `my_lstat`, `my_stat64`, `my_faccessat2` — sensitive prefix (`/proc/`, `/sys/`, `/dev/`, `/storage/`, `/sdcard`, `/data/misc`, `/data/system`, `*.prop`) হলেই লগ, নইলে নীরব (stat খুব ঘন ঘন ডাকা হয়)।
- **`NativeIOHook.cpp` — `ioctl` (`:1090–1160`):** একই GOT patcher-এ নতুন সিম্বল (`g_entries`, `:1312`)। variadic proxy `int ioctl(int fd, unsigned long request, ...)` — একটা arg `va_list` দিয়ে নেওয়া হয়। শুধু SIOC* নেটওয়ার্ক কোড (0x8900–0x89FF, wireless 0x8B00–0x8BFF) লগ হয় — এর মধ্যে `SIOCGIFHWADDR` (0x8927, আসল Wi-Fi MAC পড়া — প্রধান সন্দেহভাজন), `SIOCGIFADDR`, `SIOCGIFNETMASK`, `SIOCGIFFLAGS` ইত্যাদি; বাকিগুলো `0xXXXX` হিসেবে। fd → টার্গেট সেভ-করা আসল `readlink` দিয়ে `/proc/self/fd/<fd>` থেকে (wrapper দিয়ে নয় — recursion এড়াতে), ifreq নাম `struct ifreq` থেকে (SIOCGIFCONF-এ নাম থাকে না, সেখানে `(ifconf)`)। ফেরত আসা MAC ঠিকানা লগ হয় **না** — শুধু পড়ার ঘটনাটা (ইন্টারফেস + request + fd টার্গেট)।
- **`NativeIOHook.cpp` — `getifaddrs` (`:1163–1210`):** একই GOT patcher (`:1313`)। আসল কল সফল হলে প্রতি ইন্টারফেসে এক লাইন: নাম + IPv4/IPv6 + ঠিকানা। ঠিকানাটা **আসল kernel ঠিকানা** — Java LinkProperties fake এটাকে ছোঁয় না; সেটাই এই প্যাচের খোঁজার জিনিস। `AF_PACKET` (IP নেই) বাদ যায়; ফেল করলে একটা NATIVE-ERROR লাইন।
- **`NativeIOHook.cpp` — ভলিউম নিয়ন্ত্রণ (বাধ্যতামূলক):** sensitive পাথ — প্রতি (api,পাথ) ১/সেকেন্ড; সাধারণ পাথ (নিজের .so/dex/assets) — একটাই aggregate কী `NativeIO.mundane`, মোট ১ লাইন/সেকেন্ড (শেষ পাথ + ভাঁজ-করা সংখ্যা, Java দিক)। প্রসেস-জীবনে মোট native লাইন সর্বোচ্চ **২০০০** (`kNativeTraceCap`, `:179`) — তারপর শুধু গোনা হয়, লেখা হয় না (cap-এ পৌঁছলে logcat-এ একবার লেখা হয়)।
- **`NativeIOHook.cpp` — recursion গার্ড (বাধ্যতামূলক):** (a) `thread_local s_inNativeLog` (`:176`) — JNI up-call চলাকালীন সেট থাকে, ভেতর থেকে কোনো wrapped কল আবার লগিংয়ে ঢুকতে পারে না; (b) CloneLab-এর নিজের diagnostics ডির (`.../files/diagnostics/`, `isDiagnosticsPath`, `:212`) — LiveTrace-এর নিজের ফাইল-লেখা কখনো wrapper-এ ফিরে আসে না। `initTrace()` (`:1709`) — `enableIO` থেকে একবার ডাকা হয়; `BlackBoxCore.getContext().getFilesDir()` থেকে diagnostics পাথ + `LiveTrace.recordSampled`-এর global ref cache করে। যেকোনো ধাপ ফেল করলে tracing চুপচাপ বন্ধ থাকে, ক্লোন চলে আগের মতোই।
- **`NativeIOHook.cpp` — প্রতি-সিম্বল প্যাচ কাউন্ট (`:1322`, `:1655`):** `g_entryPatchCounts` — hookCallback-এ `writeGotEntry`-র পাশেই বাড়ে; sentinel cache আগে-প্যাচ-করা lib বাদ দেয় বলে একটা slot সাধারণত একবারই গোনা হয়।
- **`NativeIOHook.h` (`:40–46`):** `initTrace`, `traceReady`, `patchedCount`, `isRealResolved`-এর ঘোষণা + Patch 49 নোট (ioctl/getifaddrs এখন একই GOT patcher-এ, লগ-মাত্র)।
- **`BoxCore.cpp` — ইনস্টল ওয়্যারিং (`:261–374`):** `recordNativeSymbolHealth()` (`:267`) — একটা native সিম্বলের HookHealth রায়: real resolve হলে OK (`<N> GOT slots patched at install`, পরে dlopen-এ নতুন lib-ও প্যাচ হয় বলে install-সময়ে 0 ফেল নয়), dlsym NULL হলে FAILED (fail-open)। `enableIO`-তে `g_libc_hook_enabled` থাকলে `initTrace()` (`:306`) → `native.NativeIOHook.trace` OK/FAILED (`:307`) → `install()` → `native.NativeIOHook.ioctl` / `.getifaddrs` (`:324–325`)। `g_libc_hook_enabled` বন্ধ থাকলে চারটি কী-ই SKIPPED (`:364–374`) — native tracing-ও বন্ধ। `enableIO` শুধু `IOCore.enableRedirect` ← `BActivityThread.handleBindApplication` থেকে আসে, অর্থাৎ শুধু `:pN` ক্লোন প্রসেসে — হোস্ট প্রসেসে কখনো নয়। পাশাপাশি ছোট সত্য-সংশোধন (`:315`, `:319`): arch গেট `__aarch64__`-only থেকে `__aarch64__ || __arm__` করা হয়েছে — GOT patcher Patch 39 থেকে 32-bit ARM-ও কভার করে, কিন্তু health 32-bit ক্লোনে ভুল করে SKIPPED "arm64-only" লিখত।
- **`LiveTrace.java` — `recordSampled` (`:268`):** native-দের জন্য নতুন public এন্ট্রি — caller নিজে sample key দেয় (sensitive-তে per-(api,পাথ), সাধারণ-তে `NativeIO.mundane`), value preview cap **১২০** (`PREVIEW_MAX_NATIVE`, `:83`) যাতে `পাথ -> fake পাথ` পুরোটা থাকে। পুরোনো `record()` এখন একই `recordInternal()` (`:291`) শেয়ার করে — আচরণ হুবহু আগের মতো (৪৮ অক্ষর cap অপরিবর্তিত)। Sample map সর্বোচ্চ **১০২৪** কী (`MAX_SAMPLE_KEYS`, `:88`) — তারপর নতুন native কী `NativeIO.overflow` aggregate-এ ভাঁজ হয়, map আর বাড়ে না। HEADER কমেন্ট (`:104–107`) — নতুন `NATIVE-*` source আর `NativeIO.*` api-গুলোর ব্যাখ্যা, যাতে export করা ফাইল নিজেই বোঝা যায়।
- **`HookHealth.java` (`:177–179`):** "System properties / native" গ্রুপে ৩টি নতুন কী — `native.NativeIOHook.trace`, `native.NativeIOHook.ioctl`, `native.NativeIOHook.getifaddrs`।
- **ছোঁয়া হয়নি:** কোনো নতুন fake/redirect নেই (LOG-ONLY), `NativePropertyHook` ছোঁয়া হয়নি, `read`/`pread` কনটেন্ট হুক করা হয়নি, build.yml / xCam / C Lab / NewsBot কিছু নয়।

## নতুন লগ লাইনের উদাহরণ (Live Trace-এ যেমন দেখাবে)
- `18:42:11.203 | user=1 | pkg=com.metokj.meto | api=NativeIO.ioctl | source=NATIVE-REAL | ok=OK | reason=ok | value=wlan0 SIOCGIFHWADDR socket:[123456]` — Meto native-ভাবে আসল Wi-Fi MAC পড়েছে (MAC-টা লাইনে নেই, শুধু পড়ার ঘটনা)।
- `18:42:11.204 | user=1 | pkg=com.metokj.meto | api=NativeIO.open | source=NATIVE-REDIRECTED | ok=OK | reason=ok | value=/proc/cpuinfo -> /data/data/com.metokj.meto/files/fake/cpuinfo` — native open fake ফাইলে গেছে।
- `18:42:11.205 | user=1 | pkg=com.metokj.meto | api=NativeIO.getifaddrs | source=NATIVE-REAL | ok=OK | reason=ok | value=wlan0 IPv4 192.168.1.5` — kernel-এর আসল LAN IP, Java fake-এর বাইরে।
- `18:42:11.206 | user=1 | pkg=com.metokj.meto | api=NativeIO.open | source=NATIVE-REAL | ok=OK | reason=ok | value=/sys/class/net/wlan0/address | x12 calls` — একই sensitive পাথ ১ সেকেন্ডে ১২ বার, এক লাইনে ভাঁজ।

## যাচাই (এখানে — কম্পাইল নয়)
- মার্কার: `my_ioctl` `:1090`, `SIOCGIFHWADDR` ডিকোড `:1062` (switch `:1060`) + fallback `#define` `:52`, `recordSampled` JNI সিগনেচার `NativeIOHook.cpp:1778`, `initTrace` `:1709`, HookHealth নতুন কী `HookHealth.java:177–179` + `BoxCore.cpp:307/324/325`, CHANGES/NOT_DONE Patch 49 সেকশন আছে।
- বন্ধনী-ব্যালান্স (string/comment বাদ দিয়ে): `NativeIOHook.cpp` `{}` 284/284, `()` 1009/1009, `[]` 45/45; `BoxCore.cpp` `{}` 83/83, `()` 265/265; `LiveTrace.java` `{}` 88/88, `()` 159/159; `HookHealth.java` `{}` 158/158, `()` 157/157; `NativeIOHook.h` `{}` 1/1 — সব OK।
- Hidden API স্ক্যান: নতুন direct hidden কল **০** — Java-তে শুধু `LiveTrace.recordSampled` (নিজেদের ক্লাস) ডাকা হয়; native-তে শুধু libc + JNI। Kotlin ফাইল ছোঁয়া হয়নি (Kotlin ≤1.4 স্ক্যান প্রযোজ্য নয়), strings.xml ছোঁয়া হয়নি (apostrophe স্ক্যান প্রযোজ্য নয়)।
- এখানে কম্পাইল করা হয়নি — প্রমাণ শুধু পরের সবুজ **extract-triggered** GitHub Actions বিল্ড + Diagnostics #25।

## Patch 49 টেস্ট করার তালিকা (ফোনে — Diagnostics #25)
1. **সঠিক রানের APK ইনস্টল করতে হবে:** extract-triggered রান সবুজ হলে তার Artifact `CloneLab-debug-apk` ডাউনলোড করে ইনস্টল করবেন (upload-triggered রান পুরোনো কোড বানায় — P46-র শিক্ষা)।
2. Live Trace চালু করে Meto খুলুন: `NativeIO.open` / `NativeIO.ioctl` / `NativeIO.getifaddrs` লাইন আসছে কিনা দেখুন — একটাও native লাইন না এলে `native.NativeIOHook.trace` HookHealth-এ OK নাকি FAILED দেখুন।
3. `wlan0 SIOCGIFHWADDR` লাইন থাকলে তার মানে: Meto native-ভাবে **আসল Wi-Fi MAC** পড়ছে — এটাই এখন প্রধান সন্দেহভাজন চ্যানেল (Java fake এটাকে ছোঁয় না)। `getifaddrs`-এ আসল LAN IP (যেমন `192.168.x.x`) থাকলেও একই কথা — native পথে আসল নেটওয়ার্ক পরিচয় বেরোচ্ছে।
4. পুরোনো অ্যাকাউন্ট এবারও এলে আর native লগে `NATIVE-REAL` লাইন না থাকলে — চ্যানেল keybox / নেটওয়ার্ক payload / প্রসেসের বাইরের কিছু (NOT_DONE.md Patch 49 দেখুন)।

## Patch 48 — LinkProperties-এর বাকি ২টি এরর: setRoutes নেই + RouteInfo family mismatch (2026-12-03)

## কেন
Diagnostics #23 (P47 বিল্ড, 1912 লাইন): native hook FIXED (`shadowhook_init=0 bytehook_init=0`, installed=1), HookHealth-এ 0 FAILED, Live Trace চলছে — কিন্তু getLinkProperties এখনো ফেল: audit-এ 142 LP লাইনের মধ্যে ERROR 71, EMPTY 42, PROFILE 29 (শুধু tun0 synthetic)। `setLinkAddresses` এরর গেছে (0), বাকি ২টি — P46-র cause-chain লগিংয়ের কল্যাণে আসল কারণ এখন দেখা যাচ্ছে:
1. `NoSuchMethodException: android.net.LinkProperties.setRoutes [interface java.util.Collection]` ×23 — এই ফোনের Android-এ `setRoutes(Collection)` মেথড নেই (P46-তে `List` → `Collection` ঠিক করা হয়েছিল, কিন্তু মেথডটাই নেই)।
2. `InvocationTargetException <- IllegalArgumentException: address family mismatch in RouteInfo constructor` ×34 — RouteInfo বানানোর সময় destination IpPrefix আর gateway-এর family মিলছে না (IPv6 destination + IPv4 gateway)। এটাই ব্যাখ্যা করে কেন synthetic শুধু tun0-তে চলত (tun0-র route IPv4-only) আর wlan0/ccmni0-তে EMPTY হতো।

## কী বদলানো হয়েছে (file:line)
- **`IConnectivityManagerProxy.java` — setRoutes তুলে addRoute লুপ (`fakeLinkProperties()`, `:144–198`):** `setRoutes(fake, routes)` আর নেই (হেল্পারটাই মোছা হয়েছে — `:403`-এর পুরোনো হেল্পার এখন `sameFamily` + `removeRoute`)। fake copy-র আসল route আগে `removeRoute` দিয়ে মুছে ফেলা হয় — না মুছলে আসল gateway লিক করত আর faked route ডুপ্লিকেট হতো — তারপর একটা একটা করে `addRoute` দিয়ে যোগ হয় (tun0 synthetic-ই প্রমাণ করে `addRoute(RouteInfo)` এই ফোনে কাজ করে)। gateway থাকা route শুধু family মিললে rebuild হয় (`sameFamily`, নিচে); gateway ছাড়া directly-connected route আগের মতোই as-is রাখা হয়; একটাও route না যোগ হলে `0.0.0.0/0` default route যোগ হয় (synthetic-এর মতোই)।
- **`IConnectivityManagerProxy.java` — same-family গার্ড (`:465–486`):** নতুন হেল্পার `sameFamily(IpPrefix, InetAddress)` — destination আর gateway দুটোই IPv4 বা দুটোই IPv6 হলে তবেই RouteInfo বানানো হয়; না মিললে ওই route বাদ যায় (fail-open per-route, পুরো LinkProperties null হয় না)। Route পথে prefix clamp লাগেনি — IpPrefix construction-এই validate হয় (IPv4 destination-এর prefix সবসময় ≤ 32); P46-র clamp LinkAddress prefix-এ আগেই আছে।
- **`IConnectivityManagerProxy.java` — synthetic পথ (`:293–296`):** destination এখন প্রথম route-রটা নয়, প্রথম **family-মেলা** route-রটা — IPv6 destination আর নেওয়া হয় না; কোনো মিল না থাকলে আগের `0.0.0.0/0` default-ই থাকে।
- **`IConnectivityManagerProxy.java` — `removeRoute` হেল্পার (`:474–486`):** `getDeclaredMethod("removeRoute", RouteInfo.class)` reflection-এ (public API since 21, কিন্তু setRoutes-এর অভিজ্ঞতার পর এখানে কিছুই direct ডাকা হয় না — সন্দেহ হলে reflection-ই নিরাপদ)। না থাকলে পুরো fake fail-open হয়ে null ফেরে, synthetic সার্ভ করে।
- **কমেন্ট আপডেট:** `:107–109` (hidden-সেটের তালিকায় এখন addRoute/removeRoute), `:238` (branch analysis), `:432` (setRoutes মোছার নোট)। আচরণ অপরিবর্তিত: profile fake IP, DNS=gateway, একটা default route।
- **ছোঁয়া হয়নি:** build.yml, xCam / C Lab, অন্য কোনো ফাইল নয়।

## যাচাই (এখানে — কম্পাইল নয়)
- মার্কার: `setRoutes` কল 0 (শুধু ৩টি ব্যাখ্যামূলক কমেন্টে); `sameFamily` `:465`, `removeRoute` `:474`, fake-এ addRoute লুপ `:162/173/186/195`, synthetic-এ family গার্ড `:294`।
- বন্ধনী-ব্যালান্স (string/comment বাদ দিয়ে): `{}` 90/90, `()` 231/231, `[]` 7/7 — OK।
- Hidden android.net স্ক্যান (SDK 28 stubs-এর আলোকে): direct hidden কল 0 — `new LinkAddress`/`new RouteInfo`/`new IpPrefix`/`new LinkProperties`/set*/add*/remove* direct নেই; শুধু public getter (`getRoutes()`, `getLinkAddresses()`, `getInterfaceName()`, `getDestination()`, `getGateway()`, `IpPrefix.getAddress()`) direct ডাকা হয়। VM-এ javap নেই, তাই stub-যাচাই কোড-পড়া — কম্পাইল-প্রমাণ নয়।
- এখানে কম্পাইল করা হয়নি — প্রমাণ শুধু পরের সবুজ **extract-triggered** GitHub Actions বিল্ড + Diagnostics #24।

## Patch 48 টেস্ট করার তালিকা (ফোনে — Diagnostics #24)
1. **সঠিক রানের APK ইনস্টল করতে হবে:** extract-triggered রান সবুজ হলে তার Artifact `CloneLab-debug-apk` ডাউনলোড করে ইনস্টল করবেন (upload-triggered রান পুরোনো কোড বানায় — P46-র শিক্ষা)।
2. getLinkProperties ERROR 0, wlan0/ccmni0-তেও synthetic PROFILE (আগে শুধু tun0), EMPTY কমে যাওয়া; Live Trace-এ `getLinkProperties` PROFILE লাইন।

## Patch 47 — P46 বিল্ডের একমাত্র এরর: missing `HookHealth` import (2026-12-03)

## কেন
P46-র extract-triggered বিল্ড (লগ `logs_127478221169.zip`, checkout 32260ce0 — আসল P46 tree) `BUILD FAILED in 2m 11s`, ঠিক ১টা এরর: `:Bcore:compileDebugJavaWithJavac` — `ClassInvocationStub.java:77: error: cannot find symbol`, `HookHealth.recordSkipped("proxy." + getClass().getSimpleName(),` — `symbol: variable HookHealth`। কারণ: ClassInvocationStub.java (`package top.niunaijun.blackbox.fake.hook`) `top.niunaijun.blackbox.app.HookAudit` import করে, কিন্তু `top.niunaijun.blackbox.app.HookHealth` import করে না; `recordSkipped` HookHealth-এ ঠিকই আছে (HookHealth.java:304)। P46-র এই null-guard লাইনটাই একমাত্র জায়গা যেখানে HookHealth ডাকা হয়, তাই আগের প্যাচগুলোতে ধরা পড়েনি।

## কী বদলানো হয়েছে (file:line)
- **`ClassInvocationStub.java` — ১ লাইন:** `:12`-এ `import top.niunaijun.blackbox.app.HookHealth;` যোগ (HookAudit import-এর ঠিক পাশে, বর্ণানুক্রমে)। আর কিছু বদলানো হয়নি — null-guard লজিক, কমেন্ট, HookManager সব আগের মতোই।
- **HookManager যাচাই (ছোঁয়া হয়নি):** SKIPPED half আগেই আছে — `skippedByInjectHook` HookManager.java:277-এ defined, ব্যবহৃত :221 (`checkEnv`), :239 (`checkAll`), :304 (`injectAll`) — তাই `recordSkipped` মুছে `recordOk` দিয়ে লেখা হবে না। HookManager.java ছোঁয়া হয়নি।
- **ছোঁয়া হয়নি:** build.yml, xCam / C Lab, অন্য কোনো ফাইল নয়।

## যাচাই (এখানে — কম্পাইল নয়)
- বিল্ড লগে ঠিক ১টি `: error:` লাইনই ছিল (আর কোনো এরর নেই) — এই import-ই সেটা সারায়।
- মার্কার: `import top.niunaijun.blackbox.app.HookHealth;` ClassInvocationStub.java:12-এ আছে; HookHealth.recordSkipped HookHealth.java:304-এ আছে।
- বন্ধনী-ব্যালান্স (string/comment বাদ দিয়ে): ClassInvocationStub.java `{}`/`()`/`[]` সমান — OK।
- এখানে কম্পাইল করা হয়নি — প্রমাণ শুধু পরের সবুজ **extract-triggered** GitHub Actions বিল্ড + Diagnostics #23।

## Patch 47 টেস্ট করার তালিকা (ফোনে — Diagnostics #23)
1. **সঠিক রানের APK ইনস্টল করতে হবে:** প্রতিবার আপলোডে দুটো রান হয় — upload-triggered রান পুরোনো কোড দিয়ে বানায়, extract-triggered রানই আসল প্যাচ দিয়ে বানায় (P46-র প্রথম রান এভাবেই P45 বানিয়েছিল — checkout লগে SHA দেখে ধরা পড়েছে)। GitHub → Actions-এ P47 আপলোডের extract-triggered রানটা সবুজ হলে তার Artifact `CloneLab-debug-apk` ডাউনলোড করে ইনস্টল করবেন।
2. তারপর Patch 46-র তালিকা (Live Trace চালু করে Meto → #23) — CHANGES_BN.md-এ Patch 46 সেকশন দেখুন।

## Patch 46 — LinkProperties এক-শব্দের ভুল + proxy NPE গার্ড + native-hook-এর দুটো নিশ্চিত কারণের ফিক্স + Live Trace (2026-12-03)

## কেন
Diagnostics #21 (HEAD 5d89ba9 = P45, 1299 লাইন, 16:25–16:26 EET) + পুরো GitHub রিভিউতে ৫টি প্রমাণিত ব্যর্থতা: (1) P45-র reflection-ও ফোনে `NoSuchMethodException: LinkProperties.setLinkAddresses` — ৩৫ ERROR লাইন; কারণ `List.class` লেখা হয়েছিল, AOSP signature `Collection<LinkAddress>`। (2) Hook Health-এ ৩ proxy একই NPE-তে FAILED (`ClassInvocationStub.java:63`-এ null `mBase.getClass()`)। (3) NativePropertyHook দুই ইউজারেই FAILED — `shadowhook_init=12 bytehook_init=9`, কারণ অজানা ছিল; ভেন্ডর সোর্স পড়ে এবার দুটো কারণই নিশ্চিত হয়েছে। (4) পুরোনো অ্যাকাউন্টের চ্যানেল এখনো মাপা হয়নি — storage বাতিল প্রমাণিত (user 0 uninstall keepData=false → reinstall, তবু পুরোনো অ্যাকাউন্ট), FID নতুন, GAID খালি; ব্যবহারকারী নিজে জানালেন ফোনের আসল Meto-তে কোনো ID-ই লগইন নেই — host-Meto চ্যানেলও বাতিল। (5) তিনি চাইলেন একটা আলাদা ডায়াগনস্টিক — যেকোনো অ্যাপ খোলার সময় ও পরে ফোন থেকে যা যা নেয়, সব কন্টিনিউয়াসলি লগে আসবে (ক্যামেরা ২ বার খুললে ২ বারই), প্রতিটার পাশে সফল/ব্যর্থ আর মানটা আসল ফোন নাকি প্রোফাইল — তাহলেই আসল কারণ জানা যাবে। সেটাই Live Trace।

## কী বদলানো হয়েছে (file:line)
- **`IConnectivityManagerProxy.java` — LinkProperties ফিক্স:** `:383` setLinkAddresses, `:391` setDnsServers, `:406` setRoutes — `List.class` → `Collection.class` (নতুন import `:16` `java.util.Collection`)। fake পথ `:115–142` ও synthetic পথ `:222–240` — শুধু IPv4 ঠিকানা নেয়, IPv4 prefix 32-এ clamp করে (নতুন import `:12` `Inet4Address`); IPv6-only লিংকে default `/24` এন্ট্রি থাকে। `shortCause()` `:323–357` — এখন top + সর্বোচ্চ ৪টি cause ` <- ` দিয়ে ছাপে (আগে শুধু `InvocationTargetException` + null message)। আচরণ অপরিবর্তিত: profile fake IP, DNS=gateway, একটা default route।
- **`ClassInvocationStub.java` — proxy NPE গার্ড (`injectHook()`, `:54–83`):** `mBase == null` হলে early return; `:77–78`-এ বিদ্যমান API `HookHealth.recordSkipped(...)` ডাকে। কারণ কমেন্টে লেখা: সার্ভিসই ফোনে নেই (bluetooth / system_update / contexthub)।
- **`HookManager.java` — SKIPPED-কে সম্মান করা:** নতুন হেল্পার `skippedByInjectHook()` (`:277`, `mBase == null` চেক — HookHealth-এ status পড়ার API নেই বলে reflection এড়িয়ে এই পথ); `injectAll()` `:304` ও `checkEnv()` `:221`, `checkAll()` `:239` — SKIPPED থাকলে `recordOk` ডাকে না। throw করলে আগের মতোই `recordFailed`।
- **`OsStub.java` — shared-path file-access logging:** `recordSharedAccess()` (`:200` আশেপাশে) — virtual data dir-এর বাইরের পাথে (/sdcard, /storage/emulated/0, /storage/self, /data/media — এর নিচে Download, Android/media, Android/obb) প্রতিটা open/stat/read-এর full path `HookAudit`-এ `OsStub.open-shared.<method>(<path>)` নামে লগ হয়; নিজের external data/obb dir ও `blackbox/data/...` বাদ; শুধু ক্লোন প্রসেসে লগ হয় (সার্ভার/host প্রসেস নয়); per-(method,path) first-sight gate (`sSeenSharedAccess`, `:48`) লগ-বন্যা ঠেকায়; fail-open, শুধু পাথ + error kind (errno) লগ হয় — ফাইলের ভেতরের মান, email, টোকেন কখনো নয়। AppLogger-এ লেখা হয়নি — সচেতন সিদ্ধান্ত: AppLogger app মডিউলের Kotlin object, Bcore থেকে ডাকলে circular dependency হয়ে build ভাঙবে; sink `HookAudit.recordPine()` (Diagnostics export-এ যায়)।
- **`OsStub.java` — Live Trace integration (কোঅর্ডিনেটর):** `recordSharedAccess`-এ `LiveTrace.isEnabled()` চেক — trace চালু থাকলে first-sight gate বাইপাস হয়, একই shared পাথের repeat open-ও প্রতিবার লগ হয়।
- **Native hook error detail — `NativePropertyHook.cpp` / `.h`, `BoxCore.cpp`, `HookHealth.java`:** `collectProbes()` (read-only probe — `__system_property_get`, soinfo ctor/dtor symbol `dlsym`, `dlopen("libshadowhook_nothing.so")` + dlclose); `buildStatusDetail()` — `sh_msg` (shadowhook_to_errmsg), `sh_init_errno`, `sh_errno`, `errno`, `bh_msg`, `fail_step`, `api`, `linker_syms`, `nothing_so` সহ ~351 অক্ষরের detail স্ট্রিং; FAILED কেসে `BoxCore.cpp`-র নতুন fail-silent JNI helper দিয়ে `HookAudit.recordPine("native.NativePropertyHook.install", "ERROR", ...)`; `HookHealth.java` — `NATIVE_REASON_MAX` 300 → 600 (native key-এর পুরো কারণ ফাইলে থাকে, অন্য key-র 120 cap অপরিবর্তিত)।
- **Native hook ফিক্স — দুটো নিশ্চিত কারণ, দুটোই সারা হয়েছে:**
  - (a) `third_party/shadowhook/common/bytesig.c:193` — `return -1` → `return 0`: shadowhook আগে SIGSEGV/SIGBUS রেজিস্টার করে; bytehook-এর `bytesig_init` একই shared bytesig.c-তে "আগে থেকে রেজিস্টার্ড" দেখে -1 ফেরাত (bytehook_init=9)। Patch 37-এ bytehook-এর bytesig.c বিল্ড লিস্ট থেকে বাদ গিয়েছিল — একটাই কম্পাইলড কপি শেয়ার হয়; আপস্ট্রিমে আলাদা .so বলে সমস্যা হয় না। দ্বিতীয় init এখন idempotent (protection ইতিমধ্যে চালু, একই handler)। শুধু কম্পাইল হওয়া কপিটাই বদলানো হয়েছে (bytehook-এর bytesig.c বিল্ডে নেই, ছোঁয়া হয়নি)।
  - (b) নতুন dummy lib `Bcore/src/main/cpp/nothing/shadowhook_nothing.c` (খালি — কোনো constructor/JNI_OnLoad/symbol নেই) + `CMakeLists.txt`-এ `add_library(shadowhook_nothing SHARED nothing/shadowhook_nothing.c)`: `sh_linker.c:57`-এ নাম হার্ডকোড (`libshadowhook_nothing.so`), soinfo scan-এর জন্য `dlopen` লাগে — রেপোতে lib-টাই ছিল না বলে `shadowhook_init=12` হতোই। Gradle এই CMake target-কে APK-র `lib/<abi>/`-তে প্যাকেজ করে (Bcore/build.gradle-এর externalNativeBuild পথেই); bare নামে dlopen অ্যাপের nativeLibraryDir খোঁজে। বিদ্যমান .so-র নামে dlopen করার বিকল্প বাতিল — freshly loaded lib-এর `call_constructors` চলা লাগে, আগে থেকে লোড হওয়া lib-এ তা হয় না।
- **Live Trace (নতুন ডায়াগনস্টিক):**
  - নতুন ফাইল `Bcore/.../app/LiveTrace.java` (~330 লাইন) — flag ফাইল `filesDir/diagnostics/live-trace.enabled` (host Diagnostics বানায়/মোছে, clone প্রতি সেকেন্ডে cached poll করে — static flag cross-process কাজ করে না বলে); ring buffer শেষ ২০০০ লাইন; ফাইল `live-trace.log` 2 MB-এ rotate; sampling — sensor API, `OsStub.stat`, `OsStub.open-shared` 1/sec-এ সর্বোচ্চ ১ লাইন (বাকিগুলো counter-এ জমে পরের লাইনে `x<N> calls` + শেষ মান); বাকি সব API প্রতিটা কলেই লাইন (ক্যামেরা ২ বার = ২ লাইন)। প্রতি লাইনে সময়, user, package, API, source (PROFILE/FAKE/REAL/EMPTY/BY_DESIGN/ERROR), ok=OK/FAIL, reason (শুধু error-এর class name), value (48 অক্ষরের preview, newline strip)। Fail-open — trace কখনো hook call-কে ফেল করায় না।
  - `HookAudit.java` — `record()`, `recordPine()`, `recordFailedStat()` থেকে `LiveTrace.record(...)`-এ forward; audit-এর first-only dedup অপরিবর্তিত (audit log আগের মতোই ছোট, trace ফাইলটাই সম্পূর্ণ)।
  - `LogsActivity.kt` — viewMode 6 = Live trace; সবসময় দৃশ্যমান Start/Stop live trace টগল বোতাম (Start করলে আগের log মুছে clean session; Stop করলে ফাইল export-এর জন্য থাকে); view বোতাম সারিতে ৭ম বোতাম "Live trace" (শেষ ৫০০ লাইন, newest-first); export-এ নতুন সেকশন `=== LIVE TRACE ===` (HOOK AUDIT-এর পরে, APP LOG-এর আগে; trace কখনো চালু না হলে সেটা লেখা থাকে); Clear-এ live-trace.log মোছা।
  - `strings.xml` — ৩টি নতুন string (`diagnostics_live_trace`, `..._start`, `..._stop`)।
- **ছোঁয়া হয়নি:** build.yml (বেসেরটাই ঠিক), xCam / C Lab (কিছু ফেরানো হয়নি), অন্য কোনো ফাইল নয়।

## যাচাই (এখানে — কম্পাইল নয়)
- মার্কার: `Collection.class` কোডে ঠিক ৩ জায়গায়; `List.class` কোডে ০ (শুধু ৩টি ব্যাখ্যামূলক কমেন্টে শব্দটি আছে); `Inet4Address` গার্ড ২ পথেই; `recordSkipped` + `skippedByInjectHook` ৩ কল-সাইটেই; `OsStub.open-shared` + `LiveTrace.isEnabled()` গেট; `shadowhook_to_errmsg`/`collectProbes`/`fail_step`; `bytesig.c:193` `return 0;`; `add_library(shadowhook_nothing SHARED ...)`; `NATIVE_REASON_MAX` 600; `LiveTrace.java` নতুন; LogsActivity-তে viewMode 6 + `=== LIVE TRACE ===`।
- বন্ধনী-ব্যালান্স (string/comment বাদ দিয়ে): ছোঁয়া ১৪ ফাইলের সবকটিতেই `{}`/`()`/`[]` সমান — OK।
- strings.xml-এ unescaped apostrophe ০, XML parse OK; LogsActivity.kt-এ Kotlin 1.5+ API সন্দেহ ০; `IConnectivityManagerProxy.java`-তে direct hidden android.net কল ০; ছোঁয়া ফাইলে `android-37` ০।
- এখানে কম্পাইল করা হয়নি (VM-এ android.jar/javap/java নেই — P45-এর মতোই সীমা) — প্রমাণ শুধু পরের সবুজ GitHub Actions বিল্ড + Diagnostics #22।

## Patch 46 টেস্ট করার তালিকা (ফোনে — Diagnostics #22)
1. বিল্ড: `:Bcore:compileDebugJavaWithJavac` + নেটিভ বিল্ড পাস করে, APK artifact আসে; APK-তে `lib/arm64-v8a/libshadowhook_nothing.so` আছে কিনা (APK খুলে) দেখা।
2. Live Trace ব্যবহার: Diagnostics খুলে **Start live trace** → Meto খুলে Quick Start চাপো, যা করার করো → ফিরে এসে **Stop live trace** → **Live trace** ভিউতে Refresh, অথবা **Export .txt** — `=== LIVE TRACE ===` সেকশনে প্রতিটা কলের সময়, source (PROFILE না REAL) আর OK/FAIL দেখা যাবে। এটাই #22-র প্রধান হাতিয়ার — পুরোনো অ্যাকাউন্টের চ্যানেল এখানে ধরা পড়ার কথা।
3. getLinkProperties: wlan0/ccmni0-তেও synthetic PROFILE (আগে EMPTY ছিল), ERROR ০; tun0 আগের মতো PROFILE।
4. Hook Health: `proxy.IBluetoothProxy` / `proxy.ISystemUpdateProxy` / `proxy.IContextHubServiceProxy` — SKIPPED + "service absent" কারণ (FAILED নয়, ভুল OK-ও নয়); বাকি 50 proxy OK।
5. Native hook: `shadowhook_init=0 bytehook_init=0` আর `hook_all=0` হলে ফিক্স কাজ করেছে (native ro.* চালু); আংশিক হলে detail স্ট্রিং পড়ে বোঝা যাবে — `linker_syms`, `nothing_so`, `fail_step` দেখুন (NOT_DONE-এ নিয়ম লেখা আছে)।
6. Hook Audit-এ `OsStub.open-shared.*` লাইন — Meto কোন shared পাথ ছুঁলো (থাকলে), আর `native.NativePropertyHook.install | ERROR` লাইনে পুরো detail।
7. বাকি #22 চেক (MMKV, persona MATCH, প্রথম ক্লিকে Login/Home) অপরিবর্তিত — P45-এর তালিকা দেখুন।

## Patch 45 — synthetic LinkProperties-এর কম্পাইল ফেইল ফিক্স: সব hidden API reflection-এ (2026-12-03)

## কেন
P44 বিল্ড `:Bcore:compileDebugJavaWithJavac`-এ ফেল করেছে (লগ `logs_127441286076.zip`, রান 2026-12-03 14:05:09 UTC; step 5 SDK ইনস্টল পাস করেছে — build.yml ফিক্স কাজ করেছে)। ঠিক ৬টি এরর, সব `IConnectivityManagerProxy.java`-র `syntheticLinkProperties()`-এ (Patch 41-এর নতুন মেথড, লাইন ২০৫–২১১): `IpPrefix(String)` not public, `LinkProperties()` not public, `setInterfaceName` cannot find symbol, `LinkAddress(InetAddress, int)` constructor not applicable (stub-এ শুধু `LinkAddress(InterfaceAddress)`), `addDnsServer` cannot find symbol, `RouteInfo(IpPrefix, InetAddress, String)` constructor not applicable (stub-এ শুধু `RouteInfo(InetAddress)`)। মেথডের কমেন্ট দাবি করেছিল "PUBLIC API ONLY" — সেটা ভুল ছিল: SDK 28 stub এই ৬ সদস্যকেই লুকিয়ে রাখে। পুরোনো `fakeLinkProperties()` কম্পাইল হয় — সেটা আগে থেকেই reflection ব্যবহার করে।

## কী বদলানো হয়েছে (file:line)
- **`IConnectivityManagerProxy.java` — `syntheticLinkProperties()` সম্পূর্ণ reflection-এ লেখা (লাইন ১৮০–২৭২):** ৬টি direct hidden কলের একটিও আর নেই — `new IpPrefix(...)`, `new LinkProperties()`, `synth.setInterfaceName(...)`, `new LinkAddress(...)`, `synth.addDnsServer(...)`, `new RouteInfo(...)` সব মোছা। প্রতিটি reflective ধাপ নিজের try/catch-এ, ফেল করলে Log.w + null return (আগের মতো fail-open; null মানেই synthetic-ও বানানো যায়নি)।
- **পুনঃব্যবহৃত হেল্পার (আগের, অপরিবর্তিত):** `newLinkAddress(fakeAddr, prefix)` ও `newRouteInfo(dest, gatewayAddr, iface)` — `fakeLinkProperties()`-এর reflection হেল্পার।
- **নতুন হেল্পার (৬টি, একই প্যাটার্ন — `getDeclaredConstructor`/`getDeclaredMethod` + `setAccessible`, লাইন ৩৩৮–৩৭৪):** `newLinkProperties()` (no-arg ctor), `newIpPrefix(String)`, `setInterfaceName(LinkProperties, String)`, `addLinkAddress(LinkProperties, LinkAddress)`, `addDnsServer(LinkProperties, InetAddress)`, `addRoute(LinkProperties, RouteInfo)`।
- **ভুল কমেন্ট ঠিক করা:** "Built with PUBLIC android.net API ONLY" দাবি মুছে সত্য লেখা হয়েছে — সব hidden সদস্য reflection-only; তবে synthetic পথ fake-এর থেকে আলাদা, ছোট reflection সেট ব্যবহার করে (no-arg ctor + add* মেথড; copy ctor ও set* bulk setter নেই), তাই fake-এর copy/set* reflection ফেল করলেও এই পথ চলতে পারে।
- **আচরণ অপরিবর্তিত:** profile fake IP থেকে synthetic, DNS = gateway, gateway দিয়ে একটাই default route, আসল অবজেক্ট null/খারাপ হলে wlan0 / /24 / 0.0.0.0/0 ডিফল্ট, আসল ঠিকানা কখনো ফলে ঢোকে না। `fakeLinkProperties()`, hook/dispatcher লজিক ও audit লাইন ছোঁয়া হয়নি।
- **ছোঁয়া হয়নি:** build.yml (বেসেরটাই ঠিক), xCam (সরানোই আছে, কিছু ফেরানো হয়নি), অন্য কোনো ফাইল নয়।

## যাচাই (এখানে — কম্পাইল নয়)
- নিষিদ্ধ direct কলের grep: `new LinkProperties(`, `new IpPrefix(`, `new LinkAddress(`, `new RouteInfo(`, `.setInterfaceName(`, `.addDnsServer(`, `.addLinkAddress(`, `.addRoute(` — প্রতিটি 0 হিট।
- বন্ধনী-ব্যালান্স (string/comment বাদ দিয়ে): `{}` 69/69, `()` 189/189, `[]` 7/7 — OK।
- মেথড ও নতুন হেল্পার পুরোটা আবার পড়ে দেখা হয়েছে।
- এখানে কম্পাইল করা হয়নি — প্রমাণ শুধু পরের সবুজ GitHub Actions বিল্ড (NOT_DONE দেখুন)।

## Patch 45 টেস্ট করার তালিকা (ফোনে — Diagnostics #21)
1. বিল্ড: `:Bcore:compileDebugJavaWithJavac` পাস করে, ৬ এররের একটিও আর নেই, APK artifact আসে।
2. Diagnostics #21-তে getLinkProperties synthetic লাইন (আগের মতো — P44-এর টেস্ট তালিকা দেখুন)।
3. বাকি #21 চেক (MMKV, Hook Health, native ধাপ-লাইন) অপরিবর্তিত — P44-এর তালিকা দেখুন।

## Patch 44 — xCam / C Lab সম্পূর্ণ অপসারণ (ব্যবহারকারীর নির্দেশ) + বাকি সব কাজ রাখা (2026-12-03)

## কেন
P42 বিল্ড step 5-এ ফেল করেছে (`platforms;android-37` পাওয়া যায়নি — API 37 পাবলিক SDK রেপোতে এখনো নেই)। Patch 43 (ফিক্স: xCam-এর compileSdk 37→36 + JDK 21) halted — আর এগোনো যাবে না। ব্যবহারকারী বলেছেন: "xCam বাদে বাকি যে সকল কাজ সে গুলো করো"। তাই xCam-এর বিল্ড ঠিক করার বদলে xCam-ই পুরো সরিয়ে দেওয়া হলো — Patch 43-এর নম্বর স্কিপ করা হয়েছে, এটা Patch 44।

## কী সরানো হয়েছে (file:line)
- **`third_party/xcam/` — পুরো vendored xCam সোর্স ট্রি (৭৬ ফাইল) মুছে ফেলা হয়েছে।** `app/src/main/assets/clab/LICENSE-xCam-GPL-3.0.txt` + খালি `clab/` ডিরেক্টরিও মুছে ফেলা হয়েছে। prebuilt APK P41 থেকেই নেই।
- **`.github/workflows/build.yml` — xCam স্টেপ দুটো মোছা:** "Build xCam from source (Patch 41)" ও "Copy xCam APK into CloneLab assets (Patch 41)"। Step 5-এর sdkmanager তালিকা থেকে `"platforms;android-37"` ও `"build-tools;36.0.0"` বাদ — তালিকা এখন pre-P41-এর মতোই (platforms 28/29/30, build-tools 30.0.3/29.0.2/28.0.2, platform-tools, ndk;21.4.7075529, cmake;3.22.1); বেসের build.yml-এর সঙ্গে হুবহু মিলে গেছে বলে build.yml এই zip-এ নেই (বদল নেই)। xCam-এর compileSdk ছোঁয়া হয়নি, JDK 21 স্টেপ যোগ করা হয়নি।
- **C Lab UI — পুরো সেকশন মোছা (`UserProfileActivity.kt` 2461 → 1986 লাইন):** `addPatch30CLabFields()` সম্পূর্ণ, `updateClabFieldsVisibility()` ও `updateClabMicHint()`, C Lab ফিল্ড ডিক্লারেশন, মিডিয়া পিকার, প্রোফাইল-খোলা অটো-ইনস্টল ট্রিগার (`markProfileAutoAttempt` / `runDualInstall`), "INSTALL C LAB NOW" ও "Open C Lab app" বোতাম, C Lab scope চেকবক্স। "Open Xposed page" বোতামটিও শুধু C Lab-এর জন্যই ছিল বলে সেকশনের সঙ্গে গেছে — Xposed পেজে যেতে আগের মতো XpActivity-র নিজের এন্ট্রি পয়েন্ট ব্যবহার করতে হবে।
- **`XpActivity.kt` (178 → 154 লাইন):** `onStart()`-এর C Lab অটো-ইনস্টল ব্যাকআপ (`ensureDualInstalledForAllUsers`) মোছা; Xposed মডিউল লিস্ট পেজ অপরিবর্তিত।
- **`CLabInstaller.kt` ও `CLabSettingsWriter.kt` — ডিলিট।** এডিটের পর কোডে আর কোনো রেফারেন্স ছিল না।
- **`LogsActivity.kt` (972 → 907 লাইন):** C Lab আউটপুট ব্লক ("C Lab: Xposed…", "C Lab camera:…", "C Lab mic:…") ও দুটি C Lab seed ব্লক মোছা; বাক্যটি এখন "camera/mic content is no longer faked (removed in Patch 44)"।
- **Bcore C Lab default-deny লজিক মোছা:** `XposedConfig.CLAB_PACKAGE` কনস্ট্যান্ট + `BXposedManagerService` isModuleScoped / isModuleScopedForUser / setModuleScope-এর C Lab বিশেষ-নিয়ম — এখন কোনো মডিউলই বিশেষ নয়: scope এন্ট্রি না থাকলে সব মডিউল সব ক্লোনে লোড হয় (আগের আচরণ)। per-clone scope মেকানিজম নিজে অক্ষত আছে (যেকোনো মডিউলের জন্য কাজ করে)। `BActivityThread` ও `CameraCharacteristicsHook`-এর C Lab-সংক্রান্ত কমেন্ট আপডেট করা হয়েছে।
- **Orphaned strings:** C Lab / xCam স্ট্রিং `app/src/main/res/values/*.xml`-এ ছিল না (0 হিট) — মোছার কিছু ছিল না।

## কী রাখা হয়েছে (সব যাচাই করা)
- **Patch 42 MMKV ফিক্স (পুরো):** `CrashHandler` (`NativeLib.crash.*`), `CopyExecutor` (FLAG_SYSTEM sync extract + verify), `CreatePackageExecutor` (lib preserve + `dropScheduledExtract`), `NativeUtils` (unique temp + fsync + size/CRC verify + rename), launch gate `waitForNativeLibs` (`PackageManagerCompat:625` + `BActivityThread` কল)।
- **Patch 41-র non-xCam সবকিছু:** NativePropertyHook ধাপভিত্তিক error capture (`NativeCore.getNativePropertyHookStatus` + BoxCore.cpp JNI), HookHealth proxy flush ফিক্স (`preserveBuffered`), `getPackageInfo` audit-এ `pkg=`/`flags=` context, synthetic LinkProperties fail-open (`IConnectivityManagerProxy.fakeLinkProperties`), OsStub ব্যর্থ-stat পাথ-লগ।
- **Patch 40 ক্র্যাশ ফিক্স** (`ContentProviderStub`/`SystemProviderStub` fixProviderArgs + safeDefault, `throw e.getCause()` 0) ও তার আগের সব প্যাচ।
- **Dormant ডেটা-মডেল (ইচ্ছাকৃতভাবে রাখা, কিছু ফেক করে না):** `VirtualUserSettings`-এর camera/mic ফিল্ড + getter/setter, `VirtualProfileStore`-এর `_clab_*` স্টোর কী, `BlackBoxLoader`-এর camera/mic seed — মডিউল নেই বলে এগুলো পড়ার কেউ নেই; শুধু স্টোরড মান বসে থাকে। সরানো হয়নি, কারণ স্টোরড প্রোফাইল/ডেটা-মডেল বদলানো ঝুঁকিপূর্ণ (NOT_DONE দেখুন)।

## GitHub-এ পুরোনো ফাইল প্রসঙ্গ (সৎ সীমা)
zip দিয়ে মুছে-ফেলা ফাইল ওঠে না — `unzip -o` শুধু zip-এ থাকা ফাইল overwrite করে; `git add -A` শুধু worktree-তে আসলে মুছে-যাওয়া ফাইল stage করে। তাই P44 আপলোডের পরেও GitHub-এ `third_party/xcam/` (৭৬ ফাইল, P42-র extract থেকে), `app/src/main/assets/clab/LICENSE-xCam-GPL-3.0.txt`, `CLabInstaller.kt`, `CLabSettingsWriter.kt` থেকে যাবে। এগুলো বিল্ডে কোনো প্রভাব ফেলে না (xCam বিল্ড স্টেপ নেই, root `settings.gradle`-এ xCam নেই, CLab ফাইল দুটো dead code — রেফারেন্স নেই বলে ডাকা হয় না, কম্পাইল হয়)। P44-এ `.github/workflows/unzip.yml`-এ rm লাইন যোগ করা হয়েছে — **পরের আপলোডের** extract-এ ওই পাথগুলো মুছে যাবে (এই আপলোড পুরোনো workflow-তেই চলে, তাই এবার নয়)। এখনই মুছতে চাইলে GitHub web UI থেকে ওই ৪ পাথ মুছে ফেলতে হবে।

## Patch 44 টেস্ট করার তালিকা (ফোনে — Diagnostics #21)
1. বিল্ড: step 5 pre-P41 প্যাকেজ তালিকায় পাস করে, xCam স্টেপ নেই, CloneLab APK আপলোড হয়।
2. Meto প্রথম ক্লিকে LoginActivity/Home-এ পৌঁছায় কিনা — প্রথম লঞ্চে `UnsatisfiedLinkError` / "device info is not reported" আসে কিনা (P42 ফিক্সের প্রমাণ)।
3. Hook audit-এ `NativeLib.extract.libmmkv.so` PROFILE লাইন (verified size+crc)।
4. Hook Health-এ 50 proxy লাইন OK (SKIPPED নয়); native-hook লাইন এখনো FAILED হলে ফেল করা ধাপের নাম থাকে কিনা; `pkg=` লাইন; synthetic LinkProperties লাইন।
5. প্রোফাইল স্ক্রিনে C Lab সেকশন নেই, কোনো missing-asset টোস্ট নেই; Xposed Setting পেজে কোনো C Lab মডিউল নেই।
6. পুরোনো অ্যাকাউন্ট এখনো ফেরে কিনা — সেটা এই প্যাচের বাইরে (NOT_DONE দেখুন)।

## Patch 42 — MMKV torn-.so ক্র্যাশ ফিক্স: atomic .so কপি + verify-then-mark + ইনস্টলে synchronous extraction + launch gate (2026-12-03)

## কেন
Diagnostics #20 (1461 লাইন, iQOO, user 0–2, P40 বিল্ড): প্রথম লঞ্চে user 1-এ Meto `Application.onCreate → MMKV.loadLibrary("mmkv")` থেকে `UnsatisfiedLinkError: dlopen failed: ".../blackbox/data/app/com.metokj.meto/lib/libmmkv.so" has invalid shdr offset/size: 587416/1856` — 4 সেকেন্ড পরে relaunch সফল। P40-র provider ক্র্যাশ ঠিক আছে (#20-তে 0 SecurityException / "Calling uid") — প্রথম ক্লিকের "device info is not reported" এখন এই ক্র্যাশ থেকে আসে। টাইমলাইন মেলে: user 1 ইনস্টল 14:39:42 → লঞ্চ 1.2 সেকেন্ড পরে → ক্র্যাশ; user 0 ইনস্টল → লঞ্চ 26 সেকেন্ড পরে → সফল।

## মূল কারণ (file:line প্রমাণসহ)
- **দুই ইনস্টল পথ, একটাই lazy+async:** স্টোরেজ থেকে APK ইনস্টলে `.so` কপি হয় synchronous (`CopyExecutor.java:26-28` → `NativeUtils.copyNativeLib`)। কিন্তু host-ইনস্টল অ্যাপ (FLAG_SYSTEM — Meto-র স্বাভাবিক পথ) সেই কপি স্কিপ করে (`if (!option.isFlag(FLAG_SYSTEM))` গার্ড)। বদলে `.so` extraction lazy + async: `PackageManagerCompat.java:554-573` `generateApplicationInfo()` → `scheduleNativeLibsExtract()` (:493-510, single-thread ExecutorService; `sExtractScheduled` Set `packageName@sourceDir` key দিয়ে dedup) → `extractNativeLibs()` (:512-529) → `NativeUtils.copyNativeLib()`। ইনস্টল, লঞ্চ বা `BActivityThread.handleBindApplication` — কোথাও extraction-এর জন্য অপেক্ষা করা হয় না (কোডে কোনো Future/await/latch নেই)।
- **TORN WRITE:** `NativeUtils.java:84-86` সরাসরি final পাথে লেখে (`FileOutputStream(libFile)`) — temp ফাইল নেই, rename নেই, fsync নেই। কপি চলার সময় concurrent `loadLibrary` ছেঁড়া prefix পড়ে; section-header টেবিল (offset 587416, size 1856) ছেঁড়া ফাইলের শেষের বাইরে থাকে বলে linker "invalid shdr offset/size" বলে। কপি byte-for-byte (repack/strip/align নেই) — 16KB page size কারণ নয়, ফিক্স লাগে না।
- **গিলে-ফেলা error + শর্তহীন marker:** `extractNativeLibs()` প্রতি APK-তে `catch (Throwable ignored)` (:523-528); scheduler কপি ফেল করলেও `.libs_extracted` লিখে (:500-501); `sExtractScheduled` key শুধু বাইরের catch-এ মোছে (:505-507), ভেতরের গিলে-ফেলা ব্যর্থতায় নয় — তাই ওই `pkg@sourceDir` key আর কখনো re-schedule হয় না। marker (`:470-482`) শুধু sourceDir স্ট্রিং রাখে; কোনো `.so`-র existence/size যাচাই করে না।
- **WIPE RACE:** `CreatePackageExecutor.java:21` ইনস্টল শুরুতে পুরো app dir মোছে (lib/ + marker), তারপর খালি lib বানায় (:24-25)। lib dir সব ইউজারের শেয়ার্ড (`BEnvironment.java:184-193`: `getAppLibDir()` = `blackbox/data/app/<pkg>/lib`, per-user নয়)। তাই user 2 ইনস্টল করলে user 1-এর ভালো lib মুছে যায়; আর wipe-এর আগে extraction চললে marker চলে যায় কিন্তু key থেকে যায় — lib আর কখনো re-extract হয় না।
- **copySo latent bug (`NativeUtils.java:102`):** `read() > 0` (0 ফিরলে কপি নীরবে শেষ), try/finally নেই (exception হলে unflushed ছেঁড়া prefix থাকে)।
- **কোথাও integrity যাচাই নেই:** pre-copy skip চেক শুধু `length == entry.getSize()` (:80); `ZipEntry.getCrc()` কোথাও ব্যবহৃত হয় না; post-copy চেক নেই।

## কী ঠিক করা হয়েছে (file:line)
- **`NativeUtils.java` — atomic write:** প্রতি `.so` এখন একই ডিরেক্টরিতে UNIQUE temp ফাইলে লেখা হয় (`File.createTempFile(".tmp-", "-" + libName, nativeLibDir)` — fixed নাম নয়, তাই দুই প্রসেস একসঙ্গে কপি করলেও temp নাম ভাগ হয় না), তারপর `getFD().sync()`, verify, তারপর `renameTo()` final পাথে। কপি চলাকালীন final পাথে কিছু দেখা যায় না। rename ফেল করলে temp মুছে throw — ছেঁড়া final ফাইল থাকে না।
- **`NativeUtils.java` — verify-then-skip/copy:** skip শুধু যখন ডিস্কের ফাইল size + CRC দুটোই APK entry-র সঙ্গে মেলে (আগে শুধু size — ছেঁড়া ফাইল length মিলে গেলেও থেকে যেত)। কপির পরেও size + CRC verify; না মিললে throw। প্রতি ফাইলে HookAudit লাইন: `NativeLib.extract.<libName>` — PROFILE (verified, size+crc সহ) / ERROR (ব্যর্থ ফাইল + expected size/crc)।
- **`NativeUtils.java` — copySo ফিক্স:** `> 0` → `!= -1`; try/finally-তে input বন্ধ; output flush করে কিন্তু বন্ধ করে না — caller-ই fsync করে বন্ধ করে (fsync-এর জন্য খোলা FD দরকার)।
- **`NativeUtils.java` — নতুন ডায়াগনস্টিক হেল্পার:** `verifyNativeLibs(apk, libDir)` (সব `.so` size+CRC যাচাই; null = OK, নইলে প্রথম খারাপ ফাইলের actual vs expected + ELF লাইন; কখনো throw করে না), `describeSoFile(file)` (প্রথম 64 byte থেকে little-endian ELF header: size, class 32/64, e_shoff, e_shentsize, e_shnum; section-header টেবিল ফাইলের শেষ ছাড়িয়ে গেলে `TRUNCATED shdr-end=... > size=...`), `expectedSoInfo(apk, libName)`, `extractSoPath(message)` (exception message থেকে `.../*.so` পাথ তোলে)।
- **`PackageManagerCompat.java` — verify-then-mark:** `extractNativeLibs()` এখন `throws Exception` — per-APK `catch (Throwable ignored)` তুলে দেওয়া হয়েছে (সব APK চেষ্টা করে, প্রথম ব্যর্থতা throw করে)। scheduler-এ কপির পর `verifyNativeLibs()` চলে; সব verify হলে তবেই `markNativeLibsExtracted()`; ব্যর্থতায় marker লেখা হয় না, HookAudit ERROR লাইন (`NativeLib.extract`) লেখা হয়, আর `sExtractScheduled` key মোছা হয় — পরের query আবার schedule করে।
- **`PackageManagerCompat.java` — marker atomic + নতুন public হেল্পার:** `markNativeLibsExtracted()` এখন public ও atomic (temp + rename, try/finally-তে close); `readExtractedSourceDir(libDir)` (marker-এর sourceDir পড়ে), `dropScheduledExtract(packageName)` (ওই প্যাকেজের সব `pkg@` key মোছে)।
- **`PackageManagerCompat.java` — launch gate `waitForNativeLibs(packageName, ai)`:** `BActivityThread` থেকে `makeApplication`-এর আগে ডাকা হয়। অ্যাপ container lib dir থেকে লোড হতে গেলে pending extraction শেষ হওয়া পর্যন্ত সর্বোচ্চ ~10s অপেক্ষা করে (100ms poll), তারপর verify করে। timeout বা verify-ফেল হলে host `nativeLibraryDir`-এ fallback করে (marker না থাকলে আগের আচরণই এটা — host .so অক্ষত)। কখনো throw করে না, কখনো চিরকাল ব্লক করে না; fallback হলে `NativeLib.gate` ERROR লাইন লেখে।
- **`CopyExecutor.java` — FLAG_SYSTEM-এ synchronous extraction:** `ps.pkg.baseCodePath` FLAG_SYSTEM ইনস্টলে host APK পাথ (`BPackageManagerService.installPackageAsUserLocked` সেট করে) — তাই ইনস্টল চলাকালীনই `copyNativeLib` + `verifyNativeLibs` + `markNativeLibsExtracted` চলে। fail-open: কপি ফেল করলে ইনস্টল ফেল করে না (return 0) — marker লেখা হয় না, key মোছা হয়, async extraction + launch gate retry করে। non-FLAG_SYSTEM পথ আগের মতোই (ফেল করলে return -1)।
- **`CreatePackageExecutor.java` — wipe consistency:** lib dir শেয়ার্ড বলে দ্বিতীয় ইউজারের ইনস্টলে আর অন্ধভাবে মোছা হয় না — marker-এর sourceDir অপরিবর্তিত AND সব `.so` verify হলে lib dir সরিয়ে রেখে (sibling `.lib-preserved` rename) app dir মোছা হয়, তারপর ফিরিয়ে আনা হয় (marker-সহ, re-extraction লাগে না)। verify ফেল করলে বা sourceDir বদলালে আগের মতো wipe + `dropScheduledExtract()` — যাতে মুছে-যাওয়া lib আবার extract হয়। restore ফেল করলেও key মোছা হয়।
- **`BActivityThread.java` — launch gate কল:** `handleBindApplication`-এ `HotfixManager.inject()`-এর পর, `makeApplication(false, null)`-এর ঠিক আগে `PackageManagerCompat.waitForNativeLibs(packageName, applicationInfo)` (try/catch-এ মোড়া — fail-open)।
- **`CrashHandler.java` — UnsatisfiedLinkError ডায়াগনস্টিক:** uncaught exception-এর cause chain-এ `UnsatisfiedLinkError` থাকলে আর message-এ container lib dir-এর `.so` পাথ থাকলে Slog + HookAudit লাইন লেখে (`NativeLib.crash.<libName>`, ERROR): ফাইলের actual size + ELF header (`e_shoff/e_shentsize/e_shnum`, TRUNCATED হলে শুদ্ধ) + host APK entry-র expected size/crc (পাথ থেকে `<pkg>` পড়ে, best-effort)। ক্র্যাশ ধরা বা `onCreate` retry করা হয় না — অর্ধেক-তৈরি Application নিয়ে retry অনিরাপদ; প্রতিরোধই (atomic write + sync extraction + launch gate) ফিক্স, ডায়াগনস্টিক শুধু প্রমাণ দেয়।
- **ছোঁয়া হয়নি (যাচাই করা):** P40 provider ফিক্স (`ContentProviderStub`/`SystemProviderStub` fixProviderArgs + safeDefault), P41-র সব কাজ (third_party/xcam/ সোর্স ট্রি + build.yml স্টেপ, `NativeCore.getNativePropertyHookStatus`, HookHealth preserveBuffered, `IConnectivityManagerProxy` fakeLinkProperties, `OsStub.java`), Meto-র কোড, MMKV, `getLinkProperties` synthetic ফিক্স।

## Patch 42 টেস্ট করার তালিকা (ফোনে — Diagnostics #21)
1. Meto প্রথম ক্লিকে LoginActivity/Home-এ পৌঁছায় কিনা — প্রথম লঞ্চে `UnsatisfiedLinkError` / "device info is not reported" আসে কিনা।
2. Hook audit-এ `NativeLib.extract.libmmkv.so` PROFILE লাইন (verified size+crc) — ইনস্টলের সময় synchronous কপির প্রমাণ।
3. কোনো ব্যর্থতা থাকলে `NativeLib.extract.*` ERROR লাইন (expected vs actual size/CRC) বা `NativeLib.gate` লাইন + `NativeLib.crash.*` লাইনে ELF/TRUNCATED বিবরণ।
4. দ্বিতীয় ইউজার ইনস্টল করলে প্রথম ইউজারের Meto আগের মতো খোলে কিনা (wipe race)।
5. পুরোনো অ্যাকাউন্ট এখনো ফেরে কিনা — সেটা এই প্যাচের বাইরে (NOT_DONE দেখুন)।

## Patch 41 — Hook health proxy flush + audit enrichment (pkg/net context) + getLinkProperties fail-open + failed-stat পাথ-লগ (2026-12-03)

## কেন
Diagnostics #19 (1036 লাইন, iQOO, user 0–1, P39 বিল্ড) তিনটি অডিট-অন্ধত্ব দেখিয়েছে, আর Worker C-র তদন্ত "device info is not reported"-এর প্রার্থী র‍্যাঙ্ক করেছে: (1) Hook Health-এ 50টি `proxy.*` লাইন SKIPPED "not attempted yet" — অথচ একই রানের Hook audit প্রমাণ করে প্রক্সিগুলো কাজ করে (সব PROFILE); (2) `getPackageInfo`-তে একই প্যাকেজ (`com.metokj.meto`) একই রানে PROFILE আবার REAL — কোন প্যাকেজ জিজ্ঞেস করা হয়েছিল লাইনে ছিল না, তাই রায় দেওয়া যাচ্ছিল না; (3) `getLinkProperties` দুই ইউজারেই EMPTY (null) — আসল সার্ভিস null দিয়েছে নাকি ফেক ব্যর্থ হয়েছে, তা জানা যায়নি; (4) #19 লাইন 839, 14:09:30.284-এ `E k2b: Setting email failure: this is not a valid email address` — তার 6ms আগে Meto-র নিজের থ্রেডে `OsStub.stat` ENOENT (File.length() মাপতে গিয়ে ফাইল পায়নি), কিন্তু কোন ফাইল তা জানা যায় না — `OsStub.java:52-55`-এ পাথ-লগ comment-out করা ছিল। এই প্যাচ কোনো নতুন ফেক যোগ করে না — শুধু অন্ধত্বগুলো সারায়, যাতে Diagnostics #20-তে আসল কারণ চেনা যায়।

## মূল কারণ (file:line প্রমাণসহ)
- **Proxy SKIPPED-এর কারণ:** `HookManager.init()` `doAttachBaseContext`-এ চলে — তখনো প্যাকেজ অজানা, তাই `HookHealth.begin(userId, null)` শুধু মেমোরিতে seed করে (`sBegun=false`); `injectAll()`-এর 50টি proxy রেকর্ড `record()` → `tryAutoBeginLocked()` ফেল করে মেমোরিতে বাফার হয়। তারপর `BActivityThread.java:337`-এ `handleBindApplication`-এর শুরুতে `begin(userId, packageName)` ডাকে — পুরোনো কোড `beginLocked(userId, pkg, preserveBuffered=false)` দিয়ে `sResults.clear()` + আবার seed করত — বাফার করা 50টি proxy রেকর্ড মুছে যেত। #19-এর প্রমাণ হুবহু মেলে: proxy লাইন সব SKIPPED, অথচ `begin()`-এর পরে রেকর্ড হওয়া native/fake লাইনগুলো (JniHook, `fake.fakeSystemProperties`, Build) OK — কারণ সেগুলো মুছে ফেলার পরে লেখা হয়েছে।
- **নিজের প্যাকেজের REAL — লিক নয়, classifier artifact:** `GetPackageInfo` হুক virtual lookup সফল হলে সরাসরি ফেরত দেয়; fall-through শুধু `isHostVisiblePackage` হলে — `com.metokj.meto` host-visible নয় (`AppSystemEnv.java:66`-এর তালিকায় webview আছে, meto নেই)। একই প্যাকেজ PROFILE ও REAL দুটোই পড়েছে — fall-through হলে সবসময় REAL হতো। আসল কারণ: `PackageManagerCompat.java:353` — `signatures` শুধু `GET_SIGNATURES` ফ্ল্যাগে ভরে; classifier `flag 0` দিয়ে expected আনত (signatures null) — তাই `GET_SIGNATURES`-সহ কল version মিললেও signature-তুলনায় REAL হতো।
- **webview REAL — আসল fall-through, by-design:** `com.google.android.webview` `AppSystemEnv.java:66`-এ host-visible তালিকায় আছে (না থাকলে ক্লোনের WebView ভাঙে — `ResolveContentProvider`-সহ একই নীতি)। মান: হোস্ট WebView-র version + Google-র signature — ডিভাইস-নির্দিষ্ট নয়, একই WebView ভার্সনের সব ফোনে একই মান; আর Chrome ভার্সন WebView UA-তেই বেরিয়ে যায় (Meto UA পড়ে — #18/#19-এ UA = Identity)। তাই per-device লিক নয়; P41-তে ফেক করা হয়নি।
- **getPackageInfo null (EMPTY) — চুক্তি-সঠিক:** binder null ফেরালে `ApplicationPackageManager` `NameNotFoundException` ছোঁড়ে, অর্থাৎ "ইনস্টল নেই" — এটাই সঠিক উত্তর; কোনো অ্যাপের collector এই exception সামলাতে বাধ্য। কোন প্যাকেজে null তা #19 থেকে জানা যায় না (value শুধু "null") — P41-র `pkg=` context #20-তে জানাবে।
- **getLinkProperties null — শাখা অজানা ছিল:** `fakeLinkProperties()`-এর catch null ফেরাত (fail-closed), আর আসল সার্ভিসও null দিতে পারে — দুই শাখার লাইন একরকম (EMPTY, value=null) ছিল। কোন শাখা তা কোড পড়ে নির্ধারণ করা যায় না — তাই P41 দুই শাখাই আলাদা করে রেকর্ড করে + fail-open দেয়।

## কী ঠিক করা হয়েছে (file:line)
- **`HookHealth.java` — proxy flush ফিক্স:** `begin(userId, packageName)` এখন real packageName-এ `beginLocked(userId, pkg, preserveBuffered=true)` ডাকে — এই স্টার্টে বাফার হওয়া রেকর্ড (injectAll-এর 50 proxy) ফাইলে যায়। null packageName-এ (doAttachBaseContext) এখনো বাফার মোছে — reused প্রসেসে পুরোনো স্টার্টের ফল পরের স্টার্টে টিকে না। `tryAutoBeginLocked()` আগে থেকেই preserve করত — এখন দুই পথ একমত। `injectHook()` ফেল করলে `HookManager.injectAll()` আগেই `recordFailed` করত — এখন সেই FAILED লাইনও ফাইলে টিকবে (আগে মুছে যেত)। ফলে SKIPPED মানে এখন সত্যিই attempt হয়নি।
- **`HookHealth.java` — native ধাপ-লাইন:** `writeLocked()`-এর শুরুতে `refreshNativePropertyHookLocked()` — `native.NativePropertyHook.install` লাইন FAILED হলে `NativeCore.getNativePropertyHookStatus()` (Worker B, `NativeCore.java:155`, `public static native String`, no-arg) reflection-এ ডেকে reason বদলে দেয় (ধাপ + error code, যেমন `shadowhook_init=0 bytehook_init=0 hook_all:... installed=1 mandatory_ok=1`; cap 300 অক্ষর)। মেথড না থাকলে বা null/খালি ফেরালে পুরোনো reason থাকে — reflection বলে বিল্ড ভাঙে না। status বদলানো হয় না (BoxCore.cpp-র `isInstalled()` aggregate-ই status নির্ধারণ করে)।
- **`HookAudit.java` — per-call context:** নতুন `ThreadLocal<String> sCallContext` + `setCallContext()` / `takeCallContext()`। হুক ফেরার ঠিক আগে context বসায়; dispatcher `record()`-এ `finally`-তে একই থ্রেডে সেটা নিয়ে value-র আগে জোড়ে (`context + " | " + preview`)। `takeCallContext()` `record()`-এর একদম শুরুতে চলে — unwatched মেথডের context-ও পরের কলে লিক করে না। Dedup আগের মতোই first-seen/source-change — লেখা লাইনে ওই কলেরই context থাকে।
- **`HookAudit.java` — getPackageInfo classifier ফিক্স:** `matchesProfile`-এর `getPackageInfo` শাখায় এখন এক পাশে signatures null হলে শুধু version (versionName/versionCode) মেলায়; দুই পাশেই থাকলে আগের মতো `sameSignatures`। fall-through মাস্ক হয় না — fall-through মানেই virtual lookup ফেল, অর্থাৎ `expected == null` → আগেই REAL। ফলে `GET_SIGNATURES`-সহ নিজের প্যাকেজের কল আর মিথ্যা REAL পড়বে না।
- **`HookAudit.java` — failed-stat রেকর্ড:** নতুন `recordFailedStat(path)` — প্রতি distinct পাথ প্রথমবার এক লাইন (`api=OsStub.stat`, source=EMPTY, value=পাথ), প্রসেস-স্থানীয় `sSeenFailedStats` দিয়ে dedup। সফল stat কখনো রেকর্ড হয় না — লগ ফ্লাড করে না।
- **`IPackageManagerProxy.java` — GetPackageInfo context:** `hook()`-এ `HookAudit.setCallContext("pkg=" + packageName + " flags=" + flag)` (`:192`)। flags raw int (`GET_SIGNATURES` = 64, `GET_META_DATA` = 128) — ফ্ল্যাগই PROFILE-vs-REAL ওলটপালট ব্যাখ্যা করে। আচরণ অপরিবর্তিত — শুধু অডিট লাইনে `pkg=` + `flags=` যোগ হয়।
- **`IConnectivityManagerProxy.java` — getLinkProperties fail-open (A):** নতুন `syntheticLinkProperties(real)` — profile `effectiveLocalIp()` + `gatewayOf(ip)` দিয়ে minimal `LinkProperties` (DNS = gateway, একটাই default route via gateway; interface আসলটার, না থাকলে `wlan0`; prefix আসল link address-এর, না থাকলে 24)। শাখা-বিশ্লেষণ (কোড পড়ে): `fakeLinkProperties()` শুধু তার hidden-API reflection-এই ফেল করতে পারে (copy constructor, LinkAddress/RouteInfo constructor, setLinkAddresses/setDnsServers/setRoutes — `parseIp` খাঁটি Java, আসল অবজেক্টের public getter ফেল করে না)। তাই synthetic শুধু **public** android.net API-তে বানানো (`new LinkProperties()`, `LinkAddress(InetAddress, int)`, `RouteInfo(IpPrefix, InetAddress, String)`, `addLinkAddress`/`addDnsServer`/`addRoute`/`setInterfaceName`) — যে reflection ফেল করেছে, সেটা এই পথে নেই। আসল অবজেক্ট পড়া defensive try/catch-এ (ফেল করলে ডিফল্ট দাঁড়ায়, build মরে না)। আসল সার্ভিস null দিলেও আর null নয় — synthetic ফেরে। আসল ঠিকানা কখনো synthetic-এ ঢোকে না। synthetic নিজেও ফেল করলে null — পুরোনো আচরণ, ক্র্যাশ নয়।
- **`IConnectivityManagerProxy.java` — fake-fail ডায়াগনস্টিক:** `fakeLinkProperties()`-এর catch-এ এখন `HookAudit.setCallContext("fakeFailed: " + shortCause(t))` + `HookAudit.record("IConnectivityManagerProxy", "getLinkProperties", true, null, t)` — ERROR লাইন (first-seen) + dispatcher-এর PROFILE লাইন (source-change) একসঙ্গে বলে: ফেক ফেল করেছে AND synthetic দেওয়া হয়েছে। হুকে context: আসল null হলে `net=<arg0> real=null synthetic`, ফেক ফেল হলে `net=<arg0> iface=<iface> fakeFailed synthetic`, ফেক সফল হলে `net=<arg0> iface=<iface>`। `args[0]` int (পুরোনো `getLinkProperties(int)`) বা Network — দুটোতেই `String.valueOf` চলে।
- **`OsStub.java` — failed-stat পাথ-লগ (B):** `invoke()`-এ stat কলের আসল পাথ `ThreadLocal sStatOrigPath`-এ রাখা হয় (redirect-এর আগে — হুক শুধু redirected পাথ দেখে); `stat` হুকের catch-এ `recordFailedStat(args)` ডাকে — value আসল পাথ, redirect বদলে থাকলে `orig => redirected`। শুধু ব্যর্থ stat, first-seen per path। সফল পথে `finally`-তে ThreadLocal মোছে। পাথ না জেনে ইমেইল seed করা হয়নি — সেটা এই প্যাচে নয়।

## xCam সোর্স-বিল্ড (ব্যবহারকারীর বদলানো নির্দেশ — prebuilt APK নয়)
- ব্যবহারকারী বলেছেন prebuilt APK নয় — সোর্স কোড রিপোতে থাকবে, বিল্ডের সময় অটোমেটিক বিল্ড হবে। তাই prebuilt `app/src/main/assets/clab/xCam-v1.2.apk` আর কমিটেড ফাইল নয় — ওয়ার্কিং কপি থেকে মোছা হয়েছে; রুট `.gitignore` ছোঁয়া হয়নি (negation যোগ করা হয়নি — asset পথ আগের মতোই ignored, APK এখন বিল্ড আউটপুট)।
- xCam v1.2 সোর্স (hazbu/xCam, ট্যাগ v1.2, কমিট 8ae5b34be4ed385d835b0c17597aa57e7064d661, 2026-10-15 "Fix webRTC") `third_party/xcam/`-এ vendored — 76 ফাইল, GPL-3.0 LICENSE অক্ষত, সোর্সে কোনো বদল নেই (Kotlin `lowercase()` ×5 যেমন ছিল তেমনই; `third_party/xcam/README.md`-এ vendoring নোট)।
- আকৃতি: nested standalone প্রজেক্ট — CloneLab AGP 4.0.1 / Gradle 6.x / Kotlin 1.4.31 / compileSdk 30-এর সাথে মেশানো যায় না (xCam চায় AGP 9.3.1 / Gradle 9.5.0 / compileSdk 37 / targetSdk 36 / minSdk 28, Kotlin-DSL + version catalog)। একই বিল্ডে আলাদা মডিউল অসম্ভব — প্রমাণসহ বাতিল।
- `.github/workflows/build.yml`: SDK প্যাকেজে `platforms;android-37` + `build-tools;36.0.0` যোগ; নতুন স্টেপ "Build xCam from source" (JDK 17 active থাকতে, `./gradlew assembleDebug -PAPP_VERSION_NAME=1.2 -PAPP_VERSION_CODE=12` — debug বিল্ড, keystore লাগে না); তারপর "Copy xCam APK into CloneLab assets" স্টেপ (`test -s` গার্ডসহ — APK না থাকলে বিল্ড থামবে) CloneLab assemble-এর ঠিক আগে — APK `app/src/main/assets/clab/xCam-v1.2.apk` হিসেবে বসে। CLabInstaller-এর asset পথ অপরিবর্তিত। সোর্স-বিল্ডের প্রমাণ শুধু পরের সবুজ GitHub Actions বিল্ড + Diagnostics #20 (missing-asset টোস্ট না আসা, C Lab ইনস্টল হওয়া)।

## NativePropertyHook — ব্যর্থতা bytehook_init-এ সংকুচিত + ধাপভিত্তিক error capture
- #19-তে দুই ইউজারেই `native.NativePropertyHook.install` FAILED। কোড-বিশ্লেষণে ফেল করা ধাপ `bytehook_init()`-এ সংকুচিত হয়েছে (vendored `bytehook.c`-তে `bytehook_hook_all` NULL ফেরে শুধু init-errno বা OOM-এ; OOM অবিশ্বাস্য) — কিন্তু তার ৫ সাব-স্টেপের (linker/sig/CFI/safe/hub) কোনটি, তা কোড থেকে নির্ধারণ করা যায়নি। init-অর্ডার ঠিক আছে (আগে shadowhook, পরে bytehook), লাইব্রেরি/সিম্বল নাম ঠিক আছে, ডাবল-init সংঘাত নেই।
- আসল কারণের ফিক্স নয়, error capture: `NativePropertyHook.cpp`-এ প্রতি ধাপের code + প্রতি সিম্বলের hook ফলাফল (`bytehook_hooked_t` কলব্যাক `onHooked()`) ধরা হয়; `BoxCore.cpp`-এ health ব্লকে detail string; `NativeCore.getNativePropertyHookStatus()` (Java, no-arg, `NativeCore.java:155`) — ফরম্যাট যেমন `shadowhook_init=0 bytehook_init=3 hook_all:__system_property_get=-1 ... installed=0 mandatory_ok=0` (bytehook code: 3=SYM, 9=SIG, 24=CFI, 26=SAFE, 27=HUB; সিম্বল: 0=হুক হয়েছে, -1=hook_all NULL, 10=DLMTR, 13=NOSYM, 255=এখনো কোনো caller import করেনি)। HookHealth FAILED লাইনে এখন ধাপ + code থাকবে — "see logcat" নয়। `isInstalled()`-এর অর্থ বদলানো হয়নি; fail-open অপরিবর্তিত (native ফেল করলেও Java Pine হুক চলে)।
- সন্দেহভাজন (ফোনে অযাচাইকৃত): `bh_linker.c`-এ API 36+ শাখায় `g_dl_mutex`-এর জন্য শুধু `__dl_g_dl_mutex` চেষ্টা, fallback নেই; `bh_cfi.c`-এ `__cfi_slowpath` সিম্বল না পেলে ফেল। আসল ফিক্স vendored `third_party/bytehook` / `shadowhook`-এ লাগতে পারে — এই প্যাচে ছোঁয়া হয়নি।

## "device info is not reported" — প্রমাণের র‍্যাঙ্কিং (Worker C তদন্ত, #19)
- সবচেয়ে শক্তিশালী: k2b ইমেইল ব্যর্থতা (14:09:30.284) — 6ms আগে Meto-র নিজের থ্রেডে File.length() ENOENT; Identity-তে Accounts: 0-র সাথে সংগত। কিন্তু কোন ফাইল তা অজানা — OsStub পাথ-লগ #20-তে জানাবে।
- দ্বিতীয়: getLinkProperties null — একমাত্র খালি-ফেরা নেটওয়ার্ক API; P41 fail-open synthetic দেয়।
- তৃতীয়: NativePropertyHook FAILED — নেটিভে আসল মান লিক করে, কিন্তু Meto নেটিভভাবে property পড়েছে তার প্রমাণ #19-এ নেই; mismatch দুই ক্লিকেই সমান, অথচ মেসেজ শুধু প্রথম ক্লিকে।
- দুর্বলতম: FCM failure (14:09:55) — HomeActivity (14:09:41)-র পরে; প্রথম ক্লিকের মেসেজের কারণ নয়।
- পুরোনো অ্যাকাউন্ট ফেরার চ্যানেল (public IP / Firebase / GAID / শেয়ার্ড স্টোরেজ) এই প্যাচে বন্ধ হয়নি — দাবিও করা হচ্ছে না।

## Patch 41 টেস্ট করার তালিকা (ফোনে)
1. Patch 41 বিল্ড সবুজ হয় কি না (এটাই এই প্যাচের প্রমাণ) — APK artifact আসে কি না।
2. Diagnostics #20-তে `=== HOOK HEALTH ===`-এ 50টি `proxy.*` লাইন আর SKIPPED নয় — OK হবে (যেগুলো সত্যিই attempt হয়নি, শুধু সেগুলো SKIPPED + কারণসহ)। `native.NativePropertyHook.install` FAILED থাকলে reason-এ ধাপ + error code থাকবে (`shadowhook_init=... bytehook_init=... hook_all:... installed=... mandatory_ok=...`), "see logcat" নয়।
3. `getPackageInfo` লাইনে এখন `pkg=<package> flags=<int> | PackageInfo{...}` — নিজের প্যাকেজের কল PROFILE হবে (GET_SIGNATURES-সহও); webview-র কল আগের মতোই REAL (by-design); EMPTY লাইনে `pkg=` দেখে জানা যাবে Meto কোন প্যাকেজ খুঁজছিল।
4. `getLinkProperties` লাইনে `net=... real=null synthetic` বা `fakeFailed synthetic` বা `iface=...` — আর EMPTY থাকবে না (synthetic ফিরলে PROFILE)। fake ফেল করলে তার ঠিক আগে একটা ERROR লাইনও থাকবে (`fakeFailed: <কারণ>`)।
5. Meto লগইন-ক্লিকের সময় `OsStub.stat` EMPTY লাইনে ব্যর্থ stat-এর পাথ দেখা যাবে (`orig => redirected` থাকলে দুটোই) — #19-র k2b ইমেইল ব্যর্থতার 6ms আগের ENOENT কোন ফাইল, তা চেনা যাবে।
6. পুরোনো অ্যাকাউন্ট-লিংক (IP/Firebase/GAID/শেয়ার্ড স্টোরেজ) এই প্যাচের বাইরে — এই প্যাচ শুধু ডায়াগনস্টিক সারায়, লিংক চ্যানেল বন্ধ করে না।

## Patch 40 — LoginActivity ক্র্যাশ ফিক্স + সেন্সর-লিস্ট রহস্যের সমাধান + xCam ডুয়াল-ইনস্টল (2026-12-03)

## কেন
Diagnostics #18 (1452 লাইন, iQOO, 5 user)-এ আসল ক্র্যাশ: user 0-র প্রথম Meto লঞ্চ 12:11:06-এ `LoginActivity.onResume` → `AutofillManager` → `DeviceConfig.getBoolean` → `Settings$Config.getStrings` → `ContentProviderStub.invoke:66` + `SystemProviderStub.invoke:86` → `SecurityException: Calling uid: 10764 doesn't match source uid: 10001`। ব্যবহারকারীর রিপোর্টের সঙ্গে হুবহু মেলে — প্রথম Quick Start ক্লিকে "device info is not reported", দ্বিতীয় ক্লিকে পুরনো অ্যাকাউন্টে লগইন। এই ক্র্যাশই প্রথম ক্লিকের ব্যর্থতা। দ্বিতীয় ক্লিকে পুরনো অ্যাকাউন্ট ফেরা IP/Firebase/GAID/শেয়ার্ড স্টোরেজ দিয়ে হয় — এই প্যাচে সেটা ঠিক হয়নি, দাবিও করা হচ্ছে না। Patch 39-র অডিট `SystemProviderStub` WORKING বলেছিল — রানটাইম ক্র্যাশ প্রমাণ করেছে ওই রায় এই পথে ভুল ছিল; দুটো স্টাবই আবার লাইন ধরে পড়া হয়েছে। সঙ্গে #18-র দ্বিতীয় অসঙ্গতি (user 0-র `getSensorList` একবার "1 sensors", একবার "10 sensors") আর ব্যবহারকারীর অভিযোগ — P39-র xCam মডিউল হিসেবে ইনস্টল হয় কিন্তু ক্লোনের ভেতরে অ্যাপ হিসেবে খোলা যায় না। বেসলাইন: GitHub main HEAD 266ceb6 (P39 আপলোড, 2026-12-03 10:59:48 UTC) — ওয়ার্কিং কপি তার সঙ্গে হুবহু মিলেছে; P39 বিল্ড সবুজ হয়েছে (ব্যবহারকারী নিশ্চিত করেছেন), #18 তখনো ইনস্টল থাকা P38 APK-তে নেওয়া — তাই #18-তে HookHealth/UA ফিক্স নেই, সেটা P39 কোডের বিরুদ্ধে প্রমাণ নয়।

## ক্র্যাশের মূল কারণ (file:line প্রমাণসহ)
- দুই স্টাবেই আগে থেকেই AttributionSource ঠিক করার কোড ছিল, কিন্তু শুধু `args[0]` দেখত — `args[0]` String হলে প্যাকেজ বদল, নইলে AttributionSource হলে ফিক্স। Android 11+ থেকে `IContentProvider.call()`-এর সিগনেচার `call(callingPkg, attributionSource, method, arg, extras)` — `args[0]` হলো callingPkg String, AttributionSource হলো **args[1]** (query/insert/update/delete/bulkInsert/openFile/getType-এও একই অবস্থান)। অর্থাৎ `args[0]`-এ AttributionSource কোনো provider মেথডে, কোনো API লেভেলেই থাকে না (API ≤29-এ এই প্যারামিটারই নেই) — পুরোনো `else if` শাখাটি জন্ম থেকেই dead code ছিল। প্রমাণ রেপোর ভেতরেই: `SystemProviderStub.java`-র `interceptAndroidId` কমেন্টে এই লেআউট পরিবর্তন আগেই লেখা ছিল — শুধু AttributionSource ফিক্সে প্রয়োগ করা হয়নি। `ContentProviderStub.java` ও `ContextCompat.java` বেস-অভিন্ন — বাগটা আপস্ট্রিম BlackBox কোডেই ছিল।
- **10001 কোথা থেকে:** `Settings.java:111-118` (`acquireAndRegisterNewAppIdLPw`) — প্রথম ইনস্টল করা ভার্চুয়াল প্যাকেজ পায় `FIRST_APPLICATION_UID (10000) + mCurrUid(1) = 10001`; `BPackageManagerService.java:837-841`-এর `getAppId()` সেই appId ফেরত দেয়, `PackageManagerCompat.java:579`-এ `ai.uid = p.mExtras.appId` দিয়ে ভার্চুয়াল অ্যাপের `ApplicationInfo.uid = 10001` হয় — ফ্রেমওয়ার্কের `ContextImpl` এই uid দিয়েই AttributionSource বানায়। অর্থাৎ 10001 = CloneLab-এর দেওয়া প্রথম ভার্চুয়াল প্যাকেজের (এখানে Meto) appId।
- **10764 কোথা থেকে:** `BlackBoxCore.java:81`-এ `mHostUid = Process.myUid()`, `:100`-এ `getHostUid()` — ভার্চুয়াল প্রসেস আসলে হোস্ট (CloneLab) প্রসেসের ভেতরেই চলে, তাই Binder calling uid হোস্টেরটাই হয়। ফোনে মিলিয়ে নেওয়া যায়: হোস্ট CloneLab প্যাকেজের uid 10764 হওয়া উচিত (`dumpsys package`)।
- তৃতীয় কল সাইট `MethodParameterUtils.java:19-30`-এর `fixAttributionSourceArgs()`-এ একই বাগ নেই — আগে থেকেই সব args লুপ করে; ছোঁয়া হয়নি। `ContextCompat.fixAttributionSourceState()` (`:26-35`)-ও সঠিক (host pkg + দেওয়া uid, `getNext()`-এ recurse); ছোঁয়া হয়নি।

## কী ঠিক করা হয়েছে (file:line)
- **`ContentProviderStub.java`** — `invoke()` এখন `fixProviderArgs(args)` ডেকে সব args স্ক্যান করে (নতুন `:94`): `args[0]` String → `mAppPkg` (আগের মতো); প্রতিটি AttributionSource → `ContextCompat.fixAttributionSourceState(arg, uid)`, uid নীতি আগের মতোই (Android 14+ হলে `BlackBoxCore.getHostUid()`, নিচে `BActivityThread.getBUid()`)। `method.invoke` এখন try/catch-এ (`:73`): ব্যর্থ হলে `HookAudit.recordPine("ContentProviderStub." + method, "ERROR", cause)` (`:80`) লিখে `safeDefault(method)` (`:121`) ফেরত — পুরোনো `throw e.getCause()` (ক্র্যাশের কারণ) মুছে ফেলা হয়েছে। `safeDefault`: `call()` → খালি `Bundle`, `query()` → খালি `MatrixCursor(_id, name, value)`, `update/delete/bulkInsert` → `0` (null দিলে dynamic proxy unbox করতে গিয়ে NPE হতো), বাকি → `null`। `asBinder` শাখা আগের মতোই সরাসরি invoke (binder পার করে না, AttributionSource বহন করে না)।
- **`SystemProviderStub.java`** — একই ফিক্স (`fixProviderArgs` `:117`, fail-open `:94` + `safeDefault` `:143`); android_id (`:191` PROFILE) ও device-name (`:229` PROFILE) intercept আগের মতোই প্রথমে চলে, অপরিবর্তিত; uid নীতি আগের মতোই সবসময় host uid। নতুন import লাগেনি।
- **সেন্সর-লিস্ট রহস্য — বাগ নয়, অডিট লাইনের দ্ব্যর্থতা (Hypothesis 1 প্রমাণিত):** user 0-র তিন `getSensorList` লাইন (1 → 10 → 1) তিন আলাদা লঞ্চের প্রথম কল — `HookAudit.maybeWrite` শুধু প্রথমবার/source বদলালে লেখে, আর `sSeen` প্রসেস-স্থানীয়। `SensorHook.java:457` (`fakeSensorList`)-এ `if (type != Sensor.TYPE_ALL && spec.type != type) continue;` — per-type কল সঠিকভাবেই ১টা ফেরত দেয়; CPH2487 রোস্টারে ১০টা আলাদা টাইপ (1, 4, 2, 5, 8, 9, 10, 11, 15, 20), তাই `TYPE_ALL` = 10, যেকোনো per-type = 1। ১-সেন্সর কলটা সম্ভবত `getDefaultSensor(PROXIMITY)`-র ভেতরের `getSensorList(8)` (AOSP-তে `getDefaultSensor` ভেতরে `getSensorList(type)` ডাকে)। তিন লাইনই PROFILE — ফ্যাব্রিকেশন ফেল করলে FAKE লেখা হতো; fabrication deterministic + per-type ক্যাশ, তাই ১→১০→১ ওলটপালট হতে পারে না। ফিক্স (শুধু `SensorHook.java`, আচরণ অপরিবর্তিত): নতুন হেল্পার `sensorListPreview(type, size)` (`:448`) — এখন লাইন দেখাবে `type=ALL (-1): 10 sensors (CPH2487)` বা `type=proximity (8): 1 sensors (CPH2487)`; ৪টা কল-সাইটে ব্যবহার (`getSensorList` PROFILE `:229` / FAKE `:237`, `getDynamicSensorList` PROFILE `:305` / FAKE `:313`)। SENSOR_TABLE-র ১০-সেন্সর রো সঠিক — বদলানো হয়নি।
- **xCam ডুয়াল-ইনস্টল (ব্যবহারকারীর অভিযোগের ফিক্স):** P39 শুধু মডিউল ইনস্টল করত (`installXPModule`, USER_XPOSED) — মডিউলের কোনো launcher entry নেই, তাই ব্যবহারকারী খুলতে পারতেন না। এখন `CLabInstaller.kt`-এ `ensureDualInstalledSync()` (`:272`) একই বান্ডেল APK দিয়ে দুটোই করে — **আগে অ্যাপ, তারপর মডিউল** (ক্রমটাই ডিজাইন: `BPackageManagerService.mPackages` একটাই প্যাকেজ টেবিল, শেষ ইনস্টলই একক গ্লোবাল `installOption` জেতে — মডিউল পরে করলে শেষে `FLAG_XPOSED` থাকে, যা মডিউল রোলের দরকার; উল্টো ক্রমে FLAG_XPOSED চুপচাপ মুছে যেত)। অ্যাপ ইনস্টল `BlackBoxCore.get().installPackageAsUser(apkFile, userId)` (`:316`, সাধারণ ক্লোন অ্যাপেরই পথ); মডিউল ইনস্টল P39-র `ensureInstalledSync()` অপরিবর্তিত (`:362`)। অটো-ইনস্টল এখন প্রোফাইল স্ক্রিন খুললেই — Xposed অন আর C Lab অনুপস্থিত থাকলে `markProfileAutoAttempt(userId)` প্রথমবার `runDualInstall()` চালায় (`UserProfileActivity.kt:1559`, XpActivity খোলার ওপর আর নির্ভর করে না; ব্যর্থ হলে স্ট্যাটাস লাইনে কারণ + Install বোতাম ম্যানুয়াল রিট্রাই)। প্রোফাইল স্ক্রিনে "Open C Lab app" বোতাম (`:1590-1635`): ইনস্টল থাকলে `BlackBoxCore.get().launchApk(CLAB_PACKAGE, userId)` (`:1600`) — সাধারণ ক্লোন অ্যাপেরই লঞ্চ পথ; না থাকলে বোতামই ইনস্টল করে তারপর খোলে; লঞ্চ ব্যর্থ হলে টোস্ট + `AppLogger.failure` — আর খালি মডিউল স্ক্রিনে পাঠায় না। স্টেট চেক `CLabInstaller.isAppInstalled()` (`:194`, per-user ডেটা-ডিরের অস্তিত্ব) — `BlackBoxCore.isInstalled()` ব্যবহার করা হয়নি, কারণ মডিউল এনেবল থাকলে ওটা সব ইউজারে সত্যি দেখায় (ফ্যান্টম)। XpActivity `onStart()` (`:113`) এখন ব্যাকআপ হিসেবে `ensureDualInstalledForAllUsers()` — সব বিদ্যমান ইউজারে অ্যাপ + মডিউল। লগিং (নতুন লগ সিস্টেম নয়): প্রতিটি ধাপে `AppLogger` ("CLAB" ডায়েরি লাইন) + `HookAudit.recordPine("CLab.install.module" / "CLab.install.app", "PROFILE"/"ERROR", ...)`; মডিউল লোডের লগ আগেই আছে (`BActivityThread.loadXposed` → `HookHealth.recordModule`)। বান্ডেল APK-র ম্যানিফেস্টে `com.hazbu.xcam.ui.MainActivity` + `MAIN`/`LAUNCHER` আছে — `launchApk` কাজ করার কথা।
- P39 UA ফিক্স অপরিবর্তিত আছে (যাচাই করা: `isStaleVersionAutoUserAgent` + Persona `UA Android` তুলনা)। Autofill/DeviceConfig গ্লোবালি বন্ধ করা হয়নি।

## Patch 40 টেস্ট করার তালিকা (ফোনে)
1. Patch 40 বিল্ড সবুজ হয় কি না (এটাই এই প্যাচের প্রমাণ) — APK artifact আসে কি না।
2. **P39+P40 বিল্ড ইনস্টল করা আছে কি না নিশ্চিত করুন** — Diagnostics-এ `=== HOOK HEALTH ===` সেকশন থাকলেই নতুন বিল্ড; না থাকলে এখনো পুরোনো APK ইনস্টল আছে।
3. প্রথম Meto লঞ্চে app log-এ **কোনো Uncaught exception / SecurityException থাকবে না**, `LoginActivity` resume করবে; DeviceConfig `getBoolean` ডিফল্টে ফিরবে। AttributionSource ফিক্স কাজ করলে `ContentProviderStub.call` / `SystemProviderStub.call`-এ **কোনো ERROR লাইন থাকবে না**; ফিক্স কোনো কারণে না চললে fail-open-এর জন্য ERROR লাইন দেখা যাবে — কিন্তু অ্যাপ ক্র্যাশ করবে না।
4. `getSensorList` লাইনে এখন `type=ALL (-1): 10 sensors (CPH2487)` আর per-type কলে `type=proximity (8): 1 sensors (CPH2487)` (বা অন্য টাইপের নাম) — ১-সেন্সর লাইনে টাইপ দেখা গেলেই Hypothesis 1 ফোনে প্রমাণিত।
5. প্রোফাইল খুললেই C Lab অটো-ইনস্টল হয়; xCam ওই ইউজারের অ্যাপ তালিকায় আসে, খোলে, ভিডিও/ছবি বাছাই কাজ করে; Diagnostics-এ `CLab.install.module` / `CLab.install.app` লাইন আর "CLAB" ডায়েরি লাইন দেখা যায়।
6. User 1-র UA এখন "Android 13; V2310" হয় কি না (P39 ফিক্স — #18-তে এখনো P38 ছিল বলে দেখা যায়নি)।

## Patch 39 — লাইন-ধরে অডিট + ভাঙা হুক ঠিক + Hook health + xCam বান্ডল (2026-12-03)

## কেন
ব্যবহারকারীর অনুরোধ (2026-12-03): "সম্পূর্ণ প্রজেক্ট লাইন বাই লাইন চেক করো — আমার দেওয়া সব হুক কাজ করতেছে কিনা; যেটা যেটা কাজ করতেছে না সব ঠিক করো; প্রতিটা হুক যেনো ডায়াগনস্টিক-এ আসে সফল/ব্যর্থ; আর xCam APK-সহ আসবে — Xposed মডিউল চালু করলে মডিউলের ওইখানে অটোমেটিক ইনস্টল হবে।" Patch 1–38-এর সব হুক চারটি অডিট গ্রুপে (A: Telephony/SIM/Wi-Fi/BT/Network; B: Location/Settings/PM/native; C: Build/MediaDrm/WebView; D: Camera/Mic/Sensors/Accounts/Xposed) লাইন ধরে পড়া হয়েছে — install() আছে কি না আর কোথা থেকে ডাকা হয়, মেথড সিগনেচার, fail-open, HookAudit রেকর্ড, মৃত কোড/ডুপ্লিকেট রেজিস্ট্রেশন। ক্রস-প্রমাণ হিসেবে Diagnostics #17 (`CloneLab-diagnostics__17.txt`, 842 লাইন, iQOO) ব্যবহার করা হয়েছে — audit 64 PROFILE / 4 FAKE / 2 EMPTY / 0 REAL / 0 ERROR, persona 17/17 MATCH দুই user-ই। #17-তে Meto যে API ডেকেছে আর PROFILE পেয়েছে, সেটা ফোন-প্রমাণিত; বাকিগুলো কোড-যাচাই মাত্র। #17-র নতুন বাগও এই প্যাচে ঠিক করা হয়েছে — user 1-র UA-তে "Android 14" লেখা ছিল, অথচ প্রোফাইলে সর্বত্র Android 13 (RELEASE 13, SDK 33, TP1A build id)।

## অডিটের রায় — প্রতি হুক ফাইল (Scan 8: ৪৫টি ফাইল, ৪৫টি সারি)
রায়ের অর্থ: **WORKING** = কোড-যাচাই করা, ঠিক আছে; **BROKEN → ঠিক** = অডিটে ভাঙা পাওয়া গেছে, এই প্যাচে কোডে ঠিক করা হয়েছে; **ফোন-প্রমাণ বাকি** = কোড দেখে ঠিক মনে হয়, ফোনে চালিয়ে প্রমাণ হয়নি (Meto #11–#17-তে এই হুক ডাকেনি); **নতুন** = এই প্যাচে যোগ হয়েছে; **NOT_DONE** = যাচাই করে সঠিকভাবে বাকি তালিকায় আছে, ঠিক করা হয়নি। #17 কলাম: Meto ওই ফাইলের হুক #17-তে ডেকেছে কি না।

| ফাইল | রায় | #17 | মন্তব্য |
|---|---|---|---|
| ISubProxy.java | WORKING | প্রমাণিত | sub-id মেথড PROFILE; `isActiveSubId` classifier-এ আসে না — P23 NOT_DONE, আগের মতোই বাকি |
| IPhoneSubInfoProxy.java | BROKEN → ঠিক | ফোন-প্রমাণ বাকি | ৭ হুকে try/catch ছিল না; ৬টি no-arg + ২টি ForSubscriber voicemail হুক যোগ |
| ITelephonyManagerProxy.java | BROKEN → ঠিক | আংশিক | identity হুকে try/catch; `getNetworkCountryIsoForPhone` প্রমাণিত, বাকি ডাকেনি Meto |
| IWifiManagerProxy.java | BROKEN → ঠিক | আংশিক | `getSingleScanResults` + `getFactoryMacAddresses` হুক যোগ; `getDhcpInfo` প্রমাণিত |
| IBluetoothProxy.java | ফোন-প্রমাণ বাকি | — | bonded-device/নাম কোড-যাচাই; Meto ডাকেনি |
| IBluetoothManagerProxy.java | BROKEN → ঠিক | — | মৃত `GetBondedDevices` ক্লাস মোছা; getAddress/getName ফোন-প্রমাণ বাকি |
| IConnectivityManagerProxy.java | ফোন-প্রমাণ বাকি | — | LinkProperties fake + WATCHED; Meto ডাকেনি |
| INetworkManagementServiceProxy.java | ফোন-প্রমাণ বাকি | — | কোড-যাচাই; Meto ডাকেনি |
| IDeviceIdentifiersPolicyProxy.java | ফোন-প্রমাণ বাকি | — | `getSerialForPackage` কোড-যাচাই; Meto ডাকেনি |
| ITelephonyRegistryProxy.java | ফোন-প্রমাণ বাকি | — | listen শুধু pkg বদলায়; Meto ডাকেনি |
| ProxyHook.java | WORKING | আংশিক | Proxy.Selector EMPTY = install প্রমাণ; per-user routing ফোন-প্রমাণ বাকি; `clear()` মৃত কোড, ছোঁয়া হয়নি |
| IWifiScannerProxy.java | WORKING | — | নকশা অনুযায়ী হুক নেই — scan হুক IWifiManager-এ |
| ILocationManagerProxy.java | BROKEN → ঠিক | আংশিক | মৃত `getLastKnownLocation` মোছা; fake-off-এ আসল provider; `getLastLocation` প্রমাণিত |
| SystemProviderStub.java | WORKING | প্রমাণিত | android_id PROFILE |
| IPackageManagerProxy.java | BROKEN → ঠিক | — | হুক ঠিক ছিল, visibility ভাঙা ছিল — ৫ নাম WATCHED + matchesProfile যোগ |
| BPackageManagerService.java | WORKING | — | per-user ফিল্টার, GMS-shim বাদ, install time — কোড; ফোন-প্রমাণ বাকি |
| PackageManagerCompat.java | WORKING | — | host fallback সতর্কতা সহ ঠিক |
| BPackageUserState.java | WORKING | — | per-user install time — কোড; ফোন-প্রমাণ বাকি |
| NativePropertyHook.cpp | WORKING | — | কোড-যাচাই; per-call audit লাইন নেই (install status-ই Hook health-এ); নেটিভ read ফোন-প্রমাণ বাকি |
| NativeIOHook.cpp | BROKEN → ঠিক | — | ৩২-বিট GOT পোর্ট + logDenied fd শর্ত; arm64 আগেই WORKING |
| OsStub.java | WORKING | — | কোড-যাচাই |
| BLocationManagerService.java | WORKING | — | fake delivery loop কোড-যাচাই |
| HookAudit.java | BROKEN → ঠিক | — | WATCHED-এ ১৪ নাম যোগ + PM/voicemail matchesProfile ব্রাঞ্চ |
| BuildFields.java | WORKING | প্রমাণিত | ২০/২০ PROFILE (#17-র প্রথম ফোন-প্রমাণ) |
| VirtualUserSettings.java | BROKEN → ঠিক | — | UA জেনারেটর + stale-UA গার্ড; MEID যাচাই করে ঠিক পাওয়া গেছে, বদলানো হয়নি |
| BoxCore.cpp | BROKEN → ঠিক | — | JNI Build$VERSION শাখা + নেটিভ Hook-health রেকর্ড |
| NativeCore.java | WORKING | — | JNI fallback ইন্টারফেস অপরিবর্তিত |
| CameraCharacteristicsHook.java | BROKEN → ঠিক | — | খালি list → null; facingFromCameraInfo; Meto ক্যামেরা খোলেনি |
| MicrophoneCharacteristicsHook.java | BROKEN → ঠিক | — | শুধু builtin মাইক ফেক; BT/USB pass-through |
| SensorHook.java | WORKING + BROKEN → ঠিক | আংশিক | roster প্রমাণিত (১৩ বনাম ৯); `getDynamicSensorList` হুক যোগ; মান ফোন-প্রমাণ বাকি |
| BAccountManagerService.java | BROKEN → ঠিক | — | AtomicFile read + .bak restore; #17-তে ০ অ্যাকাউন্ট |
| BXposedManagerService.java | WORKING | — | scope ফিল্টার; RemoteException-এ fail-open true (সতর্কতা, নিচে দেখুন) |
| UserProfileActivity.kt | WORKING | — | C Lab visibility + "Install C Lab now" বাটন যোগ |
| CLabSettingsWriter.kt | WORKING | — | remote-prefs-এ লেখে; বান্ডল APK এই পথ পড়ে না (জানা সীমা) |
| ComponentResolver.java | NOT_DONE | — | null-*Info NPE ঝুঁকি — যাচাই করে বাকি তালিকায়, ঠিক করা হয়নি |
| BUserManagerService.java | ফোন-প্রমাণ বাকি | — | per-user accounts split; deleteUser per-user ফাইল মোছে |
| BEnvironment.java | WORKING | — | per-user accounts পথ ঠিক |
| XposedConfig.java | WORKING | — | scopeState default-deny ঠিক |
| BActivityThread.java | WORKING + BROKEN → ঠিক | প্রমাণিত | install চেইন + BuildFields কল-অর্ডার ঠিক; redirect BY_DESIGN লাইন + hook-health phase-2 যোগ |
| WebViewUserAgentHook.java | WORKING + BROKEN → ঠিক | প্রমাণিত | getDefaultUserAgent প্রমাণিত; fallback UA-র Android টোকেন ঠিক; Client Hints ফোন-প্রমাণ বাকি |
| HookHealth.java | নতুন | — | ৬৭-কী EXPECTED টেবিল; ফোন-প্রমাণ বাকি |
| HookManager.java | WORKING | — | injectAll চেইন + ৫০ injector-এর health রেকর্ড |
| LogsActivity.kt | WORKING | — | "Hook health" ব্লক + export সেকশন যোগ |
| CLabInstaller.kt | নতুন | — | বান্ডল auto-installer; ফোন-প্রমাণ বাকি |
| XpActivity.kt | WORKING | — | onStart-এ auto-install যোগ |

অডিটের সতর্কতা (কোডে ঠিক করা হয়নি, কারণ এগুলো প্রমাণের সীমা, বাগ নয়): (১) Identity ভিউয়ের IMEI/IMSI/BT-bonded/SIM serial হলো getter-এর পুনঃগণনা — হুক-কলের প্রমাণ নয়; Persona-র "Serial: MATCH = getSerialForPackage" একই getter-এর দাবি, কল-রেকর্ড নয়। (২) `HookManager.init()`-এ injector constructor-গুলো `injectAll()`-র try/catch-এর বাইরে চলে — constructor-এ exception হলে init থামবে; এখনো লাইভ বাগ নয়, কাঠামোগত ঝুঁকি। (৩) Xposed scope RemoteException-এ fail-open true — service-স্তরে fail-closed নয়। (৪) নেটিভ হুকের per-call audit লাইন নেই — শুধু install status Hook health-এ আসে।

## কী বদলেছে

### UA ফিক্স — Diagnostics #17-র বাগ (VirtualUserSettings.java + PersonaConsistency.java)
- **মূল কারণ (কোড + export দুটোতেই যাচাই করা):** UA জেনারেটর Android ভার্সন নিত `derivedDeviceEntry(userId)`-র row থেকে — userId-র row, effective মডেলের row নয়। user 1-র derived row Pixel 7a (v14), effective মডেল V2310 (v13) — তাই UA আবার "Android 14" হতো। Patch 36-র `isOldAutoUserAgent` গার্ডও ধরেনি — ওটা শুধু ২টি literal প্যাটার্ন মেলাত ("Android 14; V2310 Build/UP1A.231005.007;" আর "CPH2487 Build/TP1A.220905.001;") — user 1-র stored UA "Android 14; V2310 Build/TP1A.220905.001;" কোনোটার সঙ্গেই মেলেনি।
- **ফিক্স:** জেনারেটর এখন ভার্সন নেয় `deviceRowForModel(fakeModel)[5]` থেকে (হাতে-লেখা অজানা মডেলে আগের entry[5] fallback)। নতুন হেল্পার `isStaleVersionAutoUserAgent()` UA-র "Android N" টোকেন পার্স করে `effectiveAndroidVersion()`-এর সঙ্গে মেলায় — শুধু যখন UA-র মডেল == effectiveModel() আর build id == effectiveBuildId()। Persona চেকেও `tableVersion` → `effectiveAndroidVersion()`, লেবেল `table=` → `RELEASE=`। Python সিমুলেশনে যাচাই করা: পুরোনো জেনারেটর বাগটি পুনরুৎপাদন করে, নতুন জেনারেটর user 1-কে "Android 13; V2310 Build/TP1A.220905.001" দেয়; গার্ড user 1-কে stale=True, user 0-কে False দেয়। প্রত্যাশিত #18 ফল: user 1-র UA `Android 13; V2310 Build/TP1A.220905.001; es-ES` + Chrome/132, Persona `Android version: MATCH — RELEASE=13 | UA Android=13`।
- **MEID যাচাই:** user 0-র 48407505766138 (১৪-অঙ্কের দশমিক-দেখতে) আর user 1-র c258bc9d9869f8 (১২-অক্ষরের hex) — দুটোই একই নিয়মের বৈধ আউটপুট (১৪ hex অক্ষর; user 0-র মানটি কাকতালীয়ভাবে সব অঙ্ক) — বদলানো হয়নি।
- **সীমা:** stored pref পুরোনো স্ট্রিং-ই রাখে যতক্ষণ না user প্রোফাইল সেভ করে (read-time গার্ড মাত্র, P36-র মতোই); হাতে-লেখা UA পুরোনো auto UA-র সঙ্গে অক্ষরে অক্ষরে মিললে re-derive হবে (P36-র জানা সীমা)।

### JNI ফিক্স (BoxCore.cpp)
- `setBuildFieldImpl` আগে সবসময় `FindClass("android/os/Build")` করত — RELEASE/INCREMENTAL/SDK_INT/CODENAME-এর জন্য `Build$VERSION` শাখা ছিল না (fallback পথ আংশিক ভাঙা)। এখন field নাম দেখে শাখা বদলায়; `#include <cstring>` যোগ; ব্যর্থতায় আগের মতোই JNI_FALSE, কখনো ক্র্যাশ/ভুয়া সাফল্য নয়। NativeCore.java ছোঁয়া হয়নি। সীমা: fallback পথ ফোনে কখনো চলেনি (#17-তে reflection 20/20)।

### Fallback UA ফিক্স (WebViewUserAgentHook.java:303)
- `syntheticFallbackUa()` "Android 14" হার্ডকোড করত — এখন `effectiveAndroidVersion()` থেকে নেয় (null/খালি হলে "14" fallback)। এই পথ শুধু `effectiveUserAgent()` throw করলে চলে — কার্যত ফোনে অপ্রমাণযোগ্য।

### A-ফিক্স — অডিট A-র ৫টা ভাঙা + hardening
- **Fix A1 — `IWifiManagerProxy.java` (`GetSingleScanResults`)** — `getSingleScanResults()` হুক ছিল না; `buildFakeScanResults()` দিয়ে যোগ।
- **Fix A2 — `IWifiManagerProxy.java` (`GetFactoryMacAddresses`)** — `getFactoryMacAddresses()` হুক যোগ; `effectiveMacAddress()` ফেরে, exception-এ DEFAULT_FAKE_MAC।
- **Fix A3 — `IPhoneSubInfoProxy.java` (৬টি no-arg হুক)** — `getDeviceId` / `getSubscriberId` / `getIccSerialNumber` / `getLine1Number` / `getVoiceMailNumber` / `getVoiceMailAlphaTag` — helper পথে ফেক; voicemail-এর কোনো helper রেপোতে নেই, তাই `""` (empty = FAKE)।
- **Fix A4 — `HookAudit.java` WATCHED** — `getPrivilegedConnectedNetwork` যোগ (null → EMPTY)।
- **Fix A5 — `IBluetoothManagerProxy.java` (মৃত কোড)** — কখনো fire না করা `GetBondedDevices` inner class মোছা (+ অব্যবহৃত import); getAddress/getName আগের মতোই।
- **Hardening** — IPhoneSubInfo-র ৭ হুক + ITelephony identity হুক (`getDeviceId` / `getImeiForSlot` / `getMeidForSlot` / `getSubscriberId` / `getSimSerialNumber` + `getDeviceIdWithFeature`) এখন নিজের try/catch-এ — ব্যর্থতায় ফেক/খালি, কখনো আসল মান fall-through নয়; `getDhcpInfo` নিজের try/catch; `getConnectionInfo`-এ reflection ব্যর্থতায় HookAudit ERROR লাইন (আগে নীরব blind spot ছিল)।
- **WATCHED-এ ৭ নাম** — `getIccSerialNumber`, `getLine1Number`, `getVoiceMailNumber`, `getVoiceMailAlphaTag`, `getFactoryMacAddresses`, `getPrivilegedConnectedNetwork`, `getLinkProperties`; `matchesProfile`-এ নতুন ব্রাঞ্চ (ফোন নম্বর, SIM serial, scan, factory-MAC element-wise, LinkProperties profile-IP)।
- **ফলো-আপে যোগ (AOSP যাচাই করে)** — `getVoiceMailNumberForSubscriber` + `getVoiceMailAlphaTagForSubscriber` হুক (`IPhoneSubInfoProxy.java:319,332`; AOSP `PhoneSubInfoController`-এ দুটোই `getVoiceMailNumber(ForSubscriber)`-কে delegate করে); WATCHED-এ যোগ (`HookAudit.java:124-125`)। `getCompleteVoiceMailNumber(ForSubscriber)`-এর জন্য হুক লাগে না — যাচাই করা: বর্তমান AOSP master `IPhoneSubInfo.aidl`-এ এই মেথড নেই, আর পুরোনো AOSP-তে এটা @hide + CALL_PRIVILEGED (সাধারণ অ্যাপ ডাকতে পারে না) — NOT_DONE দেখুন।

### B-ফিক্স — অডিট B-র ভাঙা হুক
- **Fix B1 — `ILocationManagerProxy.java` (মৃত `GetLastKnownLocation` মোছা)** — আধুনিক `ILocationManager` AIDL-এ `getLastKnownLocation` মেথডই নেই — এই প্রক্সি কখনো fire করত না। `getLastLocation`-ই আসল পথ — ছোঁয়া হয়নি।
- **Fix B2 — `ILocationManagerProxy.java` (`GetAllProviders` / `isProviderEnabledForUser`)** — fake location বন্ধ থাকলেও `[GPS, NETWORK]` ফেরত দিত আর GPS ছাড়া সব provider false দেখাত। এখন fake বন্ধ থাকলে আসল মান pass-through (`getLastLocation`-এর একই fake-on/fake-off প্যাটার্ন)।
- **Fix B3 — `BActivityThread.java` (redirect early-return)** — `/proc/cpuinfo` (১টা), `/proc/version` (২টা), `/sys` serial (১টা) — আসল ফাইল না পেলে চুপচাপ return হতো, Diagnostics-এ কিছু আসত না। এখন প্রতিটিতে `HookAudit.recordPine("IOCore.addRedirect(...)", "BY_DESIGN", কারণ)`। `"SKIPPED"` কোডবেসে কোথাও নেই — ফাইলের একমাত্র skip নজির `Xposed.Scope.skip`-এর `"BY_DESIGN"` ব্যবহার করা হয়েছে।
- **Fix B4 — `NativeIOHook.cpp` (`logDenied`, ৭টা wrapper)** — open/openat/`__open_2`/`__openat_2`/`__openat`/`__open`/creat-এ `r != 0 && errno == EACCES` ছিল; `r` এখানে fd (সফল হলে ≥ 0) — সফল open-এ stale errno থাকলেই ভুয়া denial লগ হতো। এখন `r < 0`। বাকি ১২টা `r != 0` লাইন 0/-1 ফেরত দেয় — ওখানে সঠিক, ছোঁয়া হয়নি।
- **Fix B5 — `NativeIOHook.cpp` (৩২-বিট armeabi-v7a GOT পোর্ট)** — আগে `#else` শাখায় `install()` শুধু লগ করে কিছু করত না — ৩২-বিট ক্লোন প্রসেসে নেটিভ `/proc/cpuinfo` পড়ায় আসল মানই আসত। এখন একই GOT patcher arm64 + 32-bit ARM দুটোতেই চলে: relocation ফরম্যাটের পার্থক্য (arm64 RELA বনাম 32-bit ARM REL) `NIOH_*` ম্যাক্রো দিয়ে ঢাকা (`R_ARM_JUMP_SLOT` / `R_ARM_GLOB_DAT`, `Elf32_Rel`, `DT_REL` / `DT_RELSZ`)। ম্যাক্রোগুলো arm64-এ ঠিক আগের টোকেনেই expand করে, তাই arm64 বিল্ড token-identical; fail-open অপরিবর্তিত। `NativeIOHook.h`-র "仅 arm64 实现" কমেন্ট দুই জায়গায় (:32, :35) "arm64 + arm32 实现" করা হয়েছে (ফলো-আপ)।
- **PM-visibility (ফলো-আপে মার্জ করা)** — `HookAudit.java` ছোঁয়া হয়নি এই রাউন্ডে — ফলো-আপ ওয়ার্কার B-fix-এর exact স্পেস হুবহু বসিয়েছে, কোনো adaptation লাগেনি: WATCHED-এ ৫টি `add` (`HookAudit.java:197-201`, `requestLocationUpdates`-এর ঠিক পরে); `matchesProfile`-এ ৪টি ব্রাঞ্চ (`:506-585`, `getSerialForPackage`-এর ঠিক পরে); হেল্পার `unwrapPmList` / `pmListPackageName` / `sameSignatures` (`:814-844`); import ৫টি যোগ। যাচাই করা: ৫টি `@ProxyMethod` নাম `IPackageManagerProxy.java`-তে আছে; installer হুক সত্যিই `"com.android.vending"` ফেরে; `GmsCore.isGoogleAppOrService(String)` আছে। Perf নোট (ব্লকার নয়): installed-lists ব্রাঞ্চ প্রতিটি এন্ট্রির জন্য `getPackageInfo(pkg, 0, userId)` দিয়ে virtual PM আবার কোয়েরি করে — বড় লিস্টে dispatcher থ্রেডে চলে।

### D-ফিক্স — অডিট D-র ৫টা ভাঙা হুক
- **Fix D1 — `SensorHook.java` (`hookGetDynamicSensorList()`)** — `SensorManager.getDynamicSensorList(int)` কোথাও হুক ছিল না (grep 0 hit), NOT_DONE-তেও লেখা ছিল না। `hookGetSensorList()`-এর একই `fakeSensorList(type, real)` পথ: প্রোফাইল roster → PROFILE, fabrication ব্যর্থ হলে filtered real list → FAKE, অজানা মডেলে আসল list → REAL; audit নাম `Pine.SensorManager.getDynamicSensorList`। API 24-এর নিচে মেথড নেই — `NoSuchMethodException` skip, ERROR নয়। সীমা: ফেক সেন্সরে `mIsDynamicSensor=false` থাকে (NOT_DONE দেখুন)।
- **Fix D2 — `MicrophoneCharacteristicsHook.java` (`hookMicrophoneGetter()`, নতুন `sReadingRealType` + `readRealType()`)** — গেটার এখন প্রথমে আসল `getType()` পড়ে (ThreadLocal re-entrancy গার্ড — Camera2-র `sReadingRealFacing`-এর একই প্যাটার্ন)। শুধু `TYPE_BUILTIN_MIC` হলে আগের জেনেরিক মান (description "Built-in Microphone" / address "" / TYPE_BUILTIN_MIC / LOCATION_MAINBODY) বসে; BT/USB মাইক pass-through, audit REAL। type পড়া ব্যর্থ হলে fail-open pass-through। `getMicrophones()` list আগের মতোই আসল + REAL।
- **Fix D3 — `CameraCharacteristicsHook.java` (`fakeParametersValue()`)** — `getSupportedPictureSizes` / `getSupportedPreviewSizes` / `getSupportedVideoSizes`-এ `newCameraSize()` ব্যর্থ হলে আর `Collections.emptyList()` নয়, `null` ফেরে — `hookParametersMethod()`-এর `fake == null → return` পথে আসল list pass-through হয়। `Collections` import সরানো হয়েছে।
- **Fix D4 — `CameraCharacteristicsHook.java` (নতুন `facingFromCameraInfo()`, `sReadingRealCameraInfo` গার্ড)** — `Camera.open(int)`-এর afterCall-এ `Camera.getCameraInfo(id, info)` (public API) দিয়ে আসল facing পড়া হয়; read সফল কিন্তু facing back/front নয় (external ক্যামেরা) → -1; read ব্যর্থ হলে fail-open পুরোনো 0=back/1=front অনুমান; অজানা id → -1। `open()` (no-arg) আগের মতোই back ধরে (id নেই)। সৎ নোট: `getCameraInfo`-এ আজ কোনো হুক নেই (repo-wide grep 0 hit), তাই গার্ডের কোনো reader নেই — ভবিষ্যৎ হুকের জন্য defensive shape।
- **Fix D5 — `BAccountManagerService.java` (`readUserAccountsFile()` + `loadAccounts()`)** — পড়া এখন `new AtomicFile(file).openRead()` — `.conf` না থাকলে `.bak` restore হয়। `loadAccounts()` orphan `.conf.bak` নামকে base `.conf` পথে translate করে (প্রতি user একবারই পড়া হয়, `loadedUserIds` সেট), আর `readUserAccountsFile()` শুধু file + backup দুটোই না থাকলে null ফেরে। `deleteUser()` / `deleteAccountsFile()` অপরিবর্তিত; legacy migration reader ছোঁয়া হয়নি।

### Hook health — Part 3 (Diagnostics-এ প্রতিটি হুকের সফল/ব্যর্থ)
- **নতুন `HookHealth.java` (৪৯৫ লাইন)** — ৬৭টি কী-র EXPECTED টেবিল (গ্রুপ অনুযায়ী স্থির ক্রম, যাতে দুটি export তুলনা করা যায়)। ফাইল `filesDir/diagnostics/hook-health-<userId>.txt` (HookAudit-এর প্যাটার্ন — host আর :pN ক্লোন একই UID/data dir শেয়ার করে, তাই host Diagnostics পড়তে পারে)। `begin()` overwrite করে (কখনো append নয়), হেডারে user + pkg + ক্লোন-স্টার্ট টাইমস্ট্যাম্প; `record()` package জানা না থাকলে মেমরিতে বাফার করে (HookManager.init doAttachBaseContext-এ চলে, AppConfig তখনো সেট হয়নি), তারপর auto-begin; সব public এন্ট্রি try/catch (Throwable), কখনো throw করে না; reason এক লাইন, ১২০ অক্ষর।
- **ওয়ারিং:** `HookManager.injectAll()` প্রতিটি injector-এর `proxy.<ClassName>` কী রেকর্ড করে (৫০টি injector — injectHook() ফেরা = OK, throw = FAILED; version-gated else-শাখায় SKIPPED); `checkEnv`/`checkAll` re-injection-ও রেকর্ড করে। `BActivityThread.handleBindApplication` শুরুতে `HookHealth.begin(getUserId(), packageName)` (:337); ১১টি static কী — `fake.fakeStorageManagerStatus` (Android 11-এর নিচে SKIPPED), `fake.fakeWidevineDeviceId`, `fake.fakeWlanMac`, `fake.fakeSystemProperties`, `pine.WebViewUserAgentHook.install`, `pine.CameraCharacteristicsHook.install`, `pine.MicrophoneCharacteristicsHook.install`, `pine.SensorHook.install`, `build.BuildFields.apply` (আসল per-field চেক — `isApplied()` + `getFieldResults()` অ্যাক্সেসর আগেই ছিল; সব PROFILE হলে OK, নইলে FAILED + REAL ফিল্ডের নাম), `fake.fakeProcIdentityFiles`, `xposed.loadXposed`। `loadXposed`-এ per-module `recordModule` (disabled → SKIPPED, scope-fail → SKIPPED, load সফল → OK, catch → FAILED)। `BoxCore.cpp`-এ ৬টি নেটিভ কী (`native.JniHook.init`, `native.UnixFileSystemHook.init`, `native.VMClassLoaderHook.init`, `native.BinderHook.init`, `native.NativeIOHook.install`, `native.NativePropertyHook.install` — `isInstalled()` দিয়ে)।
- **দুটি বিচ্যুতি (ব্রিফ থেকে, কোড অনুযায়ী ঠিক করা):** (১) ব্রিফে লেখা `HookHealth.begin(packageName, getUserId())` — আর্গুমেন্টের ক্রম ভুল; সিগনেচার `begin(int userId, String packageName)` — সঠিক ক্রমে লেখা হয়েছে। (২) ব্রিফ শুধু per-module `recordModule` বলেছিল, কিন্তু EXPECTED টেবিলে static `xposed.loadXposed` কী-র ডিফল্ট reason "phase-2 wiring pending" — ওয়্যারিংয়ের পরেও SKIPPED থাকলে ভুল হতো; তাই `loadXposed` শেষে `recordOk` / XP বন্ধ থাকলে `recordSkipped` যোগ করা হয়েছে।
- **Diagnostics (LogsActivity.kt):** "Hook health" বাটন (viewMode 5), `buildHookHealthText()` প্রতি user-এর ফাইল verbatim জোড়া দেয়, export-এ `=== HOOK HEALTH ===` সেকশন (Persona check-এর পরে, Hook audit-এর আগে), Clear-এ `hook-health-*.txt` মোছে; `strings.xml`-এ `diagnostics_hook_health` = "Hook health"।
- **সৎ সীমা:** Pine `install()` void → "install() returned" শুধু প্রমাণ করে কলটি ফেরেছে, ভেতরের Pine হুকের সাফল্য নয়; `fake.*` মেথড ভেতরের ব্যর্থতা নিজেরাই গিলে ফেলে (তবে ভেতরের install ব্যর্থতায় `HookAudit.recordPine(…, "ERROR", …)` আছে — reason-এ সেটা লেখা আছে); shadowhook_init/bytehook_init-এর আলাদা error code BoxCore থেকে দেখা যায় না (শুধু aggregate `isInstalled()`)। ProxyHook.install() ইচ্ছা করে বাদ — dead code, কোনো caller নেই।

### মাইক Persona ব্লক (ফলো-আপ — PersonaConsistency.java)
- হেল্পার `microphoneIdentityProblem()` + `readHookStringConstant()` (:277–343), ক্যামেরা ব্লকের ঠিক পরের স্টাইলে। ব্লক :1436–1465 (ক্যামেরার unfaked-keys লাইন ও Sensors ব্লকের মাঝে): MATCH হলে `matchCount++`/`totalCount++`, MISMATCH হলে `appendName(mismatchNames, "Microphone")`। তারপর "Microphone unfaked paths" REAL লাইন (`getMicrophones()` list real, frequency response/sensitivity/SPL/position/orientation/directionality, `getId()`/`getGroup()`/index, non-builtin মাইক pass-through)। যাচাই করা পাঁচ ভ্যালু (হুক ফাইল থেকে): description "Built-in Microphone", address "", TYPE_BUILTIN_MIC, LOCATION_MAINBODY, sample rate "48000"। **সৎ সীমা (ব্লকের নিজের লেখায় বলা আছে):** এটা internal-consistency, read-back নয় — ক্যামেরা ব্লকের মতোই; হুকের দুটি named constant reflection দিয়ে পড়ে মেলানো হয়েছে, reflection ব্যর্থ হলে fail-closed MISMATCH; address/type/location `install()`-এ inline literal, তাই MATCH টেক্সটে asserted, আবার যাচাই করা হয়নি; হোস্ট Diagnostics থেকে কোনো read-back পথ নেই।

### xCam (C Lab) বান্ডল + অটো-ইনস্টল
- **`app/src/main/assets/clab/xCam-v1.2.apk` (নতুন, 4,373,651 বাইট)** — upstream xCam v1.2 রিলিজ APK, বাইট-ফর-বাইট যাচাই করা: SHA-256 `22cd5a0cbe043d625e663d40b3d993a09f415e932e0a52117cf11783b8a07ec2`, সাইজ 4,373,651 — দুটোই মিলেছে। APK-টা আসল Xposed মডিউল (যাচাই করা: `META-INF/xposed/java_init.list`-এ এন্ট্রি `com.hazbu.xcam.xposed.XCamModule`, `META-INF/xposed/module.prop` আছে, dex-এ `com/hazbu/xcam/` ক্লাস)। `app/build.gradle`-এ কোনো `sourceSets` ওভাররাইড নেই, তাই AGP ডিফল্ট `app/src/main/assets` প্যাকেজ করে। সোর্স ভেন্ডর করা হয়নি — xCam সোর্সে Kotlin 1.5+ `lowercase()` আছে, CloneLab Kotlin 1.4.31-এ কম্পাইলই হতো না; আর xCam বিল্ড করতে Gradle 9.5.0 / AGP 9.3.1 / JDK 17 লাগে, CloneLab-এর JDK 11 / AGP 4.0.1 দিয়ে বিল্ড করা যায় না। তাই প্রিবিল্ট APK-ই একমাত্র পথ।
- **`app/src/main/assets/clab/LICENSE-xCam-GPL-3.0.txt` (নতুন, 32,496 বাইট)** — xCam-এর GPL-3.0 লাইসেন্সের কপি। সোর্স + attribution: xCam, https://github.com/hazbu/xCam, tag v1.2, commit c0a8b1d (2026-10-15), Copyright (C) 2026 hazbu, GPL-3.0।
- **`app/src/main/java/com/clonelab/app/data/profile/CLabInstaller.kt` (নতুন)** — বান্ডল ইনস্টলার। `ensureInstalled()` / `ensureInstalledAndScoped()`: asset → cacheDir `clab-xcam-v1.2.apk`-এ কপি করে সাইজ (4,373,651) + SHA-256 যাচাই করে, তারপর `BlackBoxCore.installXPModule(File)` দিয়ে ইনস্টল করে, `BXposedManager.setModuleEnable(CLAB_PACKAGE, true)` দিয়ে এনেবল করে। সব ব্যাকগ্রাউন্ড থ্রেডে, fail-open — asset না থাকলে বা ইনস্টল ফেইল করলে শুধু `(false, কারণ)` ফেরে, কখনো throw করে না, ক্র্যাশ করে না। Kotlin 1.4-সেফ (কোনো `lowercase()` নেই)।
- **অটো-ইনস্টলের দুই হুক (enable পাথ)** —
  - `app/src/main/java/com/clonelab/app/view/xp/XpActivity.kt:onStart` — Xposed পেজ প্রথমবার খুললে (প্রতি প্রসেসে একবার, `autoAttemptDone` ফ্ল্যাগ) বান্ডল C Lab ইনস্টল + এনেবল করে; সফল হলে মডিউল তালিকা রিফ্রেশ হয়, ব্যর্থ হলে একবার টোস্ট।
  - `app/src/main/java/com/clonelab/app/view/profile/UserProfileActivity.kt:addPatch30CLabFields` — Xposed অন কিন্তু C Lab নেই/অফ থাকলে "Install C Lab now (bundled xCam v1.2)" বাটন আসে; চাপলে ইনস্টল + এনেবল হয়ে সেকশনটা জায়গাতেই আবার তৈরি হয় (scope সুইচসহ)। Xposed অফ থাকলে বাটন আসে না। গ্লোবাল Xposed টগল (`SettingFragment.kt:38`, `BlackBoxCore.setXPEnable`) ছোঁয়া হয়নি — ওখানে চুপচাপ APK ইনস্টল করা ঠিক নয়।
- **সংশোধন — ব্রিফের ধাপ 4(b) ভুল ছিল, কোড অনুযায়ী করা হয়েছে।** ব্রিফে বলা ছিল `installPackageAsUser` দিয়ে ওই virtual userId-তে ইনস্টল করতে — সেটা করলে xCam সাধারণ ক্লোন অ্যাপ হিসেবে ইনস্টল হতো, মডিউল হিসেবে নয়। কোড পড়ে যাচাই করা: `BPackageManagerService.installPackageAsUserLocked` FLAG_XPOSED + userId ≠ USER_XPOSED হলে এরর দেয় ("Please install the XP module in XP module management"); মডিউল একবারই, গ্লোবালি, `BUserHandle.USER_XPOSED` (-4)-এ ইনস্টল হয় (`BlackBoxCore.installXPModule(File)`, `BlackBoxCore.java:237-240`)। Per-user/per-clone নিয়ন্ত্রণ ইনস্টল দিয়ে নয়, scope দিয়ে (`XposedConfig.scopeState`, `BActivityThread.loadXposed`-এর গেট)।
- **রিস্টার্ট মেকানিজম (কোড-যাচাই করা)** — `setModuleEnable` সব ক্লোন প্রসেস মারে, `setModuleScope` শুধু ওই ক্লোনের প্রসেস মারে (`BXposedManagerService.java:92,235`) — চলমান ক্লোন `loadXposed` আবার চালায় না, তাই kill-ই রিস্টার্ট। আলাদা kill কোড লেখা হয়নি।
- **getInstalledModules / per-user — কোড পড়ে উত্তর** — আলাদা রেজিস্ট্রেশন লাগে না। `BXposedManagerService.getInstalledModules()` প্রতিবার `mPms.getInstalledApplications(GET_META_DATA, USER_XPOSED)` স্ক্যান করে আর `XposedParserCompat.parseModule` দিয়ে পার্স করে — ইনস্টল করলেই পরের কলে তালিকায় আসে। মডিউল per-user ইনস্টল হয় না — একবার, গ্লোবালি (USER_XPOSED)। Per-user যা আছে তা হলো enable (গ্লোবাল) আর scope (`scopeState`)। C Lab default-deny: scope এন্ট্রি না থাকলে কোনো ক্লোনেই লোড হয় না।
- **C Lab UI attribution** — আলাদা কোনো C Lab strings ফাইল নেই (Patch 30 থেকে স্ট্রিং কোডে হার্ডকোড করা) — তাই `strings.xml` ছোঁয়া হয়নি; `UserProfileActivity.kt`-এর অন-ব্রাঞ্চ হিন্টে এখন "xCam v1.2 by hazbu (https://github.com/hazbu/xCam), GPL-3.0, bundled with CloneLab" লেখা।

## সৎ সীমা
- **এখানে কম্পাইল হয়নি — এই প্যাচের একমাত্র প্রমাণ পরের GitHub Actions বিল্ড।** ফোন-টেস্টও হয়নি। সবুজ বিল্ড + APK artifact = ঠিক হয়েছে।
- **অডিট কোড-পাঠ মাত্র — runtime আচরণের প্রমাণ নয়।** WORKING রায় মানে কোড পড়ে ঠিক মনে হয়েছে; ফোনে চালিয়ে প্রমাণ হয়নি এমন হুকের পাশে "ফোন-প্রমাণ বাকি" লেখা আছে। পরের Diagnostics #18 export-ই আসল প্রমাণ — Hook health ব্লকে সব OK আসা + Hook audit-এ নতুন WATCHED নামগুলোতে PROFILE লাইন আসা।
- **বান্ডল APK upstream ডিফল্ট নিয়েই চলে।** per-user মিডিয়া/সেটিংসের fork adapter (VirtualUserSettings পড়া `refreshSettings()`) এই প্যাচে নেই — আলাদা fork-এর কাজ (NOT_DONE.md, Patch 39)। `CLabSettingsWriter` আগের মতোই remote-prefs পথে লেখে, কিন্তু বান্ডল v1.2 APK SettingsProvider (`content://com.hazbu.xcam.provider`) ছাড়া আর কোনো পথে সেটিংস পড়ে না — তাই প্রোফাইলে বাছা মিডিয়া ফাইল এই বিল্ডে xCam-এ পৌঁছায় কি না, তা অপ্রমাণিত।
- **ফোন-প্রমাণ এখনো বাকি** — Slog টেস্ট-মডিউলের প্রমাণও (আগের মতোই) বাকি; C Lab-এর প্রমাণ হবে Xposed পেজে xCam দেখা + প্রোফাইলে scope চালু করে ক্লোনে ক্যামেরা ফেক হওয়া।
- Fix D4-এর আসল প্রমাণ (ভিন্ন id order-এর ডিভাইস) দুই টেস্ট ফোনে দেওয়া যাবে না — দুটোতেই 0=back/1=front; প্রমাণ শুধু কোড-পাঠ। Fix D5-এর `.bak` restore হাতে ক্র্যাশ করিয়ে টেস্ট করা হয়নি। Fix B5-এর ৩২-বিট পোর্ট এখানে কম্পাইল হয়নি, ফোন-টেস্টও হয়নি — GitHub Actions বিল্ডই একমাত্র প্রমাণ (armeabi-v7a `.so` লিংক + ৩২-বিট ক্লোনে নেটিভ `/proc/cpuinfo` redirect)।
- `HookManager.init()`-এর constructor-ঝুঁকি আর Xposed scope-এর fail-open true (উপরে "অডিটের সতর্কতা" দেখুন) — এই প্যাচে বদলানো হয়নি।

## Patch 39 টেস্ট করার তালিকা (ফোনে)
1. Patch 39 বিল্ড সবুজ হয় কি না (এটাই এই প্যাচের প্রমাণ) — APK artifact আসে কি না।
2. Diagnostics-এ `=== HOOK HEALTH ===` ব্লক আসে কি না — সব ৬৭টি কী OK/SKIPPED, কোনো FAILED নেই কি না; ক্লোন না চালালে "no data" লাইন আসে কি না।
3. Meto-তে নতুন WATCHED নামগুলোতে audit লাইন আসে কি না — `getInstallerPackageName` / `getInstalledPackages` / `getPackageInfo` PROFILE।
4. user 1-র UA এখন "Android 13; V2310 Build/TP1A.220905.001" হয় কি না; Persona-তে `Android version: MATCH — RELEASE=13 | UA Android=13` আসে কি না।
5. Settings > Xposed অন করে Xposed পেজ খুললে তালিকায় "xCam" (com.hazbu.xcam) নিজে থেকে আসে কি না, আর এনেবল থাকে কি না।
6. প্রোফাইল স্ক্রিনে "Install C Lab now" বাটনে ইনস্টল হয় কি না, আর সেকশনটা জায়গাতেই scope সুইচসহ ফিরে আসে কি না।
7. একটা ক্লোনে scope চালু করে ক্লোনের ক্যামেরা অ্যাপে ফেক ফিড আসে কি না (বান্ডল ডিফল্টে — প্রোফাইলের মিডিয়া ফাইল ধরা হবে না, এটা জানা সীমা)।
8. Asset না থাকলে / ইনস্টল ফেইল করলে ক্র্যাশ না হয়ে পরিষ্কার টোস্ট আসে কি না (fail-open)।
9. BT হার্ট-রেট সেন্সর জোড়া থাকলে sensor-অ্যাপে `getDynamicSensorList()` প্রোফাইল roster দেখায় কি না; Hook audit-এ `Pine.SensorManager.getDynamicSensorList` PROFILE লাইন আসে কি না।
10. BT/USB মাইক জোড়া থাকলে তার type/description আসল থাকে (REAL), builtin মাইকে PROFILE।
11. ক্যামেরা-অ্যাপে picture/preview/video size list আসে কি না (খালি list নয়)।
12. Fake location বন্ধ থাকলে ক্লোন অ্যাপে আসল provider list আসে কি না (`getAllProviders` আসল মান, শুধু GPS নয়); fake চালু থাকলে `[GPS, NETWORK]` + GPS-only থাকে কি না।
13. `/sys` serial পথ না থাকা ফোনে Diagnostics-এ `IOCore.addRedirect(/sys/...)` BY_DESIGN লাইন আসে কি না (আগে কোনো লাইনই আসত না)।
14. ৩২-বিট-only অ্যাপের ক্লোনে নেটিভ `/proc/cpuinfo` পড়ায় fake Hardware/Serial আসে কি না (৩২-বিট পোর্টের ফোন-প্রমাণ)।
15. অ্যাকাউন্ট সেভের মাঝে ক্র্যাশের পর অ্যাকাউন্ট ফিরে আসে কি না (জোর করে টেস্ট ঝুঁকিপূর্ণ — না করাই ভালো, শুধু কোড-পাঠ প্রমাণ)।

## Patch 38 — x86 নেটিভ বিল্ড বাদ (shadowhook-এর x86 সাপোর্ট নেই) (2026-12-03)

## কেন
Patch 37-র bytesig ফিক্স কাজ করেছে — বিল্ড লগ (run 2026-12-03 09:36 UTC) দেখাচ্ছে armeabi-v7a [65/65] আর arm64-v8a [62/62] `libblackbox.so` লিংক হয়েছে। তারপর বিল্ড x86-এ গিয়ে ফেইল করেছে:
`Bcore/src/main/cpp/third_party/shadowhook/include/shadowhook.h:184:42: error: unknown type name 'shadowhook_cpu_context_t'` — `> Task :Bcore:externalNativeBuildDebug FAILED`, টার্গেট i686।

## কী বদলেছে
- **`Bcore/build.gradle:17` (একটাই আসল বদল)** — `abiFilters 'armeabi-v7a', 'arm64-v8a', 'x86'` → `abiFilters 'armeabi-v7a', 'arm64-v8a'`। কারণ যাচাই করা: `shadowhook_cpu_context_t` শুধু `#elif defined(__aarch64__)` আর `#elif defined(__arm__)`-এ defined (shadowhook.h ~167, ~176); x86 (`__i386__`)-এ কোনো ব্রাঞ্চই নেওয়া হয় না, কিন্তু লাইন 184 ওই টাইপটা শর্ত ছাড়াই ব্যবহার করে — upstream shadowhook 2.0.1-এ x86 সাপোর্টই নেই। শুধু `NativePropertyHook.cpp` গার্ড করলে হতো না — bytehook নিজেও shadowhook.h include করে (`bh_task_manager.c:42`), তাই bytehook-এর নিজের সোর্সও x86-এ ফেইল করত। ভেন্ডর করা shadowhook হেডার ছোঁয়া হয়নি (Patch 26-র নিয়ম), per-file x86 গার্ডও দেওয়া হয়নি।
- **যাচাই করা যুক্তি:** টেস্ট ফোন দুটোই arm64 (iQOO I2302, vivo V2310); `app/build.gradle`-এর APK split শুধু armeabi-v7a (লাইন 31/51) আর arm64-v8a (লাইন 41/61) — x86 .so বানানো হতো কিন্তু কখনো প্যাকেজ হতো না; `Bcore/pine-core/build.gradle:22`-ও শুধু এই দুটো ABI। সব `.gradle` + `.github/workflows/*.yml` ফাইলে `x86` খুঁজে দেখা হয়েছে — আর কোথাও x86 নেই, শুধু এই এক জায়গাতেই ছিল।
- **Scan 7 (নতুন)** — সব `*.gradle` + workflow `.yml`-এ `x86` grep; abiFilters-এ আর x86 নেই।

## সৎ সীমা
- **এখানে কম্পাইল হয়নি — এই প্যাচের একমাত্র প্রমাণ পরের GitHub Actions বিল্ড।** সবুজ বিল্ড + APK artifact = ঠিক হয়েছে; ইনস্টল করার APK arm64-টাই।
- **x86 এমুলেটরে আর চলবে না** — এই বিল্ডে x86 সাপোর্ট নেই। x86 এমুলেটর বিল্ড কখনো দরকার হলে shadowhook-এর x86 পোর্ট লাগবে, যা upstream দেয় না।

## Patch 38 টেস্ট করার তালিকা (ফোনে)
1. Patch 38 বিল্ড সবুজ হয় কি না (এটাই এই প্যাচের প্রমাণ) — `:Bcore:externalNativeBuildDebug` পাস করে, APK artifact আসে কি না।
2. arm64 APK ইনস্টল করে অ্যাপ খোলে কি না; Meto ক্লোনে নেটিভ হুক (ro.*) কাজ করে কি না।

## Patch 37 — নেটিভ লিংক-ফিক্স (bytesig.c duplicate) (2026-12-03)

## কেন
Patch 36-র Java ফিক্স কাজ করেছে — বিল্ড লগ (run 2026-12-03 09:23 UTC) দেখাচ্ছে
`:Bcore:compileDebugJavaWithJavac` পাস করেছে, বিল্ড নেটিভ লিংক পর্যন্ত পৌঁছেছে।
সেখানে ফেইল করেছে:
`ld: error: .../shadowhook/common/bytesig.c.o: multiple definition of 'bytesig_init'`
(আর `bytesig_protect`, `bytesig_unprotect` — একই দুটো অবজেক্ট) —
`:Bcore:externalNativeBuildDebug FAILED`, `libblackbox.so` লিংক হয়নি।

## কী বদলেছে
- **`Bcore/src/main/cpp/CMakeLists.txt` (একটাই আসল বদল)** — `BYTEHOOK_SRC`
  লিস্ট থেকে `third_party/bytehook/bytesig.c` বাদ দেওয়া হয়েছে; shadowhook-এর
  `third_party/shadowhook/common/bytesig.c`-ই শুধু কম্পাইল হয়। কারণ: bhook আর
  shadowhook দুজনেই নিজের `bytesig.c` ভেন্ডর করে, আর দুটো ফাইল functionally
  identical — `diff` দেখিয়েছে একমাত্র পার্থক্য copyright year
  (bytehook 2021-2024, shadowhook 2021-2025); `bytesig.h`-ও একই (শুধু year
  আলাদা)। দুটোই একই `blackbox` টার্গেটে কম্পাইল হচ্ছিল বলে ld-তে তিনটি
  সিম্বলের multiple definition হচ্ছিল। এই বাগ Patch 26 থেকে লুকিয়ে ছিল —
  তার আগে নেটিভ লিংক পর্যন্ত বিল্ড পৌঁছায়নি (Java কম্পাইলেই ফেইল করত)।
  ভেন্ডর করা কোনো ফাইল ডিলিট করা হয়নি, একটাও বদলানো হয়নি (Patch 26-র নিয়ম) —
  শুধু বিল্ড লিস্ট থেকে একটা বাদ; `bytehook.c` আর `shadowhook.c` দুজনেই নিজের
  `bytesig.h` থেকে একই declaration পায়, আর shadowhook-এর কম্পাইল করা কপিটাই
  দুজনের `bytesig_init` কল মেটায়।
- **Scan 6 (নতুন)** — CMakeLists-এর সোর্স লিস্টে প্রতিটি `.c`/`.cpp`/`.S`
  ফাইল ঠিক একবার করে আছে কি না যাচাই করা হয়েছে। `bh_task_manager.c` তিনবার
  দেখা গিয়েছিল — দুটোই কমেন্ট (লাইন 17, 21), আসল লিস্টে একবারই। `sh_inst.c` /
  `sh_glue.S` দুবার — arm64 বনাম arm শাখা, প্রতি ABI-তে একটাই চলে। একমাত্র আসল
  duplicate ছিল `bytesig.c`। `.c` ফাইল সরাসরি `#include` করা হয়নি কোথাও।

## সৎ সীমা
- **এখানে কম্পাইল হয়নি — এই প্যাচের একমাত্র প্রমাণ পরের GitHub Actions বিল্ড।**
  বিল্ড প্রথম ফেইল করা ABI-তেই থামে, তাই arm64-v8a এখনো চেষ্টাই হয়নি —
  একই CMakeLists ফিক্স দুই ABI-তেই প্রযোজ্য, তবে পরের ধাপে (arm64 লিংক, প্যাকেজিং)
  নতুন এরর আসতেই পারে।
- Patch 36-র Java ফিক্স নিশ্চিতভাবে কাজ করেছে — লগে `:Bcore:compileDebugJavaWithJavac`
  09:21:07-এ চলেছে, কোনো এরর ছাড়াই, তারপর বিল্ড নেটিভ ধাপে গেছে।

## Patch 37 টেস্ট করার তালিকা (ফোনে)
1. Patch 37 বিল্ড সবুজ হয় কি না (এটাই এই প্যাচের প্রমাণ) — `:Bcore:externalNativeBuildDebug`-এ আর bytesig multiple definition নেই, আর arm64-v8a ধাপটাও পাস করে কি না।
2. বিল্ড হওয়া অ্যাপ ইনস্টল হয় কি না, CloneLab খোলে কি না (নেটিভ লাইব্রেরি লোড হয়)।
3. Meto ক্লোন চলে কি না — Patch 26-র নেটিভ হুক (property + __openat) এখনো কাজ করে কি না (libblackbox.so-তে bytehook + shadowhook দুটোই লিংক হয়েছে)।

## Patch 36 — বিল্ড-ফিক্স (Camera.Size + duplicate variable) + DEVICE_TABLE পরিচয়-সংশোধন (2026-12-03)

## কেন
Patch 35 আপলোডের পর GitHub Actions বিল্ড `:Bcore:compileDebugJavaWithJavac`-এ ফেল করেছে (2026-12-03 08:20 UTC, ~২ম৩০সে) — দুই গ্রুপ এরর: (১) `CameraCharacteristicsHook.java`-তে ৯× "an enclosing instance that contains Camera.Size is required" (`Camera.Size` non-static inner class); (২) `PersonaConsistency.java:1587`-এ "variable buildMatch is already defined"। দুটো লগ (`logs_127286476053.zip` + `logs_127286553942.zip`) পড়ে এরর যাচাই করা হয়েছে। একই প্যাচে Patch 35-এ flagged DEVICE_TABLE পরিচয়-সংশোধন (V2310 = vivo Y17s, CPH2487 = OnePlus 11R 5G) — user "করো" বলেছে।

## কী বদলালো
- **Camera.Size — reflection helper** (`Bcore/.../fake/hook/CameraCharacteristicsHook.java`): `newCameraSize(int, int)` — `Camera.Size.class.getDeclaredConstructor(Camera.class, int.class, int.class)` + `setAccessible(true)` + `newInstance(null, w, h)`; constructor body শুধু width/height assign করে, outer reference ছোঁয় না, তাই null outer নিরাপদ (কোড-কমেন্টে লেখা)। ৯টা সাইটই helper-এ বদলানো (getPictureSize / getSupportedPictureSizes / getSupportedPreviewSizes / getSupportedVideoSizes / addSizeIfFits); `addSizeIfFits` void → boolean (private helper)। Fail-open: reflection ব্যর্থ হলে getPictureSize null (caller real pass-through), list মেথডগুলো empty list, HookAudit-এ ERROR একবার। কোডবেস-জুড়ে স্ক্যান: ৩৬টি `new X.Y(` হিট — ৯টি Camera.Size (ঠিক করা), বাকি ২৭টি নিরাপদ (static inner class / interface nested / AIDL Stub / anonymous impl); `obj.new Unhook` ৩টি — enclosing instance দেওয়া, বৈধ।
- **duplicate `buildMatch`** (`Bcore/.../app/PersonaConsistency.java`): int কাউন্টার → `buildFieldsMatch` (১৫৮৭, ১৬২০, ১৬৫১, ১৬৬১); boolean (৭৫৮, ৭৬১, ৭৬৭) ছোঁয়া হয়নি। পরে: `buildMatch` ৩টি, `buildFieldsMatch` ৪টি — প্রতি নামে ১টি declaration। ২৯টি মেথডের duplicate-local স্ক্যান: আর কোনো duplicate নেই (flagged `ignored`/`i`/`e` পুনরাবৃত্তি sibling scope-এ — বৈধ Java)।
- **DEVICE_TABLE সংশোধন** (`Bcore/.../app/VirtualUserSettings.java`):
  - V2310 = vivo Y17s: Android "14" → "13"; incremental "V2310_13.1.8.1" → "PD2317F_EX_A_13.0.14.0.W20" (আসল ফোনের About স্ক্রিনের build number); build id "UP1A.231005.007" → "TP1A.220905.001" (coordinator সিদ্ধান্ত: UP1A Android 14-এর build ID — version 13-র সঙ্গে অসামঞ্জস্য; TP1A.220905.001 AOSP Android 13-এর standard build ID, vivo-র Funtouch 13 fingerprint-এ এই ID-ই ব্যবহৃত হয় — V2310-ডাম্পে সরাসরি দেখা যায়নি, NOT_DONE দেখুন)। নতুন fingerprint: `vivo/V2310/V2310:13/TP1A.220905.001/PD2317F_EX_A_13.0.14.0.XXXX:user/release-keys` (শেষ ৪ অক্ষর per-user hex)।
  - CPH2487 = OnePlus 11R 5G: brand/manufacturer "OPPO" → "OnePlus"; device "CPH2487" → "OP5961L1" (টাস্কে "udon" বলা ছিল — দুটি আসল ডাম্প + UA স্ট্রিং বলছে stock `ro.product.device = OP5961L1`; "udon" কাস্টম-ROM কোডনেম, stock device নয় — প্রমাণ অনুসরণ করা হয়েছে); build id "TP1A.220905.001" → "SKQ1.221119.001"; incremental "CPH2487_13.1.0.581" → "T.R4T3.148cf36-1-a6362" (আসল ডাম্প থেকে)। নতুন fingerprint: `OnePlus/CPH2487/OP5961L1:13/SKQ1.221119.001/T.R4T3.148cf36-1-aXXXX:user/release-keys`।
  - BUILD_TABLE: V2310 → board k69v1_64_k510, hardware mt6768, SoC MT6769 (Helio G85), MediaTek; CPH2487 → board taro, hardware qcom, SoC SM8475 (Snapdragon 8+ Gen 1), Qualcomm; host "oppo-build-01" → "oneplus-build-01"।
  - CAMERA_TABLE: V2310 (V29-এর ক্যামেরা ছিল) → rear 50 MP f/1.8 1/2.45" 8160x6120 focal 4.1, OIS নেই, 4K নেই; front 8 MP f/2.0 1/3.49" 3280x2464 focal 2.5। CPH2487 (Reno10-এর ক্যামেরা ছিল) → rear 50 MP f/1.8 1/1.56" 8160x6120 focal 5.7, OIS আছে, 4K আছে; front 16 MP f/2.4 1/3.09" 4656x3492 focal 2.9। Focal mm টেবিল-ফর্মুলায় derived।
  - SENSOR_TABLE: দুই মডেলের roster যাচাই হয়েছে, row বদলানো হয়নি (Y17s ৯টি — gyro virtual-only, barometer/step নেই; 11R ১০টি — gyro আসল bmi26x, barometer/step নেই — VERIFIED absent)।
  - PRODUCT "V2310" রাখা হয়েছে (রিজিয়নভেদে V2310T/V2204/V2310_TR/V2310i — PD2317F build-এর সঙ্গে কোনটি মেলে অযাচাইকৃত)।
- **Migration — user 4 (V2310) ও user 5 (CPH2487)** (`VirtualUserSettings.java` + `UserProfileActivity.kt`): নতুন `OLD_DEVICE_TABLE` (পুরোনো ২ সারি) + `isStaleDeviceValue` / `isOldDeviceValue` / `isOldAutoFingerprint` / `isOldAutoUserAgent` — সংরক্ষিত মান পুরোনো row-র মানের সঙ্গে হুবহু মিললে আর নতুন row-র থেকে আলাদা হলে তাকে unset ধরে সংশোধিত টেবিল থেকে derive করা হয় (read-time guard, `effectiveBrand`/`effectiveDevice`/`effectiveManufacturer`/`effectiveProductName`/`effectiveBuildId`/`effectiveFingerprint`/no-arg `effectiveUserAgent`-এ); হাতে-লেখা মান কখনো ছোঁয় না (P23-র মতো সীমা: হাতে-লেখা মান পুরোনো auto মানের সঙ্গে হুবহু মিলে গেলে সেটাও re-derive হয়)। `effectiveUserAgent()` এখন `effectiveBuildId()` পাঠায়। প্রোফাইল স্ক্রিনে `looksLikeAutoDeviceValue`/`looksLikeAutoFingerprint`-এ পুরোনো মানও auto হিসেবে চেনে (country change-এ re-roll)। সংরক্ষিত prefs-এ কিছু লেখা হয় না (read-time guard মাত্র) — প্রোফাইল স্ক্রিনে পুরোনো মানই দেখাবে, যতক্ষণ না country change বা regenerate (NOT_DONE দেখুন)। Python সিমুলেশন (Java লজিক হুবহু নকল): ৯টি চেক পাস — user 5-র brand/manufacturer/device/buildId stale → OnePlus/OnePlus/OP5961L1/SKQ1.221119.001; হাতে-লেখা "Samsung" অপরিবর্তিত; পুরোনো fingerprint (per-user suffix-সহ) stale; নতুন fingerprint/UA অপরিবর্তিত।
- "V29"/"Reno10" রিপোতে আর কোথাও নেই; "lahaina" শুধু BUILD_TABLE হেডার-কমেন্টে উদাহরণ হিসেবে; "OPPO" শুধু OLD_DEVICE_TABLE + মাইগ্রেশন-কমেন্টে (ইচ্ছাকৃত) আর বেসের AndroidManifest-এর oppo launcher permission-এ (সম্পর্কহীন)।

## সৎ সীমা
- এখানে কম্পাইল হয়নি, ফোনেও টেস্ট হয়নি — এই প্যাচের একমাত্র প্রমাণ পরের GitHub Actions বিল্ড (সবুজ = ঠিক হয়েছে)।
- Camera.Size reflection: `Size(Camera, int, int)` সিগনেচার API 1 থেকে স্থিতিশীল; Android 15/16-এ public কনস্ট্রাক্টরে `setAccessible` hidden-API বিধিনিষেধের আওতায় পড়ে না। ব্যর্থ হলে fail-open (getPictureSize null → caller real pass-through; list মেথড empty list — real নয়)। `Collections.emptyList()` immutable — শুধু ব্যর্থতার পথে ফেরে।
- V2310 build id TP1A.220905.001 — AOSP Android 13 standard ID, V2310-ডাম্পে সরাসরি দেখা যায়নি (NOT_DONE)। UP1A রাখা আরও খারাপ হতো (version 13 + Android 14 build ID — নিজেই অমিল)।
- CPH2487 device OP5961L1 — দুটি ডাম্প + UA স্ট্রিং থেকে; "udon" কাস্টম-ROM কোডনেম।
- CPH2487 board "taro" — Ace 2 (op5913l1) যমজ-ডাম্প + 11R XDA রিপোর্ট থেকে, OP5961L1-র নিজস্ব ডাম্প থেকে নয়।
- V2310 board k69v1_64_k510 — আগের রাউন্ডের যাচাই থেকে; এই রাউন্ডে V2310-ডাম্প দিয়ে সরাসরি লিঙ্ক পুনঃযাচাই হয়নি।
- BUILD user/host ("builder"/"vivo-build-01"/"oneplus-build-01") — CONSTANT, অযাচাইকৃত।
- ক্যামেরার focal mm / pixel array DERIVED (টেবিল-ফর্মুলা), ডিভাইস থেকে পড়া নয়; 11R front 4656x3492 DERIVED (16 MP 4:3)।
- মাইগ্রেশন read-time guard মাত্র — stored prefs-এ পুরোনো মান থাকে (প্রোফাইল স্ক্রিনে দেখা যায়); clone-side consumer (BlackBoxLoader, LogsActivity) সংশোধিত মান পায়।

## Patch 36 টেস্ট করার তালিকা (ফোনে)
1. Patch 36 বিল্ড সবুজ হয় কি না (এটাই এই প্যাচের প্রমাণ) — `:Bcore:compileDebugJavaWithJavac`-এ আর Camera.Size / buildMatch এরর নেই।
2. Meto ক্লোন খুলে Hook audit-এ `Pine.Camera.Parameters.newCameraSize` ERROR লাইন নেই কি না (থাকলে reflection ব্যর্থ — কোন ফোনে)।
3. User 4 (V2310) ও user 5 (CPH2487)-র ক্লোনে Meto চালিয়ে Diagnostics Identity — brand OnePlus / device OP5961L1 / fingerprint `OnePlus/CPH2487/OP5961L1:13/SKQ1.221119.001/...` আর V2310-র `vivo/V2310/V2310:13/TP1A.220905.001/PD2317F_EX_A_13.0.14.0.XXXX` দেখা যায় কি না — প্রোফাইল স্ক্রিন না খুলেই (guard read-time)।
4. Persona check-এ Build.* MATCH আসে কি না (নতুন fingerprint-সহ); হাতে-লেখা brand-ওয়ালা প্রোফাইলে পুরোনো মান অপরিবর্তিত থাকে কি না।
5. ক্যামেরা ব্যবহার করা অ্যাপ (ক্যামেরা/QR স্ক্যানার) ক্লোনে খোলে কি না — `getSupportedPictureSizes` খালি list ফেরে না কি না।
6. প্রোফাইল স্ক্রিনে user 4/5-র পুরোনো মানই দেখায় কি না (stored prefs — জানা সীমা), আর country change করলে re-roll হয় কি না।

## Patch 35 — সেন্সর তালিকা + মান per-user ফেক (2026-12-03)

## কেন
Audit 8-এর কারণ #1-এর বাকি অংশের একটা বড় টুকরো: ক্লোন অ্যাপ
`SensorManager.getSensorList()` / `getDefaultSensor()` ডাকলে আসল
ফোনের সেন্সরই দেখত — প্রোফাইল মডেলের (যেমন A54-এ barometer নেই,
Pixel 7a-তে আছে) সঙ্গে কোনো মিল ছিল না; আর `registerListener`-এ
আসা মানগুলোও আসল হার্ডওয়্যারের। এই প্যাচে ক্লোনের ভেতরে সেন্সরের
তালিকা আর মান — দুটোই persona-র মডেল অনুযায়ী ফেক হয়। সূত্র:
গবেষণা রিপোর্ট `research_notes/build-fields-sensor-spoofing-20261203-0549/report.md`
(§2: GyroEmu-র fabricated-Sensor reflection, HideMyAndroid-এর
in-flight value-rewrite, Frida-র fixed-value প্যাটার্ন — যেটা
ইচ্ছা করে নেওয়া হয়নি, নিচে দেখুন) আর per-model উপস্থিতি/
অনুপস্থিতির ডেটা `clonelab-patch35-sensor-research.md` (৬ মডেলের
যাচাই করা তালিকা)।

## কী বদলালো
- **নতুন ফাইল — `Bcore/.../fake/hook/SensorHook.java` (Form B,
  CameraCharacteristicsHook-এর টেমপ্লেট):** `install()` idempotent;
  `BActivityThread.handleBindApplication`-এ
  `MicrophoneCharacteristicsHook.install()`-এর ঠিক পরে ডাকা হয়।
  মান install-সময়ে পড়া হয় না (Patch 25-এর শিক্ষা) — সব মান
  call-সময়ে `VirtualUserSettings` থেকে আসে।
- **Inventory হুক — `getSensorList(int)` / `getDefaultSensor(int)`
  / `getDefaultSensor(int, boolean)` (afterCall):** প্রোফাইল
  মডেলের roster-এর fabricated `Sensor` অবজেক্ট ফেরত দেয়; মডেলে
  নেই এমন টাইপে খালি তালিকা / null (যেমন A54-এ barometer চাইলে
  null — আসল ফোনে barometer থাকলেও); টেবিলের বাইরের মডেলে আসল
  তালিকা/সেন্সরই যায়, REAL রেকর্ড হয় (অন্য মডেলের roster বসানো
  হয় না)। প্রতি কলে Hook audit লাইন: PROFILE (fabricated) /
  REAL (pass-through) / FAKE (নিচের ফলব্যাক)।
- **Fabrication — GyroEmu reflection:** `Sensor`-এর public
  কনস্ট্রাক্টর নেই বলে no-arg declared কনস্ট্রাক্টর (না থাকলে
  যেকোনো declared কনস্ট্রাক্টর, default আর্গুমেন্টে) +
  `setAccessible`, তারপর private ফিল্ড নামে, প্রতিটি আলাদা
  try/catch-এ, fail-open। গবেষণায় যাচাই করা মাত্র ৬টা ফিল্ড-নাম
  (`mType, mStringType, mName, mVendor, mRequiredPermission,
  mHandle`); বাকি সব নাম (`mMaximumRange, mResolution, mPower,
  mMinDelay, mMaxDelay, mReportingMode, mFifoReservedEventCount,
  mFifoMaxEventCount, mHighestDirectReportRateLevel,
  mIsDynamicSensor, mIsAdditionalInfoSupported, mId, mVersion`)
  UNVERIFIED AOSP নাম — শুধু string literal-এ, সরাসরি রেফারেন্স
  নেই (SDK 28 স্টাবে কম্পাইল, hidden API সরাসরি ব্যবহার নেই —
  Patch 34-এর BuildFields-এর নিয়ম)। একই fabricated অবজেক্ট
  প্রতি কলে ফেরত যায় (মডেল-ভেদে cache) — `getSensorList()` আর
  `getDefaultSensor()` identity-তে মেলে, আসল
  `SystemSensorManager.mFullSensorsList`-এর মতো।
- **ফলব্যাক — fabrication ব্যর্থ হলে:** ওই টাইপের আসল সেন্সর
  দিয়ে filtered real তালিকা (মডেলে আছে এমন টাইপের আসল সেন্সরই,
  মডেলে নেই এমন টাইপ বাদ) — উপস্থিতি/অনুপস্থিতি ঠিক থাকে, শুধু
  ওই সেন্সরের নাম/ভেন্ডর/রেঞ্জ আসল থাকে। Hook audit-এ FAKE +
  কোন টাইপে ফলব্যাক, তা লেখা থাকে — ফোন-টেস্টে কোন পথ চলেছে
  দেখা যায়। ক্র্যাশ নয়, খালি তালিকাও নয়।
- **Values হুক — `registerListener` ৪ overload +
  `unregisterListener` ২ overload (beforeCall):** অ্যাপের
  listener-কে `RewritingListener` wrapper-এ মোড়ানো হয়;
  fabricated সেন্সরের জায়গায় একই টাইপের আসল সেন্সর দিয়ে
  আসল ম্যানেজারে রেজিস্টার করা হয় (fabricated অবজেক্ট আসল
  ম্যানেজার চেনে না); wrapper `SensorEvent.values` জায়গাতেই
  বদলে seeded মান বসিয়ে আসল listener-কে দেয়, আর best-effort-এ
  `SensorEvent.sensor`-ও fabricated অবজেক্টে বদলায় (public
  final ফিল্ড, reflection — না মানলে আসল অবজেক্টই থাকে, মান
  তবু ফেক)। `unregisterListener(listener)`-এ সব wrapper নিজে
  unregister করে আসল কল বাদ দেওয়া হয়; `(listener, sensor)`-এ
  wrapper + আসল সেন্সরে translate করে কল চলতে দেওয়া হয় —
  অ্যাপ সবসময় unregister করতে পারে। আসল ফোনে ওই টাইপের সেন্সর
  না থাকলে `registerListener` false ফেরে (আসবাব নেই — সৎ উত্তর,
  সিনথেটিক ইভেন্ট বানানো হয় না)।
- **SENSOR_TABLE + SensorSpec — `VirtualUserSettings`:** CAMERA_TABLE-এর
  প্যাটার্ন (model-keyed String[][] + parser + `sensorSpecForModel`
  + `sensorSummary()`)। ৬ মডেল: A54 ১২টি, Pixel 7a ১৩টি
  (+barometer), Redmi Note 12 ১২টি, S23 ১৩টি (+barometer), Y17s
  ৯টি (gyro virtual-only, game RV / step / barometer নেই),
  11R ১০টি (barometer / step নেই)। Barometer শুধু Pixel 7a আর
  S23-এ। IMU চিপের নাম VERIFIED শুধু A54 (LSM6DSOTR) আর 7a-তে
  (LSM6DSV); S23 (LSM6DSO) আর Note 12 (lsm6dsoq) ভাই-মডেল থেকে
  GUESS; Y17s/11R-এর চিপ অজানা — generic নাম + vendor
  "Generic", বানানো চিপ-নাম নয়। ম্যাগনেটো/লাইট/প্রক্সিমিটি/
  প্রেসারের নাম সব মডেলে অজানা — generic (A54 প্রক্সিমিটি
  vendor "Samsung" একমাত্র যাচাই করা ব্যতিক্রম — virtual
  proximity Samsung-এর ফিচার)। কম্পোজিট সেন্সর (gravity, linear
  accel, rotation vector, game/geomagnetic RV) "প্রত্যাশিত
  (UNVERIFIED)" — HAL-নিয়ম থেকে, মাপা নয়।
- **সংখ্যা — সব UNVERIFIED placeholder (কোড-কমেন্টে লেখা):**
  maxRange-এ গবেষণা-রিপোর্টের প্রচলিত Android মান (accel
  39.2266, gyro 34.9066, magneto 2000, light 40000, proximity
  5.0, pressure 1100.0); accel/gyro minDelay পর্যবেক্ষিত Hz
  থেকে হিসাব (A54 2000, 7a 2100, S23/Note 12 2300 µs — DERIVED);
  বাকি সব minDelay/resolution/power/version/fifo generic
  placeholder। কোনো মডেলেরই পূর্ণ SensorManager ডাম্প পাবলিক
  ওয়েবে নেই — আসল ফোনে `adb shell dumpsys sensorservice`
  চালিয়ে বদলাতে হবে (NOT_DONE দেখুন)।
- **Seeded মান-মডেল — `VirtualUserSettings.fakeSensorValues(type,
  nowMs)`:** seed = userId + profile model + sensor type (আর
  সময় — slow drift + noise-এর জন্য)। একই ইউজারে একই static
  offset সব কলে (আসল ফোনের resting tilt লাফায় না), দুই ইউজারে
  আলাদা offset/drift/noise। কোথাও fixed-constant অ্যারে নেই —
  `[0, 9.8, 0]`-ধরনের literal grep-এ ধরা পড়লে প্যাচ বাতিল
  (research-এর সতর্কবাণী: fixed triple সব ইউজারে এক — shared
  fingerprint, কম linkable নয়, বেশি)। মডেল (resting ফোন):
  accel-এ per-user tilt (±0.35) + slow drift + noise, |a| ~9.8;
  gravity একই tilt (accel-এর সঙ্গে সঙ্গত); linear accel residual
  (শূন্যের কাছাকাছি); rotation vector তিনটে একই quaternion
  (tilt-এর pitch/roll + per-user yaw — approximation, লেখা আছে);
  gyro শূন্যের কাছে ছোট বদল; magneto per-user base ভেক্টর
  (~30–60 µT); light indoor band (60–400 lx); proximity far
  (maxRange — discrete state); pressure per-user base
  (1008–1018 hPa)। মান roster-এর resolution-এ quantise করা হয়।
  Step counter/detector বদলানো হয় না (null — cumulative count,
  বানানো ধাপ মিথ্যা হবে)।
- **Diagnostics — `LogsActivity.kt`:** header-এর "Also NOT faked"
  তালিকা থেকে sensors বাদ (এখন ফেক হয়) + "Sensors:" লাইন
  (`sensorSummary()`, "Camera characteristics:" লাইনের ঠিক পরে,
  "Default location:"-এর আগে)। নতুন stored profile ফিল্ড নেই —
  মান userId + model থেকে আসে, দুটোই seeding loop-এ আগেই আছে।
- **PersonaConsistency — Sensors ব্লক (নতুন):**
  `sensorRosterProblem()` (barometer শুধু 7a/S23, Y17s gyro
  virtual, duplicate type নেই, maxRange/resolution > 0) +
  `sensorValuesProblem()` (একই (user, type, time)-এ দুবার একই
  মান — deterministic; |accel| ~9.8, |gyro| < 0.5, RV quaternion
  norm ~1, light indoor band, step counter null)। MATCH হলে
  চ্যানেল গণনায় যায়; টেবিলের বাইরের মডেলে REAL। সৎ লাইন:
  MATCH মানে টেবিলের আন্তঃসঙ্গতি + মডেলের plausibility — ক্লোনের
  SensorManager read-back নয় (হোস্ট প্রসেস থেকে read-back-এর
  পথ নেই; ইনস্টল-প্রমাণ শুধু Hook audit-এর
  `Pine.SensorManager.*` PROFILE লাইন)। "Sensor unfaked paths"
  REAL লাইন: NDK/HAL, calibration synthesis, step count, অনুপস্থিত
  হার্ডওয়্যারের সিনথেটিক ইভেন্ট।
- **ইচ্ছা করে করা হয়নি:** DEVICE_TABLE-এর সারি বদলানো হয়নি
  (V2310 = Y17s / Android 13, CPH2487 = OnePlus 11R / brand
  OnePlus — দুটো পরিচয়-সংশোধন NOT_DONE-তে flagged follow-up,
  প্রমাণসহ); নেটিভ/HAL পাঠ, calibration-fingerprint synthesis,
  ক্যামেরা/মাইক (Patch 30/32), GPS (Patch 32) ছোঁয়া হয়নি।

## সৎ সীমা
- এখানে কম্পাইল হয়নি, ফোনেও টেস্ট হয়নি — GitHub Actions-ই কম্পাইল চেক।
- **সেন্সর মান শুধু ফোন-রানে প্রমাণ হয়:** ক্লোনের ভেতরে sensor-info
  অ্যাপে প্রোফাইল মডেলের সেন্সর দেখা + দুই ইউজারে আলাদা seeded মান
  (টেস্ট তালিকা দেখুন)। Diagnostics-এর MATCH টেবিলের আন্তঃসঙ্গতি
  প্রমাণ করে, ক্লোনের SensorManager-এর ফেরত প্রমাণ করে না।
- **সংখ্যাগত মান UNVERIFIED placeholder:** maxRange/resolution/power/
  version/minDelay/fifo — কোনোটিই আসল ফোন থেকে মাপা নয়। আসল ডাম্প
  পেলে বদলাতে হবে; ভুল-but-plausible সংখ্যা নিজেই fingerprint-tell।
- **Fabrication Android 15/16-এ আটকাতে পারে:** `Sensor` private
  ফিল্ডে reflection + hidden-API নিয়ম — 15/16-এ এর কোনো টেস্ট
  গবেষণায় পাওয়া যায়নি। আটকালে ফলব্যাক (filtered real list) চলে —
  উপস্থিতি ঠিক থাকে, নাম/ভেন্ডর আসল থাকে; Hook audit-এর FAKE লাইনেই
  ধরা পড়বে।
- **`SensorEvent.sensor` বদলানো best-effort:** final ফিল্ডে
  reflection ART 15/16-এ না মানলে ইভেন্টে আসল সেন্সর অবজেক্টই
  থাকে (মান তবু ফেক) — অ্যাপ `event.sensor.getName()` মিলিয়ে
  দেখলে অমিল ধরা পড়বে।
- **তিন RV সেন্সরে একই quaternion — approximation:** আসল
  হার্ডওয়্যারে gyro-only game RV আর mag-only geomagnetic RV
  সামান্য আলাদা হয়; এই প্যাচে এক orientation থেকে তিনটে বানানো
  হয়।
- **Resting-ফোন মডেল মাত্র:** ফোন নড়লে/হাঁটলে accel/gyro-র
  মান আসল গতির সঙ্গে মিলবে না — wrapper আসল গতিকে মুছে seeded
  resting-মান বসায়। ব্যবহারকারী নড়াচড়া করছে এমন অ্যাপে এটা
  অমিল হিসেবে ধরা পড়তে পারে (NOT_DONE)।
- **Step counter/detector-এর মান আসলই থাকে;** প্রোফাইল মডেলে
  step না থাকলে (Y17s/11R) তালিকায় নেই, কিন্তু আসল ফোনের step
  count-ও বদলানো হয় না — register করলে আসল count যায়।
- **Persona-র Sensors চ্যানেল by-construction সীমা:** roster +
  মান-মডেলের দুই দিকই একই টেবিল/getter থেকে আসে — "হুক ইনস্টল
  হয়েছে" প্রমাণ করে না, শুধু "টেবিল আর মডেল নিজেদের সঙ্গে
  সঙ্গত" প্রমাণ করে। ইনস্টল-প্রমাণ শুধু Hook audit-এর PROFILE
  লাইন (clone runtime)।

## Patch 35 টেস্ট করার তালিকা (ফোনে)
1. Patch 35 বিল্ড করে ক্লোনে sensor-info অ্যাপ (যেমন "Sensor List" / "Sensor Toolbox") খুলে প্রোফাইল মডেলের সেন্সর আসে কি না — A54-ইউজারে barometer নেই, Pixel 7a-ইউজারে barometer আছে; Y17s-ইউজারে gyro "Virtual Gyroscope"।
2. Hook audit export-এ `Pine.SensorManager.getSensorList` / `getDefaultSensor` PROFILE লাইন আসে কি না; fabrication ব্যর্থ হলে FAKE লাইন (কোন টাইপে) আসে কি না।
3. দুই ইউজারে (একই ফোনে) accel/gyro/light-এর মান আলাদা কি না (seeded per-user) — একই মান এলে seed কাজ করেনি; `[0, 9.8, 0]`-ধরনের স্থির মান এলে মডেল ভাঙা।
4. একই ইউজারে accel-এর magnitude ~9.8 থাকে কি না, gyro শূন্যের কাছে ছোট বদলায় কি না, light indoor band-এ ঘোরে কি না।
5. Barometer-ওয়ালা মডেলের (7a/S23) ক্লোন আসল ফোনে (যেমন iQOO — barometer আছে কি না দেখে) `registerListener` করে মান পায় কি না; barometer-ছাড়া মডেলে `getDefaultSensor(TYPE_PRESSURE)` null দেয় কি না।
6. সেন্সর ব্যবহার করা অ্যাপ (কম্পাস/level/ফিটনেস) ক্লোনে ক্র্যাশ না করে খোলে কি না; listener unregister (অ্যাপ বন্ধ) করার পর আবার খুললে রেজিস্টার হয় কি না (wrapper-ম্যাপ লিক নয়)।
7. Diagnostics Identity-তে "Sensors:" লাইন আসে কি না; Persona check-এ Sensors MATCH আসে কি না; হাতে-লেখা মডেল-override-এ Sensors REAL আসে কি না।
8. আসল ফোনের `adb shell dumpsys sensorservice` ডাম্প নিয়ে SENSOR_TABLE-এর সংখ্যা (name/vendor/maxRange/resolution/power/minDelay/version) মিলিয়ে দেখা — অমিল থাকলে টেবিল আপডেট (পরের প্যাচ)।

## Patch 34 — Build.* static ফিল্ড reflection + JNI ফলব্যাক (2026-12-03)

## কেন
Audit 8-এর কারণ #1-এর বাকি অংশ: ক্লোন অ্যাপ `Build.MODEL` / `Build.BRAND` / `Build.FINGERPRINT` সরাসরি পড়লে ro.* হুক তাকে ছোঁয় না — Java ফিল্ড পড়া আর SystemProperties পড়া দুটো আলাদা পথ। Patch 24-এ ro.* ফেক হয়েছে, কিন্তু `Build.*` ফিল্ডে আসল ফোনের মানই ছিল। এই প্যাচে ক্লোন প্রসেসের `android.os.Build` স্ট্যাটিক ফিল্ডগুলোই persona-র মানে বদলে দেওয়া হয় — Spoofgalaxy-র `HookEntry.kt`-এর কৌশল (reflection, `getDeclaredField` → `setAccessible` → `field.set(null, value)`, প্রতি ফিল্ডে আলাদা try/catch, final-modifier ছোঁয়া হয় না)। সূত্র: https://github.com/mutz555/Spoofgalaxy (DeepWiki সারাংশ: https://deepwiki.com/mutz555/Spoofgalaxy/3-native-hooking-(libspoof.so)) — Spoofgalaxy নিজে prebuilt `libspoof.so` (C++ সোর্স নেই) শিপ করে; CloneLab বাইনারি নেয়নি, Java reflection-এ একই per-process field-overwrite প্যাটার্ন বাস্তবায়ন করেছে।

## কী বদলালো
- **নতুন ফাইল — `Bcore/.../app/BuildFields.java`:** শুধু `java.lang.reflect`, কোনো Xposed import / নতুন ডিপেন্ডেন্সি নেই। `apply()` / `isApplied()` / `getFieldResults()` (insertion-ordered map, ফিল্ড → `"PROFILE"` / `"REAL"`) — পাবলিক কন্ট্রাক্ট। ২০টা ফিল্ড: `Build` থেকে BRAND, MANUFACTURER, DEVICE, PRODUCT, MODEL, FINGERPRINT, BOARD, HARDWARE, DISPLAY, ID, TAGS, TYPE, USER, HOST, SOC_MODEL, SOC_MANUFACTURER; `Build.VERSION` থেকে RELEASE, INCREMENTAL, SDK_INT, CODENAME। প্রতিটি ফিল্ড আলাদা try/catch-এ — একটা ব্যর্থ হলে বাকিগুলো থামে না, ক্লোন ক্র্যাশ করে না, ব্যর্থ ফিল্ডে আসল মানই থাকে (fail-open)। প্রতি ফিল্ডে Hook audit লাইন: `Build.<FIELD>` + PROFILE (লেখা হয়েছে) / REAL (আসল মানের preview-সহ)।
- **মান — সব এক persona টেবিল থেকে (`VirtualUserSettings`):** BRAND/MANUFACTURER/DEVICE/PRODUCT/MODEL/FINGERPRINT/ID — আগের effective getter (ro.* হুক আর UA-র সঙ্গে একই মান); BOARD/HARDWARE/SOC_MODEL/SOC_MANUFACTURER/USER/HOST — নতুন `BUILD_TABLE` (প্রতি মডেলে: board/platform codename, চিপ নম্বর, ভেন্ডর, build user/host — বিস্তারিত কোড-কমেন্টে, সোর্সসহ); DISPLAY = buildId + "." + incremental; RELEASE = টেবিলের Android ভার্সন; SDK_INT = সেই ভার্সনের SDK লেভেল (13→33, 14→34); CODENAME = "REL"; INCREMENTAL = টেবিলের build number; TYPE/TAGS = fingerprint-এর `:type/tags` অংশ থেকে parse ("user"/"release-keys")। হাতে-লেখা মডেল টেবিলের বাইরে হলে BOARD/SoC/USER/HOST লেখা হয় না (REAL) — অজানা মডেলে মান বানানো হয়নি।
- **কল সাইট — `BActivityThread.handleBindApplication`:** `onBeforeCreateApplication(...)`-এর ঠিক পরে, `fakeProcIdentityFiles()`-এর আগে, `makeApplication`-এর আগে। `onBeforeCreateApplication` নিজে শুধু callback dispatch করে — প্রোফাইল ভরে BlackBoxLoader-এর `beforeCreateApplication` callback-এর ভেতরে `applyUserProfile` (BlackBoxLoader.kt:100); তাই `apply()` ওই কলের পরে বসানো হয়েছে, তার ভেতরে নয়। `NativeCore.init` (লাইন ~372) আগেই চলে বলে JNI ফলব্যাকের lib তখন লোডেড।
- **JNI ফলব্যাক — বানানো হয়েছে:** `NativeCore.setBuildField` / `setBuildIntField` (Java decl) + `BoxCore.cpp`-এ `setBuildFieldImpl`/`setBuildField`/`setBuildIntField` + `gMethods[]`-এ ২টা এন্ট্রি। নতুন নেটিভ ফাইল নেই, CMake/Gradle বদল নেই। শুধু reflection ব্যর্থ হওয়া ফিল্ডে ডাকা হয়; `SetStaticObjectField`/`SetStaticIntField` Java-র final-চেক বাইপাস করে। যেকোনো JNI ব্যর্থতা false ফেরে → REAL।
- **ইচ্ছা করে করা হয়নি:** SERIAL লেখা হয়নি (Android 10+ -এ `READ_PRIVILEGED_PHONE_STATE` লাগে; serial আগেই `getSerialForPackage`/effectiveSerial + /sys ফাইলে কভার); final-modifier ছোঁয়া হয়নি; `Build.getSerial()` ছোঁয়া হয়নি; `SECURITY_PATCH` / `SUPPORTED_ABIS` / `CPU_ABI` — এই প্যাচের তালিকায় নেই, বাকি (NOT_DONE দেখুন)।
- **PersonaConsistency — Build.\* ব্লক এখন মাপা হয় (আগে সবসময় REAL):** `Bcore/.../app/PersonaConsistency.java` — পুরনো ৭-ফিল্ডের "direct field reads see the real phone" ব্লক বদলে নতুন তুলনা: এই প্রসেসের আসল `Build.*` মান (MODEL/BRAND/DEVICE/MANUFACTURER/PRODUCT/ID/FINGERPRINT + BOARD/HARDWARE/DISPLAY/TAGS/TYPE/USER/HOST + `Build.VERSION` RELEASE/INCREMENTAL/SDK_INT/CODENAME + reflection-এ পড়া SOC_MODEL/SOC_MANUFACTURER — SDK 28 স্টাবে SOC ফিল্ড নেই বলে `getDeclaredField("SOC_MODEL")` নামে, try/catch-এ) বনাম `BuildFields` যে effective\* getter লেখে সেই একই মান (`effectiveBoard()` / `effectiveHardware()` / `effectiveDisplay()` / `effectiveBuildTags()` / `effectiveBuildType()` / `effectiveBuildUser()` / `effectiveBuildHost()` / `effectiveAndroidVersion()` / `effectiveIncremental()` / `effectiveSdkInt()` / `effectiveSocModel()` / `effectiveSocManufacturer()` + আগের ৭টি) — দুটো একই সোর্স থেকে আসে বলে drift হতে পারে না। প্রতি ফিল্ডে MATCH (মান মিলেছে) / REAL (মান আলাদা — লেখা ব্যর্থ বা apply হয়নি); সব তুলনাযোগ্য ফিল্ড মিললে চ্যানেল MATCH (গণনায় যায়), একটাও অমিল হলে চ্যানেল REAL (কখনো pass নয়)। `BuildFields.isApplied()` false হলে পুরো ব্লক NOT APPLIED (pass নয়) — Diagnostics হোস্ট প্রসেসে চলে বলে সেখানে এটাই স্বাভাবিক ফল (নিচে "সৎ সীমা" দেখুন)। মানের সোর্স নেই এমন ফিল্ড (অজানা মডেলে BOARD/HARDWARE/SOC/USER/HOST, অজানা ভার্সনে RELEASE/INCREMENTAL/SDK_INT — `BuildFields` সেগুলো লেখেই না) INFO লাইন হিসেবে আসে — MATCH নয়, ব্যর্থ লেখাও নয়। `BuildFields` ক্লাস reflection-এ (`Class.forName`) ধরা হয়, যাতে Patch 34-এর মডিউল-ফাইল না থাকা বিল্ডেও Diagnostics ভেঙে না যায় — তখন NOT APPLIED (মডিউল নেই)। সৎ লাইন: "MATCH only proves the Java field in this process equals the persona row — it does NOT prove native code / system_server / earlier caches see the fake value." Header-কমেন্টের "Build.* এখনো REAL" বাক্যও আপডেট করা হয়েছে।
- **Diagnostics Identity — "Build fields:" লাইন (নতুন):** `app/.../view/setting/LogsActivity.kt` — নতুন `buildFieldsLine()`: প্রতি ইউজারে Serial লাইনের পরেই `BuildFields.getFieldResults()` থেকে প্রতি ফিল্ডে PROFILE/REAL + এক লাইনে সারাংশ (`N PROFILE / M REAL`), যেমন `Build fields: BRAND PROFILE, ..., SOC_MODEL REAL (write failed) (19 PROFILE / 1 REAL)`। `BuildFields` reflection-এ ধরা হয় (মডিউল না থাকলে "(BuildFields module not present — Patch 34 not installed)"); apply() না চললে (হোস্ট প্রসেসে এটাই হয়) লাইন NOT APPLIED দেখায়, কারণসহ। Identity-র header-টেক্সটও ঠিক করা হয়েছে: "Direct Build.* field reads still see the real model" আর "Also NOT faked: ..., Build.* static fields, ..." — দুটোই এখন ভুল (ক্লোনে Build ফিল্ড ফেক হয়), বদলে লেখা হয়েছে ক্লোনে প্রোফাইল মান যায়, হোস্ট Diagnostics-এ আসল মানই থাকে। Persona check ট্যাবে আলাদা কিছু যোগ করতে হয়নি — `PersonaConsistency.checkForUser()`-এর নতুন Build.\* ব্লক সেখানেই আসে। নতুন strings.xml এন্ট্রি নেই — Diagnostics লাইনগুলো কোড-স্ট্রিং (আগের প্যাচগুলোর নিয়ম)। Kotlin ≤1.4।

## সৎ সীমা
- এখানে কম্পাইল হয়নি, ফোনেও টেস্ট হয়নি — GitHub Actions-ই কম্পাইল চেক।
- **Android 15/16-এ `Field.set` কাজ করবে কি না UNVERIFIED** (গবেষণায় এই কোডের 15/16 টেস্ট পাওয়া যায়নি) — JNI ফলব্যাকও 15/16-এ অপ্রমাণিত। ফোন-প্রমাণ: Hook audit-এ `Build.<FIELD>` PROFILE/REAL লাইন।
- **BOARD/HARDWARE/USER/HOST মান আসল ডিভাইস থেকে পড়া নয়** — পাবলিক SoC স্পেক (চিপ নম্বর/প্ল্যাটফর্ম codename) + build-server প্যাটার্নের per-model constant; ভুল host/board নিজেই tell হতে পারে (NOT_DONE-তে ফোন-যাচাইয়ের তালিকা)।
- **SDK_INT লেখা হলেও আগে-থাকা cache বদলায় না:** ফ্রেমওয়ার্ক/অ্যাপ কোড `SDK_INT` আগেই পড়ে branch নিয়ে থাকলে এই লেখা তার ওপর কাজ করে না।
- **Per-process মাত্র:** অন্য প্রসেস, system_server, নেটিভ `ro.*` পাঠক এই লেখা দেখে না (সেগুলো ro.* হুকের কাজ)।
- **Diagnostics (হোস্ট প্রসেস) Build লেখা দেখতে পায় না — NOT APPLIED-ই সঠিক ফল:** `BuildFields.apply()` শুধু ক্লোন প্রসেসে চলে (`handleBindApplication`); Diagnostics অ্যাক্টিভিটি হোস্ট প্রসেসে চলে, যেখানে apply() কখনো চলে না। তাই Identity-র "Build fields:" লাইন আর Persona check-এর Build.\* ব্লক হোস্টে NOT APPLIED দেখাবে — এটা প্যাচের ব্যর্থতা নয়, আর্কিটেকচারের সত্য। PROFILE/REAL-এর প্রমাণ শুধু ক্লোন-সাইডে: Hook audit-এর `Build.<FIELD>` লাইন আর ক্লোনের ভেতরের অ্যাপে `Build.MODEL` সরাসরি পড়া (টেস্ট তালিকার ৭–৯ দেখুন)। Persona-র MATCH-ও শুধু সেই প্রসেসের Java ফিল্ড persona-সারির সঙ্গে মিলেছে প্রমাণ করে — নেটিভ কোড / system_server / আগেই cache করা মান ভুয়া দেখছে, তা প্রমাণ করে না।
- **Persona-র Build চ্যানেল by-construction সীমা:** তুলনার দুই দিকই একই effective\* getter থেকে আসে — এটা "লেখা মান আর persona-সারি মেলে" প্রমাণ করে, "লেখাটা ক্লোন-প্রসেসে ইনস্টল হয়েছে" প্রমাণ করে না। ইনস্টল-প্রমাণ শুধু Hook audit-এর PROFILE লাইন (clone runtime)।

## Patch 34 টেস্ট করার তালিকা (ফোনে)
1. Patch 34 বিল্ড করে Meto ক্লোন খুলে Hook audit export-এ ২০টা `Build.<FIELD>` লাইন আসে কি না; কয়টা PROFILE, কয়টা REAL (কোন ফিল্ডে reflection ব্যর্থ হলো)।
2. Diagnostics Identity-র মানের সঙ্গে `Build.*` মান মেলে কি না (MODEL/FINGERPRINT/ID/VERSION) — একই persona কি না।
3. দেশ বদলে (ES → IT) Build মান বদলায় না (মডেলের দেশ নেই), শুধু operator/GPS বদলায়।
4. হাতে-লেখা মডেল-override (টেবিলের বাইরে) দিলে BOARD/SOC/HOST লাইনে REAL আসে কি না (fail-open, ক্র্যাশ নয়)।
5. রিসাইকেল প্রসেসে (আগের ইউজারের ক্লোন বন্ধ করে অন্য ইউজারের ক্লোন) Build মান নতুন ইউজারেরটাই আসে কি না (পুরনো মান লেগে থাকে কি না)।
6. `getFieldResults()`-এর মান Hook audit লাইনের সঙ্গে মেলে কি না (দুটোই PROFILE/REAL)।
7. Diagnostics export-এ Identity-র "Build fields:" লাইন আসে কি না — হোস্ট প্রসেস বলে NOT APPLIED দেখাবে (এটাই সঠিক; PROFILE দেখানোর কথা নয় — উপরে "সৎ সীমা" দেখুন)। Persona check ট্যাবেও Build.\* ব্লক NOT APPLIED দেখাবে, একই কারণে।
8. ক্লোনের ভেতরে `Build.MODEL` সরাসরি পড়া অ্যাপ (Device Info / camera-info অ্যাপ) প্রোফাইল মডেল দেখায় কি না — আসল ফোনের মডেল (iQOO I2302) নয়। একই অ্যাপে `Build.FINGERPRINT` / `Build.VERSION.RELEASE` / `SDK_INT` প্রোফাইলের সঙ্গে মেলে কি না।
9. টেবিলের বাইরের হাতে-লেখা মডেলে Persona-র Build ব্লক BOARD/SOC/USER/HOST-এ NO SOURCE INFO দেখায় কি না (MATCH বা REAL নয়)।

## Patch 33 — Diagnostics + persona-consistency check (2026-12-03)

## কেন
ফিঙ্গারপ্রিন্ট-ফেকিং গবেষণার মূলনীতি: "সব চ্যানেলে ফেক, নইলে একটাও নয় — এক চ্যানেল ফেক + আরেকটা আসল, দুটো আসলের চেয়েও খারাপ (cross-check-এ অমিল = Tampered Request)"। Patch 19–32 চ্যানেল ধরে ধরে ফেক বানিয়েছে, কিন্তু কোনো জায়গায় এক নজরে দেখা যেত না — এক ইউজারের সব চ্যানেল একই persona (প্রোফাইলের device-table সারি + দেশ) বলছে কি না। এই প্যাচে সেই cross-check দৃশ্যমান করা হয়েছে: Diagnostics-এ নতুন "Persona check" ট্যাব — প্রতি ইউজারে প্রতিটি চ্যানেল MATCH / MISMATCH, আর এখনো-আসল চ্যানেল সৎভাবে REAL, পড়া যায় না এমন চ্যানেল UNVERIFIED। এটা 26–33 প্ল্যানের শেষ প্যাচ। **এই প্যাচ শুধু পড়ে আর রিপোর্ট করে — কোনো হুক বা ফেক মান বদলানো হয়নি।** কোনো চেকে আসল হুক-বাগ ধরা পড়লে সেটা ঠিক করা হয়নি, NOT_DONE.md-তে লেখা আছে।

## কী বদলানো হয়েছে
- **PersonaConsistency (নতুন ফাইল):** `Bcore/.../app/PersonaConsistency.java` — `checkForUser(userId, timezoneId)`। প্রতি ইউজারের ব্লক: header + চ্যানেল-লাইন + `Persona: N/M MATCH` সামারি (MISMATCH / SKIP / REAL / UNVERIFIED তালিকাসহ)। সব মান হোল্ডার-seed করা অবস্থায় সেই একই effective\* getter / `BActivityThread.fakeSystemProperty()` resolver দিয়ে পড়া হয়, যা হুকগুলো ব্যবহার করে — তাই চেকটি দেখায় অ্যাপ যা পাবে, স্টোর করা মানের দ্বিতীয় কপি নয়। শুধু read-only: কোনো setter কল, ফাইল write, stored-value বদল নেই। ক্লোন-স্টার্টে চলে না — Diagnostics থেকে চাহিদা-মাফিক (on-demand) ডাকা হয়।
- **LogsActivity (ঠিক করা + নতুন ফাংশন):** `app/.../view/setting/LogsActivity.kt` — নতুন `buildPersonaCheckText()`: `buildIdentityText()`-এর পুরো seeding ব্লক হুবহু নকল + ৩টি বাড়তি seed লাইন (`setAndroidId` / `setImei` / `setMeid` — Identity two-arg কলে স্টোর করা মান সরাসরি পাস করে, কিন্তু Persona শুধু no-arg getter ডাকে বলে এই ৩টি seed না করলে চেকটি derived-মান বনাম derived-মান মেলাত)। প্রতি ইউজারে `PersonaConsistency.checkForUser()` ডাকা হয়; cross-user সংগ্রহ loop-এর ভেতরে, `clear()`-এর আগে (android_id / local IP / MAC / Widevine device ID + প্রতি প্যাকেজের firstInstallTime); loop-শেষে cross-user ব্লক। `exportLogs()`-এ background thread-এ `=== PERSONA CHECK ===` সেকশন (Identity-র পরে, Hook audit-এর আগে); `clearLogs()`-এ viewMode 4 শাখা — readonly toast + return (নইলে fall-through হয়ে App log মুছে যেত)। `buildPersonaCheckText()`-এর ভেতরে `getString()` নেই (export thread UI thread নয়)। Kotlin ≤1.4।
- **strings.xml:** `app/.../res/values/strings.xml` — ২টি নতুন স্ট্রিং: `diagnostics_persona_check` ("Persona check", বাটনের লেবেল) আর `diagnostics_persona_check_readonly` (Clear-এর toast)। দুটোতেই apostrophe নেই।
- **VirtualUserSettings (১টি overload):** `Bcore/.../app/VirtualUserSettings.java` — নতুন no-arg `effectiveWidevineHex()` → `effectiveWidevineHex(sUserId, sWidevineId)`, ঠিক `effectiveProvisioningHex()` / `effectiveServiceCertificateHex()`-এর no-arg রূপের মতো। আর কোনো বদল নেই।

## চ্যানেল-ভিত্তিক verdict-নিয়ম
শুধু MATCH / MISMATCH গণনায় যায় (`N/M MATCH`); REAL / UNVERIFIED / SKIP কখনো গণনায় যায় না, কখনো pass হিসেবে লেখা হয় না। আসল-থাকা চ্যানেল কখনো MATCH দেখাবে না।
- **Model:** ro.product.model == effectiveModel == UA model → MATCH। /proc/cpuinfo Hardware = manufacturer + model (same getter; redirect install UNVERIFIED)।
- **Build:** ro.build.id + ro.build.fingerprint + UA Build id → MATCH।
- **ro.\* identity (বাকি ৪ কী):** ro.product.brand/device/manufacturer/name বনাম effectiveBrand/Device/Manufacturer/ProductName → MATCH।
- **Serial:** ro.serialno == effectiveSerial → MATCH (cpuinfo Serial / /sys serial / getSerialForPackage — same getter; redirect install UNVERIFIED)। Revision = serial-এর প্রথম ৪ অক্ষর (by-construction নিয়ম)।
- **/proc/version:** হোস্টের আসল /proc/version পড়ে kernel token নিয়ে expected ফেক স্ট্রিং পুনর্গণনা (`"Linux version " + kernel + " (builder@buildhost) #1 SMP PREEMPT"`) — read-back নয়, recompute। পড়া/parse গেলে MATCH; না গেলে UNVERIFIED, কখনো MATCH নয়। kernel token আসল থাকাটা REAL-by-design — MISMATCH নয়।
- **Android version / Chrome version:** টেবিল-সারি বনাম UA Android → MATCH; UA Chrome parse হলে MATCH — তবে "no independent expected Chrome version; MATCH means UA ↔ hints agree" (W1)।
- **MediaDrm:** systemId + securityLevel — স্টোর করা মান থাকলে সেটা, নইলে টেবিল; টেবিল-সারি না থাকলে SKIP (MD5 fallback চেক করা হয় না)।
- **MediaDrm byte[]:** deviceUniqueId / provisioningUniqueId / serviceCertificate — প্রতিটি ৩২-hex, তিনটি একে-অপরের সঙ্গে coincide করে না → MATCH। এক ইউজারে derived-মান — cross-user আলাদা হওয়া Diagnostics-এর cross-user ব্লকে।
- **Country:** operator iso + sim operator iso + operator alpha (gsm.\* resolver) + operator numeric পুরোটা (mcc + "01", resolver == effectiveOperatorCode — same resolver বলে MCC + suffix-ই চেক হয়) + SIM iso + locale + timezone + GPS + proxy — সব প্রযোজ্য sub-check মিললে MATCH, একটাও অমিল হলে MISMATCH। GPS-এ লোকেশন না থাকলে `NO LOCATION (clone reports real GPS) — DIFFERS` (Patch 32-এর শব্দের সঙ্গে মেলানো, MISMATCH-ই থাকে)।
- **Network:** DHCP/wlan0 IP + MAC — স্টোর করা মান থাকলে সেটা, নইলে derived। স্টোর করা না থাকলে চেকটি শুধু "seeding ঠিক আছে" প্রমাণ করে (tautology-সীমা)।
- **Android ID:** ১৬-hex ফরম্যাট → MATCH (স্টোর করা থাকলে "(from profile)", নইলে "(auto per-user)")। এক ইউজারে stored বনাম derived মেলানো যায় না — আসল শক্তি cross-user ব্লক।
- **Wi-Fi scan:** scan list খালি নয়; প্রতিটি BSSID বৈধ MAC, একে-অপরের থেকে আর Wi-Fi MAC থেকে আলাদা; saved SSID == scan[0] বা স্টোর করা SSID → MATCH।
- **Bluetooth:** bonded নাম খালি নয়; bonded address বৈধ MAC, Wi-Fi MAC ও scan BSSID থেকে আলাদা → MATCH। adapter address 02:00:00:00:00:00 assert-only লাইন (MATCH নয়)।
- **Camera:** rear + front CameraSpec-এর আন্তঃসঙ্গতি — pixelW×pixelH ≈ MP×10⁶ (±৫%), physicalSize ০.৮/০.৬ অনুপাত, focalMm > 0, aperture > 0, minFocus >= 0, OIS {0,1} iff rear OIS, flash rear-only → MATCH। এটা CameraSpec-এর নিজের সঙ্গে নিজের সঙ্গতি — আসল `CameraCharacteristics.get()` read-back নয় (Diagnostics থেকে read-back পথ নেই)। টেবিল-সারি না থাকলে REAL (pass-through)। ফেক করা হয়নি এমন কী — SCALER_STREAM_CONFIGURATION_MAP, SENSOR_ORIENTATION, ultrawide/telephoto — আলাদা REAL লাইন, কখনো MATCH নয়।
- **SIM/sub:** sub id == 1+userId + SIM serial পুনর্গণনা (`"89"+imsi[0:15]+"01"`, IMSI ছোট হলে derived-IMSI নিয়ম) + slot 0 / phoneId 0 / SIM_STATE 5 → MATCH।
- **Install time:** প্রতি ইনস্টল করা প্যাকেজে firstInstallTime > 0 && <= lastUpdateTime → MATCH; একটাও ভাঙলে MISMATCH (প্যাকেজ-নামসহ); কোনো প্যাকেজ না থাকলে বা একটাও পড়া না গেলে SKIP; পড়তে ব্যর্থ হলে UNVERIFIED। Bcore থেকেই সরাসরি ডাকা হয় (`BlackBoxCore.getBPackageManager().getInstalledPackagesAsUser(userId)` — BlackBoxCore Bcore-র ক্লাস, public static; LogsActivity একই কল একই host-প্রসেস থেকে করে) — LogsActivity-তে detour লাগেনি, নতুন overload/paremeterও নয়।
- **Accounts:** INFO verdict — কখনো MATCH গণনায় যায় না। count + distinct type-গুলো ছাপা হয়, নাম কখনো নয়; per-user ফাইল accounts-\<userId\>.conf আছে কি না লেখা হয় (না থাকলেও স্বাভাবিক, MISMATCH নয়)।
- **Installer:** UNVERIFIED — expected com.android.vending (clone PMS proxy-র কনস্ট্যান্ট); Diagnostics থেকে clean read-back নেই, প্রমাণ শুধু Hook audit / clone runtime।
- **এখনো REAL (কখনো pass নয়):** Build.\* static ফিল্ড (৭-এর মধ্যে কয়টি আলাদা গোনা হয়), Firebase Installation ID, GAID, পাবলিক IP। **UNVERIFIED (কখনো MATCH নয়):** WebView proxy rule order, Client Hints-এর আসল WebView-এ প্রয়োগ, /proc + /sys redirect ইনস্টল, installer।
- **Cross-user ব্লক (LogsActivity):** android_id / local IP / MAC / Widevine device ID — দুই ইউজারে এক হলে "MISMATCH — \<মান\> shared by users A and B", সব আলাদা হলে "differs per user (N users)"। প্রতি প্যাকেজের firstInstallTime ইউজার-ভেদে আলাদা কি না (host install time + ১ ঘণ্টা × userId, Patch 28) — এক হলে MISMATCH। Firebase/GAID/পাবলিক IP cross-user ব্লকেও আসে না — Diagnostics থেকে মাপা যায় না।

## সৎ সীমা
- এখানে কম্পাইল হয়নি, ফোনেও টেস্ট হয়নি — GitHub Actions-ই কম্পাইল চেক।
- **MATCH মানে শুধু চ্যানেলগুলো পরস্পরের সঙ্গে মেলে।** সার্ভার মানবে কি না, তা প্রমাণ করে না (পাবলিক IP, সার্ভার-সাইড ফিঙ্গারপ্রিন্ট, অ্যাকাউন্ট-ইতিহাস Diagnostics-এর বাইরে)।
- **by-construction MATCH-গুলো সীমিত:** ro.\*/operator/Client Hints/MediaDrm-এর অনেক চেক একই getter/resolver দুদিক থেকে পড়ে — এগুলো "হুক ইনস্টল হয়েছে" প্রমাণ করে না, শুধু "মানগুলো পরস্পরের সঙ্গে সঙ্গত" প্রমাণ করে। ইনস্টল-প্রমাণ শুধু Hook audit-এর PROFILE লাইন (clone runtime)।
- **/proc/version MATCH-টাও recompute:** expected স্ট্রিং হোস্ট-ফাইল থেকেই বানানো — redirect বসেছে কি না, তা এতে প্রমাণ হয় না।
- **Patch 32 zip-এ ভাঙা LogsActivity ঢুকে গিয়েছিল** (buildPersonaCheckText() ছিল না, স্ট্রিং ছিল না) — Patch 33 zip-এ অবশ্যই ঠিক করা LogsActivity.kt থাকতে হবে, নইলে Patch 32 ইনস্টল করা ফোনে Diagnostics বিল্ড ভাঙবে।
- ফোন-প্রমাণ বাকি (টেস্ট তালিকা নিচে)।

## Patch 33 টেস্ট করার তালিকা (ফোনে)
1. Patch 33 বিল্ড করে Diagnostics খুলে "Persona check" ট্যাপ করলে প্রতি user-এর ব্লক আসে কি না; `N/N MATCH` সামারি ঠিক কি না।
2. দুই user-এর android_id / local IP / MAC / Widevine ID আলাদা দেখায় কি না (cross-user ব্লক)।
3. দেশ বদলে (ES → IT) Country লাইন MATCH থাকে কি না; timezone বদলে MISMATCH ধরা পড়ে কি না।
4. হাতে-লেখা model override-এ Camera REAL লাইন আসে কি না; table-মডেলে camera আন্তঃসঙ্গতি MATCH।
5. Export .txt-এ `=== PERSONA CHECK ===` সেকশন আসে কি না; Clear চাপলে App log মোছে না (readonly toast আসে)।
6. Hook audit-এ `Pine.CameraCharacteristics.get` PROFILE লাইন আর `MediaDrm.getPropertyString(systemId)` PROFILE লাইন — persona-র দাবির সঙ্গে মেলে কি না (runtime প্রমাণ)।

## Patch 32 — ক্যামেরা/মাইক characteristics + GPS সঙ্গতি (2026-12-03)

## কেন
ফিঙ্গারপ্রিন্ট-ফেকিং গবেষণার গ্রুপ ১০ দেখিয়েছে, ক্যামেরা/মাইকের **কনটেন্ট** (ফ্রেম/অডিও) আর **পরিচয়** (characteristics) দুটো আলাদা চ্যানেল — C Lab (Patch 30) কনটেন্ট বদলায়, কিন্তু `getCameraCharacteristics()` পড়লে অ্যাপ এখনো আসল ফোনের ক্যামেরা দেখত (lens facing, sensor size, focal length) — ফেক 1080p ভিডিওর সঙ্গে আসল সেন্সরের অমিল নিজেই একটা সিগন্যাল। আর GPS-এ ফাঁক ছিল অন্য দিকে: প্রোফাইল লোকেশন (দেশের রাজধানী বা ম্যাপে বাছা পয়েন্ট) শুধু **ইনস্টলের সময়** প্রয়োগ হতো (`AppsRepository.applyUserDefaultLocation`) — প্রোফাইল পাওয়ার আগে ইনস্টল করা অ্যাপ, বা পরে দেশ বদলানো প্রোফাইল, আসল GPS-ই রিপোর্ট করত, অথচ টাইমজোন/locale/MCC ততক্ষণে নতুন দেশের — IP ≠ GPS ≠ টাইমজোন অমিল। এই প্যাচে দুটোই: (১) characteristics হুক (Camera2 + Camera1 + মাইক), (২) ক্লোন-স্টার্টে প্রোফাইল লোকেশন seed + Diagnostics-এ MATCH/MISMATCH লাইন।

## কী বদলানো হয়েছে
- **ক্যামেরা টেবিল (নতুন):** `Bcore/.../app/VirtualUserSettings.java` — `CAMERA_TABLE`, DEVICE_TABLE-এর ৬ সারির সঙ্গে একই ক্রমে, মডেল-নামে key করা। প্রতি সারিতে শুধু মূল (wide) রিয়ার + একটাই ফ্রন্ট ক্যামেরা — ভিডিও-চ্যাট/ক্যামেরা-ইনফো অ্যাপ এই দুটোই খোলে (id "0" রিয়ার, "1" ফ্রন্ট)। প্রতি সারি ১৭ কলাম: মডেল, রিয়ার MP, রিয়ার aperture, রিয়ার সেন্সর 1/x" (যেমন 1.56 = 1/1.56"), রিয়ার pixel-array (w×h), রিয়ার focal (আসল mm — 35mm-equivalent নয়), রিয়ার OIS, রিয়ার 4K, ফ্রন্ট MP, ফ্রন্ট aperture, ফ্রন্ট সেন্সর 1/x", ফ্রন্ট pixel-array, ফ্রন্ট focal, ফ্রন্ট AF, ফ্রন্ট 4K। **যাচাইকৃত (VERIFIED) বনাম derived-এর হিসাব নিচে, আলাদা টেবিলে।** টেবিলে নেই (গণনা করা হয়, তাই Camera2 আর Camera1 কখনো অমিল হতে পারে না): সেন্সরের mm-সাইজ (diag = 16/x mm, 4:3 → w = diag×0.8, h = diag×0.6) আর view angle (2×atan(size/(2×focal)))। `cameraSpec(rear)` টাইপ-করা `CameraSpec` ফেরত দেয়, `cameraSummary()` Diagnostics-লাইন বানায়। হাতে লেখা মডেল-override টেবিলের কোনো সারির সঙ্গে না মিললে `cameraSpec` null ফেরত দেয় — হুক তখন আসল characteristics পাস করে (অন্য মডেলের ক্যামেরা দেখানো, তৃতীয় মডেলের অমিল, তার চেয়ে সৎ)।
- **Camera2 হুক (নতুন ফাইল):** `Bcore/.../fake/hook/CameraCharacteristicsHook.java` — `install()`। `CameraManager.getCameraCharacteristics()` (afterCall): ফেরত-আসা অবজেক্টের **আসল** lens facing পড়ে (re-entrancy গার্ড-সহ, একই get()-হুক দিয়ে) object → facing ম্যাপে রাখে — facing ক্যামেরা-id থেকে আন্দাজ করা হয় না, আসল ডিভাইস থেকে পড়া হয় (id "0" কোনো অদ্ভুত ফোনে ফ্রন্ট হলেও ঠিক ম্যাপ হবে)। `CameraCharacteristics.get(Key)` (beforeCall): ম্যাপে থাকা অবজেক্টের ১২টি identity কী-তে টেবিলের মান বসায় — `LENS_FACING`, `SENSOR_INFO_PHYSICAL_SIZE` (SizeF, mm), `SENSOR_INFO_PIXEL_ARRAY_SIZE` (Size), `SENSOR_INFO_SENSITIVITY_RANGE` (rear ISO 50–3200, front 50–1600 — derived), `SENSOR_INFO_EXPOSURE_TIME_RANGE` (rear 125000 ns–30 s, front 125000 ns–10 s — derived), `SENSOR_INFO_MAX_FRAME_DURATION` (1 s — derived), `SENSOR_INFO_COLOR_FILTER_ARRANGEMENT` (RGGB = 0), `LENS_INFO_AVAILABLE_FOCAL_LENGTHS`, `LENS_INFO_AVAILABLE_APERTURES`, `LENS_INFO_MINIMUM_FOCUS_DISTANCE` (AF 0.1, fixed-focus 0.0 — derived), `LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION` (OIS থাকলে {0,1}, নইলে {0}; ফ্রন্ট {0}), `FLASH_INFO_AVAILABLE` (রিয়ার true, ফ্রন্ট false)। ম্যাপে নেই এমন অবজেক্ট (logical ক্যামেরার physical id ইত্যাদি) পাস-থ্রু — কখনো ভুল সারি নয়। কেন `get()`-ই হুক, নতুন অবজেক্ট নয়: `CameraCharacteristics` immutable, public কনস্ট্রাক্টর নেই (hidden API) — ভুয়া অবজেক্ট বানানোই যায় না; `get()` পাবলিক (`public T get(Key<T> key)` — developer reference দিয়ে যাচাইকৃত), Pine-হুক করা যায়। Hook audit-এ call time-এ `Pine.CameraManager.getCameraCharacteristics` (PROFILE + "rear/front MP f/x") ও `Pine.CameraCharacteristics.get` (PROFILE + "কী=মান") লাইন।
- **Camera1 হুক (একই নতুন ফাইল):** `Camera.open(int)` / `open()` (afterCall: ক্যামেরা → facing ম্যাপ), `Camera.getParameters()` (afterCall: Parameters → facing ম্যাপ), `Parameters` getter (`getFocalLength`, `getHorizontalViewAngle`, `getVerticalViewAngle` — টেবিলের সেন্সর-সাইজ + focal থেকে গণনা, Camera2-র সঙ্গে একই উৎস; `getPictureSize`, `getSupportedPictureSizes` — ফুল-রেজ + 4032×3024 (যদি ফিট করে) + 1920×1080 + 1280×720 + 640×480; `getSupportedPreviewSizes` — 1920×1080/1280×720/640×480; `getSupportedVideoSizes` — 4K মডেলে 3840×2160-সহ; `getSupportedFlashModes` — রিয়ার ["off","auto","on","red-eye","torch"], ফ্রন্ট null (ফ্ল্যাশ ইউনিট নেই — আসল API-ও null ফেরত দেয়); `get(String)` — "focal-length", "horizontal-view-angle", "vertical-view-angle" কী)। `Camera.Size`-এর public কনস্ট্রাক্টর আছে (`public Size(int w, int h)` — যাচাইকৃত), তাই ভুয়া সাইজ-লিস্ট বানানো যায়। ম্যাপে নেই এমন Parameters পাস-থ্রু।
- **মাইক হুক (নতুন ফাইল):** `Bcore/.../fake/hook/MicrophoneCharacteristicsHook.java` — `install()`। `MicrophoneInfo`-র public কনস্ট্রাক্টর নেই (নেটিভ অডিও সার্ভিস থেকে আসে), তাই `AudioManager.getMicrophones()`-এর **লিস্ট আসলটাই** থাকে — audit-এ সৎভাবে REAL লেখা হয় ("list real; description/address/type/location faked per getter")। ফেক করা getter (সব public, non-abstract — যাচাইকৃত): `getDescription()` → "Built-in Microphone" (রেফারেন্স বলে এটা "alphanumeric code that uniquely identifies the device" — আসল ফোনে builtin মিকের সাধারণ মানটাই বসানো হয়), `getAddress()` → "" (builtin মিকের address খালি), `getType()` → `TYPE_BUILTIN_MIC`, `getLocation()` → `LOCATION_MAINBODY` — চারটেই জেনেরিক (প্রায় সব ফোনে একই), মডেল-নির্দিষ্ট দাবি নেই। `AudioManager.getProperty(PROPERTY_OUTPUT_SAMPLE_RATE)` → "48000" (প্রায় সব Android ডিভাইসে এটাই — জেনেরিক)। Hook audit-এ call time-এ `Pine.MicrophoneInfo.*` (PROFILE) লাইন।
- **ইনস্টল-পয়েন্ট:** `Bcore/.../app/BActivityThread.java` — `handleBindApplication()`-এ `WebViewUserAgentHook.install()`-এর পরেই `CameraCharacteristicsHook.install()` + `MicrophoneCharacteristicsHook.install()`। হুক বসানো হয়, কোনো মান ইনস্টল-সময়ে পড়া হয় না (প্রোফাইল তখনো লোড হয়নি — Patch 25-এর শিক্ষা); সব মান call time-এ `VirtualUserSettings` থেকে আসে। কোনো হুক ব্যর্থ হলে আসল মানই থাকে (fail-open — ভাঙা ক্যামেরা-হুক ক্যামেরা খোলা ভাঙতে পারবে না)।
- **GPS: প্রোফাইল লোকেশন হোল্ডারে + ক্লোন-স্টার্ট seed:** `VirtualUserSettings.java` — `sLocationLatitude/sLocationLongitude` + `clear()`-এ null + `CAPITAL_TABLE` (৩৩ দেশের রাজধানী lat/lon/timezone — প্রোফাইল স্ক্রিনের `countryDefaults` থেকে হুবহু কপি, যাতে Java-দিক আর UI "XX-এর রাজধানী" নিয়ে কখনো অমিল না হয়) + হেল্পার: `effectiveLocationLatitude/Longitude()` (স্টোর করা পয়েন্ট, নইলে প্রোফাইল দেশের রাজধানী, নইলে null), `capitalForCountry()`, `timezoneForCountry()`, `timezoneMatchesCountry()`, `countryForLocation()` (রাজধানী থেকে 0.05°-র মধ্যে হলে সেই দেশ, নইলে null — ম্যাপে বাছা কাস্টম পয়েন্ট), `effectiveLocationCountry()`। `BlackBoxLoader.applyUserProfile` — `settings.locationLatitude/Longitude` হোল্ডারে পৌঁছে দেওয়া হয়; তারপর নতুন `seedProfileLocation(userId)`: effective লোকেশন থাকলে, আর ওই অ্যাপের pattern CLOSE_MODE হলে, আর কোনো স্টোর করা লোকেশন না থাকলে (`getStoredLocation` — নিচে দেখুন), `BLocation` বসিয়ে pattern OWN_MODE করা হয় — **একই** fake-location সার্ভিস দিয়ে, যা `ILocationManagerProxy` আগে থেকেই পড়ে (প্রক্সিতে কোনো বদল নেই — `getLastKnownLocation` / `getCurrentLocation` / `requestLocationUpdates` সবাই এখন প্রোফাইল লোকেশন ফেরত দেয়)। গার্ড (সব load-bearing): লোকেশন নেই → কিছুই নয় (আসল GPS থাকে, আগের আচরণ); pattern CLOSE নয় → ব্যবহারকারীর পছন্দ (OWN/GLOBAL) কখনো ওভাররাইট নয়; স্টোর করা লোকেশন আছে → আর কখনো re-enable নয় — fake location OFF করলে pattern CLOSE হয় কিন্তু স্টোর করা পয়েন্ট থেকে যায়, তাই পরের লঞ্চে seed আবার চালু করে না (ব্যবহারকারীর OFF-সিদ্ধান্ত টিকে থাকে)। রিসাইকেল করা প্রসেসে আবার চলে, কিন্তু গার্ডের জন্য idempotent। ব্যর্থ হলে শুধু লগ — ক্লোন-স্টার্টআপ ভাঙে না।
- **getStoredLocation (AIDL + সার্ভিস + ক্লায়েন্ট):** `Bcore/src/main/aidl/.../IBLocationManagerService.aidl` — নতুন `BLocation getStoredLocation(int userId, String pkg)`; `BLocationManagerService.java` — pattern উপেক্ষা করে স্টোর করা লোকেশন ফেরত দেয় (`getLocation()` CLOSE_MODE-এ null ফেরত দেয়, স্টোর করা থাকলেও — তাই seed-এর "কখনো seed হয়নি" বনাম "seed হয়ে OFF হয়েছে" বোঝার জন্য এই মেথড লাগে); `BLocationManager.java` — ক্লায়েন্ট মেথড।
- **Diagnostics:** `LogsActivity.kt` — হোল্ডারে লোকেশন seed করা হয়; নতুন লাইন `Camera characteristics: <মডেল> — rear … , front … — characteristics faked` (মডেলের ক্যামেরা-সারি না থাকলে "no camera row (unknown model: characteristics pass through real)") ও `GPS consistency: location <lat, lon> (country <…>) | profile <…> | timezone <…> (matches country / DIFFERS) | operator <…> → MATCH / MISMATCH / CUSTOM / NO LOCATION / NO PROFILE COUNTRY`। C Lab ক্যামেরা-লাইনের পুরনো "(characteristics still real …)" বদলে "(content only — characteristics are faked per profile model, Patch 32)" লেখা হয়েছে; "Fake location" লাইনে clone-start seed-এর কথা যোগ হয়েছে।

## ক্যামেরা টেবিল — যাচাইকৃত বনাম derived (প্রতি মডেল)
| মডেল | রিয়ার (VERIFIED) | ফ্রন্ট (VERIFIED) | DERIVED |
|---|---|---|---|
| SM-A546B Galaxy A54 | 50 MP, f/1.8, 1/1.56", 1.0µm, PDAF, OIS, LED flash (Wikipedia) | 32 MP, f/2.2, 1/2.74", 0.8µm (Wikipedia) | pixel 8160×6120 / 6528×4896; focal 5.5 / 3.4 mm; সেন্সর mm 8.21×6.15 / 4.67×3.50 |
| Pixel 7a | 64 MP, f/1.89, 1/1.73", 0.8µm, OIS, LED flash (Google support) | 13 MP, f/2.2, 1.12µm, fixed focus (Google support) | pixel 9248×6936 / 4208×3120; focal 5.6 / 2.7 mm; সেন্সর mm 7.40×5.55 / 4.69×3.52; ফ্রন্ট সেন্সর 1/2.73" (MP×pixel pitch থেকে) |
| Redmi Note 12 | 48 MP, f/1.8, LED flash (mi.com) | 13 MP, f/2.45, 1/3.0" (Beebom/mi.com) | pixel 8000×6000 / 4208×3120; focal 4.8 / 3.2 mm; সেন্সর mm 6.40×4.80 / 4.27×3.20; রিয়ার সেন্সর 1/2.0" (GSMArena-ধাঁচের তালিকা) |
| SM-S911B Galaxy S23 | 50 MP, f/1.8, 1/1.56", 1.0µm, PDAF, OIS, LED flash; মূল রেজল্যুশন 8160×6120 (PhoneArena/PhoneMore) | 12 MP, f/2.2, 4000×3000, front flash নেই (PhoneMore) | pixel 8160×6120 / 4000×3000; focal 5.7 / 3.4 mm; সেন্সর mm 8.21×6.15 / 4.48×3.36; ফ্রন্ট সেন্সর 1/2.86" (MP×pixel pitch থেকে) |
| V2310 vivo V29 | 50 MP, f/1.88, 1/1.56", 1.0µm, PDAF, OIS, Ring-LED flash (vivo.com) | 50 MP, f/2.0, 22mm, 1/2.76", 0.64µm, AF (vivo.com) | pixel 8160×6120 / 8160×6120; focal 5.5 / 2.9 mm; সেন্সর mm 8.21×6.15 / 4.64×3.48 |
| CPH2487 OPPO Reno10 | 64 MP, f/1.7, 25mm, 1/2", 0.7µm, PDAF, LED flash (GSMArena/OPPO) | 32 MP, f/2.4, 22mm, 1/2.74", 0.8µm, AF (GSMArena) | pixel 9248×6936 / 6528×4896; focal 4.6 / 3.0 mm; সেন্সর mm 6.40×4.80 / 4.67×3.50 |
| সব মডেল | রিয়ার LED flash true, ফ্রন্ট LED flash false (কোনো মডেলেই ফ্রন্ট LED নেই — Redmi/Reno10-এর "screen flash" ফ্ল্যাশ ইউনিট নয়) | — | ISO rear 50–3200 / front 50–1600; exposure rear 30 s / front 10 s; max frame 1 s; min-focus AF 0.1 / fixed 0.0; colour filter RGGB (0) |

Derived-সূত্র (কোডের কমেন্টেও লেখা): সেন্সর mm — diag = 16 / (1/x" ভাজক) mm, 4:3 → w = diag×0.8, h = diag×0.6 (pixel-pitch দিয়ে ক্রস-চেক করলে ~10%-এর মধ্যে মেলে — যেমন A54 রিয়ার 8160×1.0µm = 8.16 mm বনাম 8.21 mm)। Focal — f_আসল = f_equiv × sensorDiag / 43.27 (যেখানে f_equiv স্পেস-শিটের 35mm-equivalent, যেমন A54 23mm → 5.5mm; ফ্রন্টে equiv না থাকলে FoV থেকে: f = (diag/2)/tan(FoV/2))। Pixel-array — 4:3 পূর্ণ-রেজল্যুশন (50 MP → 8160×6120, 64 MP → 9248×6936, 48 MP → 8000×6000, 32 MP → 6528×4896, 13 MP → 4208×3120, 12 MP → 4000×3000)। **Derived মান কখনো আসল স্পেস হিসেবে দেখানো হয়নি — CHANGES-এ আর কোডে DERIVED লেবেল আছে।**

## সৎ সীমা
- এখানে কম্পাইল হয়নি, ফোনেও টেস্ট হয়নি — GitHub Actions-ই কম্পাইল চেক।
- **ফোন-প্রমাণ বাকি (টেস্ট তালিকা নিচে):** characteristics হুক আর GPS seed শুধু ফোন-রানেই প্রমাণ হবে — ক্যামেরা-ইনফো অ্যাপে প্রোফাইল মডেলের ক্যামেরা, আর ম্যাপ/লোকেশন অ্যাপে প্রোফাইল দেশের কোঅর্ডিনেট।
- **Derived মান ±10% সহনশীলতায়:** সেন্সর-mm আর focal আসল পরিমাপ নয় — সূত্রে বের করা। কোনো অ্যাপ আসল ডিভাইসের সঠিক মানের সঙ্গে মিলিয়ে দেখলে (যেমন OEM-এর রিপোর্ট করা 8.19 বনাম আমাদের 8.21) ছোট অমিল থাকতে পারে — তবে একই টেবিল থেকে Camera2/Camera1/Diagnostics তিন জায়গায় একই মান আসে, তাই নিজেদের মধ্যে অমিল নেই।
- **প্রোফাইলে লোকেশন না থাকলে আসল GPS-ই থাকে:** দেশ নেই + স্টোর করা পয়েন্ট নেই → seed কিছু করে না (ইচ্ছা করে — ভুয়া লোকেশন বানিয়ে বসানো হয়নি)। per-app fake location (ম্যানুয়াল) আগের মতোই চলে।
- **প্রক্সি-দেশ ≠ প্রোফাইল-দেশ হলে IP-দেশ এখনো অমিল থাকতে পারে:** GPS/টাইমজোন/locale/MCC এখন এক দেশের, কিন্তু প্রক্সি-দেশ ব্যবহারকারীর হাতে লেখা (Patch 31-এ জোর করা হয়নি) — প্রক্সি অন্য দেশের হলে IP-দেশ GPS-দেশের সঙ্গে মিলবে না। Diagnostics-এ প্রক্সি-দেশ আলাদা লাইনে দেখা যায়।
- **দুই ক্লোন এক প্রসেস শেয়ার করলে এক ক্যামেরা-ম্যাপ:** হুক per-process — আলাদা `:pN` প্রসেসের ক্লোন আলাদা প্রোফাইল পায়; একই প্রসেসের দুই ক্লোন পায় না (প্রক্সির মতোই সীমা)।
- C Lab কনটেন্ট (Patch 30) ছোঁয়া হয়নি; PRNU / মাইক frequency-response / behavioural স্ট্রিম — অসম্ভবের তালিকায় (NOT_DONE.md দেখুন)।

## Patch 32 টেস্ট করার তালিকা (ফোনে)
1. ক্লোনে ক্যামেরা-ইনফো অ্যাপ (যেমন Camera2 Probe বা সমতুল্য) খুলুন — রিয়ার ক্যামেরায় প্রোফাইল মডেলের MP/sensor/focal/flash (যেমন SM-A546B ইউজারে 50 MP, 1/1.56", f/1.8, flash true) আর ফ্রন্টে ওই মডেলের ফ্রন্ট (32 MP, f/2.2, flash false) দেখাতে হবে; আসল ফোনের (iQOO) ক্যামেরা দেখালে হুক চলেনি।
2. Hook audit-এ `Pine.CameraManager.getCameraCharacteristics` PROFILE + `Pine.CameraCharacteristics.get` PROFILE লাইন দেখুন (ক্যামেরা খোলার পর)। মডেল-override হাতে লিখে টেবিলের বাইরের মডেল বসালে REAL লাইন আসার কথা (pass-through)।
3. Meto-জাতীয় ভিডিও-কল অ্যাপে ক্যামেরা খুলুন — ভিডিও চালু হতে হবে (হুক ক্যামেরা ভাঙেনি) আর Diagnostics-এ Camera characteristics লাইন প্রোফাইল মডেলের সঙ্গে মিলতে হবে।
4. প্রোফাইলে দেশ বসিয়ে (যেমন ES) আগে ইনস্টল করা ক্লোনে ম্যাপ/লোকেশন অ্যাপ খুলুন — মাদ্রিদের কোঅর্ডিনেট (40.4168, -3.7038) দেখাতে হবে, আসল GPS নয়; Diagnostics-এ `GPS consistency: … → MATCH`।
5. প্রোফাইলে দেশ বদলে (ES → IT) একই ক্লোন আবার চালান — লোকেশন রোমে (41.9028, 12.4964) বদলাতে হবে (seed প্রতি লঞ্চে চলে); Diagnostics MATCH থাকতে হবে।
6. Fake Manager থেকে একটা ক্লোনের fake location OFF করে আবার চালান — OFF-ই থাকতে হবে (আসল GPS বা আগের fake — seed আবার চালু করবে না); Diagnostics-এ ওই অ্যাপের কথা আলাদা করে নেই (per-app সেটিং), কিন্তু লোকেশন অ্যাপে আসল GPS ফিরলে প্রমাণ।
7. ম্যাপে হাতে পয়েন্ট বেছে প্রোফাইল সেভ করুন — Diagnostics-এ `GPS consistency: … → CUSTOM` আসতে হবে (MISMATCH নয়)।
8. মাইক-ইনফো অ্যাপে (getMicrophones ব্যবহার করে এমন) description "Built-in Microphone" দেখুন; Hook audit-এ `Pine.MicrophoneInfo.getDescription` PROFILE লাইন।
9. হাতে লেখা মডেল-override (টেবিলের বাইরে) বসিয়ে ক্যামেরা-ইনফো অ্যাপ খুলুন — characteristics আসল ফোনের দেখাবে (pass-through, REAL লাইন) — এটা ডিজাইন, বাগ নয়।

## Patch 31 — Per-clone প্রক্সি: HttpURLConnection + OkHttp + WebView (2026-12-03)

## কেন
ফিঙ্গারপ্রিন্ট-ফেকিং গবেষণার গ্রুপ ৭ (নেটওয়ার্ক) দেখিয়েছে, সার্ভার যা দেখে তার অনেকটাই অ্যাপ প্রসেসের বাইরে তৈরি হয় — পাবলিক IP, TLS JA4, TCP ফিল্ড। per-clone IP-র একমাত্র প্রমাণিত root-free পথ হলো per-process/per-stack প্রক্সি: ক্লোন আলাদা `:p0`–`:p49` প্রসেসে চলে, তাই এক প্রসেসের প্রক্সি কার্যত per-user। এতদিন প্রোফাইলে শুধু `proxyHost`/`proxyPort` ছিল, আর সেটা শুধু JVM সিস্টেম প্রপার্টি (`http.proxyHost`) হিসেবে বসত — WebView সেটা পড়ে না, SOCKS-এর কথা নেই, অথেনটিকেশনের কথা নেই। এই প্যাচে ৬ ফিল্ডের সম্পূর্ণ প্রক্সি প্রোফাইল + তিন স্ট্যাকে রাউটিং: HttpURLConnection, OkHttp (ডিফল্ট ক্লায়েন্ট), WebView।

## কী বদলানো হয়েছে
- **প্রোফাইল ফিল্ড (৬টি):** `proxy_host, proxy_port, proxy_user, proxy_pass, proxy_type (HTTP/SOCKS), proxy_country`। নতুন ৪টি — `proxy_user` (ইউজারনেম), `proxy_pass` (পাসওয়ার্ড), `proxy_type` (HTTP/SOCKS স্পিনার), `proxy_country` (২ অক্ষরের দেশ-কোড)। কোনো Generate বোতাম নেই — প্রক্সির মান ব্যবহারকারীর নিজের সার্ভারের, কখনো derive/generate করা হয় না। খালি host = প্রক্সি নেই (আগের আচরণ, অপরিবর্তিত)।
- **ইঞ্জিন-দিকের হোল্ডার:** `Bcore/.../app/VirtualUserSettings.java` — ৬ ফিল্ড + getter/setter + `clear()`-এ null করা + হেল্পার: `hasProxy()` (host খালি নয়), `effectiveProxyPort()` (স্টোর করা পোর্ট, নইলে 8080), `effectiveProxyType()` ("SOCKS"/"SOCKS5" → "SOCKS", বাকি সব → "HTTP"), `proxyTypeIsSocks()`, `hasProxyCredentials()` (ইউজার + পাসওয়ার্ড দুটোই থাকলে), `effectiveProxy()` (`java.net.Proxy` — HTTP → `Proxy.Type.HTTP`, SOCKS → `Proxy.Type.SOCKS`), `effectiveProxyCountry()`, `isValidProxyCountry()` (ঠিক ২ অক্ষর), `proxySummary()` — Diagnostics/HookAudit-এর জন্য একমাত্র নিরাপদ স্ট্রিং: `"host:port (TYPE)"`, কখনো ক্রেডেনশিয়াল নয়।
- **Per-process ProxySelector + Authenticator (নতুন ফাইল):** `Bcore/.../fake/hook/ProxyHook.java` — `install()` / `clear()`। `CloneProxySelector`: প্রক্সি নেই → সব DIRECT; প্রক্সির নিজের host → DIRECT (লুপ এড়াতে); http/https → ব্যবহারকারীর প্রক্সি; অন্য স্কিম → DIRECT; ব্যর্থ হলে DIRECT (fail-open, রিকোয়েস্ট ভাঙে না)। `CloneAuthenticator`: শুধু `RequestorType.PROXY` + হুবহু প্রক্সি host/port মিললে ক্রেডেনশিয়াল দেয় — কোনো ওয়েবসাইটের 401-এ প্রক্সি পাসওয়ার্ড যায় না। দুটোই ক্লোন প্রসেসে বসে (`BlackBoxLoader.applyUserProfile` থেকে, অ্যাপ তৈরির আগে) — হোস্ট অ্যাপের নিজের কানেকশন ছোঁয়া হয় না; রিসাইকেল করা প্রসেসে no-proxy ইউজার DIRECT পায়, আগের ইউজারের প্রক্সি নয়। Hook audit-এ প্রথম `select()` / প্রথম auth-চ্যালেঞ্জ call time-এ রেকর্ড হয় (`Proxy.Selector` / `Proxy.Auth`, PROFILE + `proxySummary()` — Patch 25-এর শিক্ষা: install-সময়ে নয়, আসল কলের সময়)। `jdk.http.auth.tunneling.disabledSchemes=""` শুধু প্রক্সি+ক্রেডেনশিয়াল থাকলে বসানো হয় (JDK ডিফল্টে HTTPS CONNECT-এ Basic বন্ধ রাখে; Android-এর স্ট্যাক এটা মানে কি না UNVERIFIED — যেখানে মানে না সেখানে no-op, যেখানে মানে সেখানে দরকার; শুধু এই ক্লোন প্রসেসে)।
- **OkHttp — সরাসরি Pine হুক নয়, ProxySelector দিয়ে কভার:** যাচাই করা হয়েছে (OkHttpClient.Builder javadoc + সোর্স): explicit `proxy()` না থাকলে OkHttp ডিফল্টে `ProxySelector.getDefault()` ব্যবহার করে (`proxySelector = ProxySelector.getDefault()`; `proxyAuthenticator` ডিফল্ট `Authenticator.NONE`)। তাই per-process সিলেক্টর ডিফল্ট OkHttp ক্লায়েন্ট + HttpURLConnection দুটোকেই রাউট করে — app-dex ক্লাসে Pine হুক ছাড়াই। কিন্তু OkHttp-র HTTP-প্রক্সি auth এই Authenticator দেখে না (ডিফল্ট NONE) — সেটা NOT_DONE-এ (নিচে দেখুন)। SOCKS auth OkHttp JDK-কে দেয়, তাই SOCKS-এ Authenticator কাজ করে।
- **WebView ProxyController (reflection-only, Patch 29-এর মতো):** `Bcore/.../fake/hook/WebViewUserAgentHook.java` — নতুন `applyProxyOverride()` (প্রতি WebView তৈরিতে ডাকা হয়, কিন্তু প্রসেসে একবারই প্রয়োগ হয় — ProxyController প্রসেস-ওয়াইড)। চেইন (সব স্ট্রিং-নাম, `androidx.webkit` ডিপেন্ডেন্সি ছাড়া): `WebView.getWebViewClassLoader()` → `SupportLibReflectionUtil.createWebViewProviderFactory()` → `WebViewProviderFactoryBoundaryInterface.getProxyController()` → `ProxyControllerBoundaryInterface.setProxyOverride(String[][], String[], Runnable, Executor)` / `clearProxyOverride(Runnable, Executor)`। ফিচার গেট `PROXY_OVERRIDE`। রুল: HTTP → `{"http","http://host:port"}` + `{"https","http://host:port"}`; SOCKS → একই দুই ফিল্টারে `"socks://host:port"`; bypass খালি। প্রক্সি নেই → `clearProxyOverride` (রিসাইকেল করা প্রসেসে আগের ইউজারের override থাকে না)। Hook audit-এ call time-এ `WebView.ProxyOverride` (PROFILE / EMPTY / ERROR — ক্রেডেনশিয়াল ছাড়া)। রুলের `{schemeFilter, url}` জোড়ার ক্রম webkit-এর `ProxyControllerImpl` কোড-পাঠ থেকে নেওয়া — ফোন-প্রমাণ হয়নি (boundary-তে রুল ফেরত-পড়ার getter নেই; ফোনের egress-IP টেস্টই প্রমাণ)।
- **সিস্টেম প্রপার্টি (belt-and-braces):** `BlackBoxLoader.applyUserProfile` — ৬ ফিল্ড হোল্ডারে পৌঁছে দেওয়া হয়, তারপর `ProxyHook.install()`; HTTP টাইপে `http/https.proxyHost/Port`, SOCKS টাইপে `socksProxyHost/Port` বসে (কখনো দুটো একসঙ্গে নয়), প্রক্সি না থাকলে চারটেই clear হয়।
- **প্রোফাইল স্টোর + UI:** `VirtualProfileStore.kt` — Settings-এ ৪ ফিল্ড + `user_<id>_proxy_user/pass/type/country` কীতে persist (পাসওয়ার্ড trim করা হয় না — স্পেস থাকতে পারে; বাকিগুলো blank হলে কী মোছা হয়)। `UserProfileActivity.kt` + `activity_user_profile.xml` + `strings.xml` — ইউজারনেম/পাসওয়ার্ড EditText (পাসওয়ার্ড `textPassword`), টাইপ স্পিনার (HTTP/SOCKS), দেশ EditText (২ অক্ষর)। দেশ বদলালে প্রক্সি-দেশ খালি থাকলে প্রোফাইলের দেশ সাজেশন হিসেবে বসে — হাতে লেখা মান কখনো মোছা হয় না। ভ্যালিডেশন: host ছাড়া ইউজার/পাসওয়ার্ড নয়, ইউজার ছাড়া পাসওয়ার্ড নয়, দেশ থাকলে ঠিক ২ অক্ষর। `fillEmptyIdentityFields` প্রক্সি ফিল্ড ছোঁয় না (Generate নেই)। পুরনো proxy hint আপডেট করা হয়েছে (আগে লেখা ছিল WebView প্রক্সি পড়ে না — এখন পড়ে)।
- **Diagnostics:** `LogsActivity.kt` — Identity-তে `Proxy: host:port (TYPE, দেশ)` বা `(none)` — ইউজারনেম/পাসওয়ার্ড কোথাও ছাপা হয় না; সঙ্গে এক লাইন কভারেজ-নোট (কোন স্ট্যাক কভার, কোনটা নয়)। `AppsRepository.kt` — প্রোফাইল মুছলে ৪ নতুন ফিল্ডও null হয়।

## সৎ সীমা
- এখানে কম্পাইল হয়নি, ফোনেও টেস্ট হয়নি — GitHub Actions-ই কম্পাইল চেক।
- **ফোন-প্রমাণ বাকি (টেস্ট তালিকা নিচে):** প্রক্সি রাউটিং শুধু ফোন-রানেই প্রমাণ হবে — প্রক্সি-সেট করা ক্লোনে প্রক্সির egress IP, প্রক্সি-ছাড়া ইউজারে আসল IP; WebView-র egress IP; SOCKS + HTTP auth; `PROXY_OVERRIDE` ফিচার টেস্ট ফোনের System WebView-এ আছে কি না; `{schemeFilter, url}` ক্রম; `jdk.http.auth.tunneling.disabledSchemes` Android-এ মানে কি না।
- **দুই ক্লোন এক প্রসেস শেয়ার করলে এক প্রক্সি:** গবেষণার সীমা — Selector/Authenticator per-process, per-user নয়। আলাদা `:pN` প্রসেসের ক্লোন আলাদা প্রক্সি পায়; একই প্রসেসের দুই ক্লোন পায় না।
- **প্রক্সি না থাকলে পাবলিক IP এখনো আসলটাই:** প্রক্সি/VPN ছাড়া IP বদলানো যায় না — এই প্যাচে কোনো ভান নেই।
- **JA4 ছোঁয়া হয়নি:** আসল OkHttp JA4 রাখাই সঠিক (গবেষণা স্পষ্ট — একই OkHttp = একই JA4)।
- **VpnService + tun2socks বানানো হয়নি — শুধু মূল্যায়ন (NOT_DONE.md দেখুন)।**

## Patch 31 টেস্ট করার তালিকা (ফোনে)
1. ইউজার ১-এ HTTP প্রক্সি (host+port, auth ছাড়া) বসিয়ে ক্লোনে `https://ifconfig.me` বা সমতুল্য খুলুন — egress IP প্রক্সির IP হতে হবে; ইউজার ২-এ (প্রক্সি নেই) একই পেজে আসল IP হতে হবে। দুই ইউজারের IP আলাদা হলেই per-clone রাউটিং প্রমাণ।
2. Diagnostics Identity-তে `Proxy: host:port (HTTP, দেশ)` লাইন + Hook audit-এ `Proxy.Selector` PROFILE লাইন দেখুন (প্রথম রিকোয়েস্টের পর)।
3. HTTP প্রক্সিতে ইউজার/পাসওয়ার্ড বসিয়ে HttpURLConnection-ভিত্তিক অ্যাপে https খুলুন — 407 ছাড়া চলতে হবে (`Proxy.Auth` PROFILE লাইন আসবে)। OkHttp-ভিত্তিক অ্যাপে একই প্রক্সি 407 দিলে সেটা জানা সীমা (NOT_DONE)।
4. SOCKS5 প্রক্সি (auth-সহ) বসিয়ে ক্লোন চালান — HttpURLConnection + OkHttp দুটোতেই চলতে হবে।
5. WebView-ওয়ালা অ্যাপে (বা ক্লোনের WebView-এ) পেজ খুলুন — egress IP প্রক্সির হতে হবে; `WebView.ProxyOverride` PROFILE লাইন দেখুন। WebView + auth-প্রক্সি 407 দিলে সেটা জানা সীমা।
6. প্রক্সি-ওয়ালা ইউজারের পর একই প্রসেস-স্লটে no-proxy ইউজারের ক্লোন চালান — আগের প্রক্সি লেগে থাকলে চলবে না (DIRECT হতে হবে)।
7. Cronet-ভিত্তিক অ্যাপ (যেমন Chrome-ভিত্তিক নেটওয়ার্ক) প্রক্সি ছাড়া সরাসরি যাবে — এটা জানা সীমা, বাগ নয়।

## Patch 30 — Per-clone Xposed scope + C Lab (xCam ফোর্কের CloneLab-দিক) (2026-12-03)

## কেন
ফিঙ্গারপ্রিন্ট-ফেকিং গবেষণার গ্রুপ ১১ (xCam / C Lab) দেখিয়েছে, CloneLab-এ Xposed মডিউল শুধু গ্লোবাল on/off — per-clone scope বলে কিছু নেই: একটা মডিউল চালু হলে সব ইউজারের সব ক্লোনে লোড হয়। আর ক্যামেরা/মিকের **কনটেন্ট** ফেক করার কোনো পথই ছিল না — xCam-জাতীয় মডিউল ছাড়া সেটা হয় না। এই প্যাচে তিনটি জিনিস: (১) প্রতি ইউজার + প্রতি ক্লোনে Xposed scope (লোডের সময়েই ফিল্টার — মডিউল ক্লাসই লোড হয় না), (২) প্রোফাইল UI-তে "Camera & Mic (C Lab)" সেকশন (ক্যামেরা/মিক সোর্স বাছাই + কোন ক্লোনে C Lab চলবে), (৩) ফোর্কের সেটিংস-পরিবহন — CloneLab-দিকের অর্ধেক (VirtualUserSettings ফিল্ড + হোস্ট-ডিরেক্টরিতে মিডিয়া কপি + remote prefs লেখা)। C Lab ফোর্ক APK নিজে এই প্যাচে **নেই** — কেন নেই, নিচে আর NOT_DONE.md-এ সৎভাবে লেখা আছে।

## কী বদলানো হয়েছে
- **Scope ডেটা মডেল:** `Bcore/src/main/java/top/niunaijun/blackbox/entity/pm/XposedConfig.java` — নতুন `scopeState: Map<userId, Map<modulePkg, Set<clonePkg>>>`। null সেট = সব ক্লোন, খালি সেট = কোনো ক্লোন নয়, এন্ট্রি না থাকা = "কখনো scope করা হয়নি"। Parcel read/write-এ নতুন ম্যাপ যোগ করা হয়েছে; পুরনো পার্সেল (Patch 30-এর আগের) পড়লে scope অংশ অনুপস্থিত থাকে — readInt পেছনে 0 ফেরে, লুপ চলে না, আর try/catch গার্ড আছে যাতে ছেঁড়া লেখা moduleState-কে না মারে। নতুন ধ্রুবক `CLAB_PACKAGE = "com.hazbu.xcam"`।
- **Scope সার্ভিস API:** `Bcore/src/main/aidl/.../IBXposedManagerService.aidl` + `BXposedManagerService.java` + `BXposedManager.java` (ক্লায়েন্ট) — নতুন ৪ মেথড: `isModuleScoped(modulePkg, userId, clonePkg)`, `isModuleScopedForUser(modulePkg, userId)`, `setModuleScope(...)`, `setModuleScopeAllClones(...)`। নিয়ম: এন্ট্রি না থাকলে সাধারণ মডিউল সব ক্লোনে চলে (আগের আচরণ), কিন্তু **C Lab ডিফল্ট-deny** — scope না করা পর্যন্ত কোনো ক্লোনেই লোড হয় না (নতুন ইনস্টল হঠাৎ সব ক্লোনে ক্যামেরা ফেক করতে পারবে না)। প্রথম scope-কলে বর্তমান কার্যকর অবস্থা materialise হয় (সাধারণ মডিউলে ইনস্টল করা সব ক্লোন, C Lab-এ খালি সেট), তারপর একটা ক্লোন যোগ/বাদ হয় — তাই একটা ক্লোন বন্ধ করলে মডিউল হঠাৎ শুধু একটা ক্লোনে সীমাবদ্ধ হয় না। explicit all-clones এন্ট্রি সরু করার সময়ও সব ইনস্টল করা ক্লোন থেকে শুরু হয় (C Lab-সহ)। ইনস্টল-তালিকা পড়া না গেলে fail-closed (খালি সেট)। `setModuleScope` শুধু ওই ক্লোনের প্রসেস মারে (`killPackageAsUser`), `setModuleScopeAllClones` সব প্রসেস মারে। মডিউল আনইনস্টল হলে তার সব scope এন্ট্রি মোছা হয় — পুনরায় ইনস্টলে পুরনো scope ফিরে আসে না (C Lab আবার default-deny থেকে শুরু করে)।
- **লোড-সময় ফিল্টার:** `Bcore/src/main/java/top/niunaijun/blackbox/app/BActivityThread.java` (`loadXposed()`) — `enable` চেকের পরেই এক লাইন: scope না থাকলে `continue` — মডিউল ক্লাস লোডই হয় না, শুধু হুক বসানো বন্ধ নয়। Skip হলে Hook audit-এ `Xposed.Scope.skip` লাইন লেখা হয় (`BY_DESIGN`, মডিউল প্যাকেজ + userId + ক্লোন প্যাকেজ) — call time-এ, install-এ নয়।
- **C Lab সেটিংস (ইঞ্জিন-দিক):** `Bcore/src/main/java/top/niunaijun/blackbox/app/VirtualUserSettings.java` — ৮ নতুন ফিল্ড + getter/setter + `clear()`-এ null করা: `cameraEnabled` (ডিফল্ট বন্ধ — হঠাৎ করে ফেক নয়), `cameraSourceType` ("video"/"image"/"off", ডিফল্ট video), `cameraMediaPath` (হোস্ট-পাথ, SAF URI নয়), `cameraRotation` (0/90/180/270, ডিফল্ট 0), `cameraMirror` (ডিফল্ট চালু — সেলফি প্রিভিউ মিররই স্বাভাবিক), `micSource` ("mic"/"file", ডিফল্ট আসল মাইক), `micAudioPath`, `micLoop` (ডিফল্ট চালু)। `effectiveCameraSourceType()` / `effectiveCameraRotation()` / `isCameraMirror()` / `effectiveMicSource()` / `isMicLoop()` — null হলে ডকুমেন্টেড ডিফল্ট।
- **প্রোফাইল স্টোর + লোডার:** `app/src/main/java/com/clonelab/app/data/profile/VirtualProfileStore.kt` — Settings-এ ৮ ফিল্ড + `user_<id>_clab_*` কীতে persist (null = কী মোছা, ডিফল্ট প্রযোজ্য)। `app/src/main/java/com/clonelab/app/view/main/BlackBoxLoader.kt` (`applyUserProfile`) — ৮ ফিল্ড VirtualUserSettings-এ পৌঁছে দেওয়া হয়; না দিলে সেভ করা ক্যামেরা-পছন্দ ক্লোন প্রসেসে পৌঁছাতই না।
- **মিডিয়া কপি + remote prefs (নতুন ফাইল):** `app/src/main/java/com/clonelab/app/data/profile/CLabSettingsWriter.kt` — বাছা ফাইল হোস্টের `xposed_remote/com.hazbu.xcam/` ডিরেক্টরিতে কপি করে (`user_<id>_camera_media.<ext>` / `user_<id>_mic_audio.<ext>` — ফ্ল্যাট নাম, কারণ `openRemoteFile` নামে "/" নিষেধ করে; এক্সটেনশন রাখা হয়, কারণ xCam পাথ `.mp4` দিয়ে শেষ কি না দেখে ভিডিও-ছবি ঠিক করে)। সেভের সময় ফোর্কের fallback-পড়া remote prefs ফাইলে (`xposed_remote_com.hazbu.xcam_user_<id>`) xCam-এর নিজের কীগুলো লেখা হয় (`media_path` / `is_enabled` / `is_mirrored` / `rotation_angle`) — ক্লোন লঞ্চের **আগে**, কারণ ফোর্ক প্রথম Context-attach-এ সেটিংস পড়ে। সব best-effort — কপি/লেখা ব্যর্থ হলে সেভ আটকায় না (শুধু content:// কপি ব্যর্থ হলে সেভ বাতিল হয়, নইলে মরা URI সেভ হয়ে ভুয়া ভান করত)।
- **প্রোফাইল UI:** `app/src/main/java/com/clonelab/app/view/profile/UserProfileActivity.kt` — নতুন `addPatch30CLabFields()` (Patch 22/24-এর মতো প্রোগ্রাম্যাটিক সেকশন)। দৃশ্যমানতার নিয়ম (গবেষণা §d): (i) গ্লোবাল Xposed চালু + (ii) C Lab মডিউল ইনস্টল ও enable — না হলে সেকশনের বদলে এক লাইন হিন্ট + "Open Xposed page" বোতাম (XpActivity খোলে)। দুটো মিললে প্রতি ক্লোনে একটি করে CheckBox (এই ইউজারে ইনস্টল করা ক্লোনের তালিকা) — টগল করলেই `setModuleScope` লেখে। (iii) ক্যামেরা/মিক ফিল্ডগুলো (ক্যামেরা চালু Switch, সোর্স Spinner, মিডিয়া ফাইল EditText + Pick বোতাম, রোটেশন Spinner, মিরর Switch, মিক সোর্স Spinner, অডিও ফাইল EditText + Pick বোতাম, লুপ Switch, মিক-ভাষা সাজেশন) দেখায় **শুধু তখনই** যখন অন্তত একটা ক্লোনে scope চালু — নইলে শুধু scope সুইচগুলো দেখায়, যাতে scope চালু করা যায়। দেশ কখনো মিডিয়া ফাইল বাছে না (ভিডিও ফাইলের দেশ হয় না) — শুধু মিক-অডিওর ভাষা-সাজেশন প্রোফাইলের ভাষা অনুসরণ করে (দেশ বদলালে শুধু ওই সাজেশন আপডেট হয়)। সেকশন না বানানো হলে `saveAndFinish` সংরক্ষিত C Lab মান অপরিবর্তিত রাখে (মুছে ফেলে না); Reset বোতাম C Lab ফিল্ডগুলো ডিফল্টে ফেরায়, কিন্তু scope CheckBox ছোঁয় না (scope প্রোফাইলে নয়, Xposed কনফিগে থাকে)।
- **Diagnostics:** `app/src/main/java/com/clonelab/app/view/setting/LogsActivity.kt` — Identity-তে প্রতি ইউজারে তিন লাইন: `C Lab: Xposed on/off, module enabled/disabled, scoped clones: …` (স্কোপ লাইভ পড়া হয়), `C Lab camera: on/off, source …, media …, rotation …, mirror … (characteristics still real — C Lab fakes content, not identity)`, `C Lab mic: source …, audio …, loop …`। হেডার লাইন আপডেট করা হয়েছে (ক্যামেরা/মিক কনটেন্ট শুধু C Lab scope+চালু থাকলে ফেক হয়)।
- **টেস্ট মডিউল (আলাদা ডেলিভারি):** `clonelab-test-module.zip` — ন্যূনতম LibXposed টেস্ট মডিউল (শুধু Java, AGP 4.0.1 / Gradle 6.7.1 / JDK 11, Kotlin নেই)। কিছুই হুক করে না; `onModuleLoaded` / `onPackageLoaded` / `onPackageReady`-তে `CloneLabTest` ট্যাগে logcat-লাইন লেখে। LibXposed API সোর্স `libxposed-api/`-তে ভেন্ডর করা (CloneLab-এর Bcore থেকে নেওয়া LSPosed API, Apache-2.0) — Maven লাগে না, অফলাইনে বিল্ড হয়। সঙ্গে `README_BN.md`-এ সঠিক ফোন-টেস্ট ধাপ।
- **xCam যাচাই (সোর্স পড়ে, 2026-12-03):** আপস্ট্রিম `hazbu/xCam` (GitHub API দিয়ে যাচাই — public, GPL-3.0, 59 স্টার, 18 ফোর্ক, কমিট `c0a8b1d`, main branch) — প্যাকেজ `com.hazbu.xcam`, এন্ট্রি `com.hazbu.xcam.xposed.XCamModule : XposedModule()`, `module.prop`-এ `minApiVersion=101` (CloneLab-এর `LIB_API = 102` — গেট পাস করবে), `applicationId com.hazbu.xcam`, minSdk 28 / targetSdk 36 / compileSdk 37, AGP 9.3.1 (CloneLab-এর টুলচেইন নয়)। সেটিংস-পরিবহন **যাচাই হয়েছে**: `SettingsManager.refreshSettings()` `content://com.hazbu.xcam.provider` (SettingsProvider) query করে — ম্যানেজার অ্যাপের `xcam_prefs` SharedPreferences থেকে `media_path` / `is_enabled` / `is_mirrored` / `rotation_angle` পড়ে, আর `openFile` ম্যানেজার অ্যাপের filesDir থেকে ফাইল দেয়। ক্লোন প্রসেসে ম্যানেজার অ্যাপ চলে না বলে এই পথ CloneLab-এ মৃত — ফোর্কে `VirtualUserSettings` থেকে পড়া অ্যাডাপ্টার বাধ্যতামূলক (রেসিপি দেখুন `c-lab-fork-recipe.md`)। `path.lowercase()` ৫ জায়গায় আছে — Kotlin 1.5+ প্রমাণ, CloneLab-এর Kotlin 1.4.31 বিল্ডে ভেন্ডর করা যাবে না।

## সৎ সীমা
- এখানে কম্পাইল হয়নি, ফোনেও টেস্ট হয়নি — GitHub Actions-ই কম্পাইল চেক।
- **Slog প্রমাণ হয়নি:** টেস্ট মডিউল ফোনে না চালানো পর্যন্ত মডিউল আদৌ ক্লোন প্রসেসে লোড হয় কি না — অপ্রমাণিত। scope ডিজাইনও তাই ফোন-প্রমাণ ছাড়া দাবি নয় (NOT_DONE.md দেখুন)।
- **C Lab ফোর্ক APK এই রাউন্ডে নেই** — শুধু CloneLab-দিক + টেস্ট মডিউল + ফোর্ক রেসিপি ডেলিভারি হয়েছে। কারণ NOT_DONE.md-এ।
- Scope পুরনো পার্সেলের সঙ্গে সামঞ্জস্য কোড-পাঠে যাচাই করা হয়েছে, ফোনে পুরনো কনফিগ (Patch 29-এর `xpModuleConf`) নিয়ে আপগ্রেড পরীক্ষা হয়নি — প্রথম লঞ্চে scope খালি থাকার কথা (সব মডিউল আগের মতো চলবে, C Lab ছাড়া)।
- মিডিয়া কপি UI থ্রেডে হয় — বড় ভিডিও ফাইল বাছলে পিকার/সেভে একটু দেরি হতে পারে; ব্যাকগ্রাউন্ড কপি এই প্যাচে করা হয়নি।

## Patch 30 টেস্ট করার তালিকা (ফোনে)
1. GitHub Actions-এ বিল্ড সবুজ হলে ইনস্টল করুন — পুরনো Xposed সেটিং (গ্লোবাল enable + মডিউল on/off) আগের মতো আছে কি না দেখুন (পুরনো পার্সেল মাইগ্রেশন)।
2. টেস্ট মডিউল বিল্ড করে APK ইনস্টল করুন (README_BN.md-এর ধাপ) — Xposed পাতায় মডিউল enable করে Meto ক্লোন চালান, `logcat -s CloneLabTest`-এ `PACKAGE-READY ... PROOF` লাইন আসতে হবে। লাইন না এলে C Lab-এর কাজ এখানেই থামান।
3. Xposed পাতায় C Lab (xCam ফোর্ক APK — এখনো নেই, তাই এই ধাপ ফোর্ক তৈরি হলে) ইনস্টল করে enable করুন — প্রোফাইল খুললে "Camera & Mic (C Lab)" সেকশন আসতে হবে; scope না করা পর্যন্ত ক্যামেরা/মিক ফিল্ড লুকানো থাকবে, শুধু ক্লোনের CheckBox দেখাবে।
4. একটা ক্লোনে scope চালু করে ক্যামেরা ফাইল বেছে সেভ করুন — Diagnostics Identity-তে ওই ইউজারের `C Lab: ... scoped clones: com.metokj.meto` আর `C Lab camera: on, source video, media .../user_<id>_camera_media.mp4` আসতে হবে; আরেক ইউজারে scope বন্ধ থাকলে তার লাইনে `(none — loads nowhere for this user)` আসতে হবে।
5. Hook audit-এ scope-বন্ধ ক্লোন চালালে `Xposed.Scope.skip` (BY_DESIGN) লাইন আসে কি না দেখুন; scope-খোলা ক্লোনে আসবে না।
6. দুই ইউজারে একই মডিউল (টেস্ট মডিউল) — ইউজার ১-এর ক্লোনে scope চালু, ইউজার ২-এর ক্লোনে বন্ধ — ইউজার ২-এর ক্লোনে `CloneLabTest` লাইন আসবে না, ইউজার ১-এর ক্লোনে আসবে। এটাই per-clone scope-এর প্রমাণ।

## Patch 29 — Client Hints (ধাপ ১): ভুয়া UA-র সঙ্গে Sec-CH-UA-* মেলানো, reflection-only (2026-12-03)

## কেন
Patch 24-এর ভুয়া UA একা যথেষ্ট ছিল না: ডিফল্ট Client Hints UA স্ট্রিং থেকে আসে না, Chromium নেটিভ মেটাডেটা (Build ফিল্ড) থেকে আসে। তাই metadata null থাকলে low-entropy `Sec-CH-UA`-র brand-ভার্সন এখনো **আসল WebView ভার্সনের** হতো (ভুয়া UA-র Chrome 120–135-এর নয়) — UA ↔ hints অসঙ্গতি, আর সার্ভার `Accept-CH` দিয়ে high-entropy hint চাওয়ার পথ খোলা থাকত। এই প্যাচে প্রতি WebView-এ প্রোফাইলের persona-র সঙ্গে মিলিয়ে Client Hints metadata সেট করা হয় — কোনো ডিপেন্ডেন্সি ছাড়া, শুধু reflection-এ।

## কী বদলানো হয়েছে
- **ইঞ্জিন (একটাই ফাইল):** `Bcore/src/main/java/top/niunaijun/blackbox/fake/hook/WebViewUserAgentHook.java` — WebView constructor হুকে `applyFakeUserAgent()`-এর পাশেই `applyFakeUserAgentMetadata()` ডাকা হয়। Reflection চেইন এক লাইনে: `WebView.getWebViewClassLoader()` (public API 28+, সরাসরি) → `SupportLibReflectionUtil.createWebViewProviderFactory()` → `WebViewProviderFactoryBoundaryInterface.getWebkitToCompatConverter()` → `WebkitToCompatConverterBoundaryInterface.convertSettings(WebSettings)` → delegate unwrap (`getDelegate()`, `setAccessible(true)`) → provider-এর `AwSettings.setUserAgentMetadataFromMap(Map)`; unwrap ব্যর্থ হলে fallback — একই মেথড settings InvocationHandler দিয়েই। ফিচার-গেট: একই factory handler-এ `getSupportedFeatures()`-এ `"USER_AGENT_METADATA"` না থাকলে কিছু করা হয় না (পুরনো System WebView)।
- **Map (৯ কী, প্রোফাইলের ONE persona সারি থেকে — দেশ থেকে নয়):** `MODEL` = `effectiveModel()`; `PLATFORM` = `"Android"`; `PLATFORM_VERSION` = ভুয়া UA-র Android ভার্সন; `BRAND_VERSION_LIST` = ভুয়া UA-র Chrome ভার্সনের সঙ্গে মিলিয়ে `{"Chromium", major, full}, {"Google Chrome", major, full}, {"Not-A.Brand", "99", "99.0.0.0"}`; `MOBILE` = true; `ARCHITECTURE` = `""` (Android-এ ডিফল্ট খালি); `BITNESS` = 0; `WOW64` = false; `FULL_VERSION` = ভুয়া UA-র Chrome full version। Android ভার্সন + Chrome major/full `effectiveUserAgent()` থেকে parse করা হয় (verified ফরম্যাট `… Android <version>; <model> Build/<buildId>; <lang> … Chrome/<major>.0.<build>.<patch> …`); parse ব্যর্থ হলে (যেমন হাতে-লেখা custom UA override) metadata নীরবে skip হয় — UA-only, fail-open, ভুল রেকর্ড কিছু লেখা হয় না।
- **Audit (Patch 25-এর শিক্ষা — call time-এ রেকর্ড, install-এ নয়):** সেট করার পর `getUserAgentMetadataMap()` দিয়ে round-trip পড়ে আসলে যা পাঠানো হলো তাই রেকর্ড করা হয় — `HookAudit.recordPine("WebView.UserAgentMetadata", "PROFILE", "<model> / Android <version> / Chrome <major>")`। delegate-এর আসল ক্লাস-নাম Slog-এ লগ করা হয় (ফোন-যাচাইয়ের জন্য — গবেষণা শুধু কোড-পাঠে বলে এটা সম্ভবত `AwSettings`)।
- **UA স্ট্রিং ফরম্যাট বদলানো হয়নি** (Patch 25-এর মতোই)। কোনো ডিপেন্ডেন্সি যোগ হয়নি, `androidx.webkit` import কোথাও নেই, hidden framework API সরাসরি ডাকা হয়নি — শুধু public API (`WebView.getWebViewClassLoader()`, `WebSettings`) + স্ট্রিং-নামে reflection।
- **Meto-র ক্ষেত্রে এই ধাপ কিছু বদলায় না:** Diagnostics #11–#16-এ Meto কোনো WebView বানায়নি — #16-এর ৩টি লাইন Meto-র WebView নয়, Patch 24-এর install-time বাগের লাইন (তিন ইউজারে একই SM-A546B / en-US / Chrome/124)। তাই Meto-র পুরনো-অ্যাকাউন্ট সমস্যায় এই প্যাচের কোনো প্রভাব নেই; এটা যেকোনো WebView-খোলা অ্যাপের UA ↔ hints ফাঁক বন্ধ করে।

## সৎ সীমা
- এখানে কম্পাইল হয়নি, ফোনেও টেস্ট হয়নি — GitHub Actions-ই কম্পাইল চেক।
- delegate-এর আসল ক্লাস-নাম আর System WebView-এ `USER_AGENT_METADATA` ফিচার আছে কি না — শুধু ফোন-রানেই প্রমাণ হবে (Slog লাইন + Hook audit লাইন দেখে)।
- brand-তালিকার নির্ভুল বিষয়বস্তু (প্রথম brand `"Android WebView"` হওয়া উচিত কি না) শুধু ফোনের round-trip পড়েই প্রমাণ হবে।
- JS ইনজেকশন (canvas/WebGL/navigator স্পুফ) এই প্যাচে নেই — চারটি পথই শিপ-অযোগ্য (NOT_DONE.md দেখুন); seeded স্পুফ স্ক্রিপ্টের খসড়া `~/workspace/clonelab-research/patch29-js-spoof-script-draft.md`-এ সংরক্ষিত, পরের প্যাচের জন্য।

## Patch 29 টেস্ট করার তালিকা (ফোনে)
1. GitHub Actions-এ বিল্ড সবুজ হলে WebView-খোলা কোনো ক্লোন অ্যাপ (যেমন ব্রাউজার/ওয়েবভিউ-অ্যাপ) চালান — Hook audit-এ `WebView.UserAgentMetadata` লাইনে ওই ইউজারের প্রোফাইল মডেল + Android ভার্সন + Chrome major আসতে হবে।
2. ক্লোনের ভেতরে কোনো fingerprinting পেজ (যেমন browserleaks-জাতীয়) খুলে দেখুন — `Sec-CH-UA-Model` = প্রোফাইল মডেল, আর `Sec-CH-UA-Full-Version` ভুয়া UA-র Chrome ভার্সনের সঙ্গে মিলতে হবে।
3. Logcat-এ `WebViewUserAgentHook` ট্যাগে delegate-এর ক্লাস-নাম দেখুন — `AwSettings` (বা যা-ই আসে) লেখা থাকতে হবে।
4. Meto চালিয়ে নিশ্চিত করুন — আগের মতোই কোনো `WebView.UserAgentMetadata` লাইন আসে না (Meto WebView বানায় না), আর Meto-র আচরণে কোনো বদল নেই।

## Patch 28 — স্টোরেজ / ক্লোন-চিহ্ন: নিজের প্যাকেজের আসল version/signature, Installer, per-user ইনস্টল-সময়, accounts.conf per-user (2026-12-03)

## কেন
ফিঙ্গারপ্রিন্ট-ফেকিং গবেষণার গ্রুপ ৯ (স্টোরেজ/ক্লোন-চিহ্ন) দেখিয়েছে, ক্লোন ধরা পড়ে প্যাকেজ আর স্টোরেজের মেটাডেটা দিয়ে: নিজের প্যাকেজে ভুয়া version/signature fallback অ্যাপের সেশন মারে (DualSpaceLivre-শিক্ষা: ভুয়া fallback-এ Instagram সেশন মরেছিল), installer-সোর্স আসল থাকলে ক্লোন বোঝা যায়, ইনস্টল-সময় "now" হলে সব ক্লোনের একই সময় হয়, আর AccountManager-এর একটাই শেয়ার্ড `accounts.conf` ফাইল সব ইউজারের অ্যাকাউন্ট একসঙ্গে রাখে। এই প্যাচে ইঞ্জিন + Diagnostics — দুটোই করা হয়েছে।

## কী বদলানো হয়েছে
- **নিজের প্যাকেজে আসল version/signature (আইটেম ১):** `getPackageInfo`-তে versionCode/versionName আর signatures/signingInfo এখন পার্স করা APK (`BPackage`) থেকেই আসে — ভুয়া/খালি fallback নেই। হোস্টে একই অ্যাপ ইনস্টল থাকলে আগে হোস্টের স্বাক্ষর আসত — এখন হোস্টেরটা শুধু fallback, যখন পার্স করা মান নেই। `mSigningDetails == null` (পুরনো ডেটা) হলে আগে NPE হয়ে পুরো `PackageInfo` null হতো — এখন গার্ড করা, ক্লোন নিজের প্যাকেজের তথ্য হারাবে না। হোস্ট-প্যাকেজ (CloneLab নিজে) স্পেশাল কেস অপরিবর্তিত।
- **Installer / install source (আইটেম ২):** `getInstallerPackageName` যাচাই করা — আগেই wired, `com.android.vending` ফেরে। নতুন: `getInstallSourceInfo` (API 30+, অ্যাপগুলো এখন এটাই ব্যবহার করে) প্রক্সি যোগ করা — `InstallSourceInfo` SDK 28 স্টাবে নেই বলে শুধু reflection-এ বানানো হয় (সরাসরি রেফারেন্স কোথাও নেই): initiating = `com.android.vending`, installing = `com.android.vending`, originating = null; getter দিয়ে যাচাই করে তবেই ফেরত দেওয়া হয়। Reflection ব্যর্থ হলে আসল PMS-এ fail-open।
- **Per-user ইনস্টল-সময় (আইটেম ৩ — নিশ্চিত বাগ ছিল):** `generatePackageInfo` আর `firstInstallTime=0, lastUpdateTime=0` দেয় না। `BPackageUserState`-এ `firstInstallTime` + `lastUpdateTime` যোগ করা (Parcelable, পুরনো পার্সেল নিরাপদে পড়া যায় — plausibility + rewind গার্ডসহ)। ইনস্টল-সময়ে একবার সেট হয় (`installPackageAsUserLocked`); পুনরায় ইনস্টলে প্রথম সময় অপরিবর্তিত থাকে, শুধু lastUpdateTime এগোয়। Query-time "now" কখনো নয়। পুরনো 0-মান একবার migrate হয় (derive করে সংরক্ষণ করা হয়): হোস্ট CloneLab অ্যাপের আসল firstInstallTime + প্রতি userId-তে ১ ঘণ্টা অফসেট — প্রতি ইউজারে আলাদা, স্থির, `firstInstallTime ≤ lastUpdateTime ≤ now`। কোঅর্ডিনেটর-যোগ: `BUserInfo.createTime` মৃত ফিল্ড ছিল (কখনো সেট হতো না, সবসময় 0) — এখন `createUserLocked`-এ আসল তৈরির সময় বসানো হয়, যাতে ভবিষ্যতে আসল per-user timestamp থাকে।
- **ইনস্টলড অ্যাপ virtual-only যাচাই + এক ফাঁক বন্ধ (আইটেম ৪):** `getInstalledPackages`, `getInstalledApplicationsListInternal`, `queryIntentActivities`/`resolveIntent`/`queryIntentServices`/`queryBroadcastReceivers`, `getPackagesForUid`, ফ্রেমওয়ার্ক-স্তর `BPackageManager`, `IPackageManagerProxy` — সব যাচাই করে দেখা গেছে শুধু ভার্চুয়াল প্যাকেজ ফেরত দেয়; হোস্ট প্যাকেজে কোনো fall-through নেই। একটাই অসঙ্গতি পাওয়া গেছে ও বন্ধ করা হয়েছে: `getInstalledPackages` GMS শিম প্যাকেজ (`com.google.android.gms`, `com.google.android.gsf`, `com.android.vending` …) দেখাত, অথচ `getInstalledApplications` আর `getInstalledPackagesAsUser` সেগুলো লুকায় — দুই লিস্ট তুলনা করলে শিম ধরা পড়ত। এখন তিন পথেই একই `GmsCore.isGoogleAppOrService` বর্জন। রানিং প্রসেস: `BActivityManagerService.getRunningAppProcesses` শুধু এই ভার্চুয়াল ইউজারের এই প্যাকেজের প্রসেস ফেরত দেয় (buid-কীড `mProcessMap`) — কোড বদল লাগেনি।
- **accounts.conf per-user (আইটেম ৫ — শেয়ার্ড-ফাইল বাগ বন্ধ):** অ্যাকাউন্ট এখন প্রতি ভার্চুয়াল ইউজারে আলাদা ফাইলে: `blackbox/system/accounts-<userId>.conf` (`BEnvironment.getAccountsConf(int)`)। Load/save/lazy-load সব per-userId; `saveAllAccounts()`-এর সিগনেচার একই, ভেতরে প্রত্যেক ইউজারের ফাইল আলাদা লেখে। একবারের মাইগ্রেশন: প্রথম লঞ্চে পুরনো শেয়ার্ড `accounts.conf` পড়ে প্রতি ইউজারে ভাগ করে, তারপর পুরনো ফাইল + তার `.bak` মুছে দেয় — দুই সত্যের উৎস থাকে না। মাইগ্রেশন ব্যর্থ হলে কিছু মোছে না, পরের স্টার্টে আবার চেষ্টা করে। ইউজার মোছা: `BUserManagerService.deleteUser()` থেকে `BAccountManagerService.deleteUserAccounts(userId)` ডাকে — মেমরি + per-user ফাইল + `.bak` তিনটেই যায়। `RemoveUserExecutor` ইচ্ছা করে ছোঁয়া হয়নি — সেটা per-package আর clear-data-তেও চলে।
- **Keystore alias-prefix (আইটেম ৬): বাস্তবায়ন হয়নি — শুধু মূল্যায়ন।** Bcore-এ Keystore হুক নেই; Pine হুক কারিগরিভাবে সম্ভব, কিন্তু key-generation পথ java KeyStore মেথড এড়িয়ে keystore2 ডেমনে যায়, `aliases()` enumeration-এ prefix ফাঁস হয়, attestation-এর ডিভাইস-শনাক্তকারী তবুও সব ক্লোনে একই থাকে। বিস্তারিত NOT_DONE.md-এ।
- **MediaStore / DownloadManager / SAF (আইটেম ৭): বাস্তবায়ন হয়নি — শুধু মূল্যায়ন।** কার্সর ফিল্টারের নিরাপদ পার্থক্য-নিয়ম নেই (ক্লোনের নিজের MediaStore ফাইলও আসল শেয়ার্ড স্টোরেজে থাকে); DownloadManager-এ destination getter নেই; SAF অসম্ভব (আউট-অফ-প্রসেস পিকার, UID-ভিত্তিক গ্রান্ট)। বিস্তারিত NOT_DONE.md-এ।
- **Diagnostics:** Identity-তে প্রতি ইউজারে দুটি নতুন লাইন — `Accounts: N — types: … (per-user file accounts-<id>.conf)` (অ্যাকাউন্টের নাম দেখানো হয় না) আর প্রতি ইনস্টল করা প্যাকেজে `Installed <pkg>: first install <তারিখ>, last update <তারিখ> (stored per user, never "now")`।

## সৎ সীমা
- এখানে কম্পাইল হয়নি, ফোনেও টেস্ট হয়নি — GitHub Actions-ই কম্পাইল চেক। per-user ইনস্টল-সময় আর অ্যাকাউন্ট-আইসোলেশন শুধু ফোন-রানেই প্রমাণ হবে (দুই ইউজারে আলাদা ইনস্টল-সময়, অ্যাকাউন্ট ভাগ না হওয়া)।
- MediaStore/SAF পূর্ণ আইসোলেশন root ছাড়া অসম্ভব — এই প্যাচে মিটিগেশনও বাস্তবায়ন হয়নি (নিরাপদ নিয়ম নেই)।
- `InstallSourceInfo` কনস্ট্রাক্টর @hide — Android 15/16-এ reflection ব্লক হলে fail-open পথে আসল PMS-এর উত্তর আসবে; ফোন-টেস্টে দেখা যাবে।

## Patch 28 টেস্ট করার তালিকা (ফোনে)
1. Meto ক্লোন চালিয়ে যাচাই — `getPackageInfo` নিজের প্যাকেজে আসল version/signature দেয় কি না (হোস্টে Meto ইনস্টল থাকা অবস্থায়ও)।
2. `getInstallSourceInfo` তিনটি ফিল্ডেই `com.android.vending` / null দেয় কি না (API 30+ ফোনে)।
3. Diagnostics Identity-তে প্রতি ইউজারের প্রতি প্যাকেজের first install / last update আলাদা ও স্থির কি না (দুই ইউজারে একই প্যাকেজের সময় যেন আলাদা হয়, আর দুবার export-এ একই থাকে)।
4. দুই ইউজারে আলাদা অ্যাকাউন্ট যোগ করে Identity এক্সপোর্ট — প্রতি ইউজারের `Accounts:` লাইনে শুধু তার নিজের সংখ্যা/type আসতে হবে। Termux-এ `ls .../blackbox/system/accounts*.conf` — পুরনো `accounts.conf` থাকবে না, `accounts-0.conf`, `accounts-1.conf` … থাকবে।
5. ইউজার ১ মুছে আবার `ls` — `accounts-1.conf` (+ `.bak`) থাকবে না; ইউজার ১ আবার বানালে তার `Accounts: 0` আসবে (পুরনো অ্যাকাউন্ট ফিরবে না)।

## Patch 27 — MediaDrm শেষ করা: systemId দশমিক ফরম্যাট ফিক্স + প্রভিশনিং / সার্ভিস সার্টিফিকেট / সিকিউরিটি লেভেল (2026-12-03)

## কেন
Patch 21-এর MediaDrm হুক `systemId`-তে ৩২-হেক্স মান (আর fallback-এ ৩২টা শূন্য) ফেরত দিত — আসল ডিভাইসে `systemId` ছোট দশমিক সংখ্যা (যেমন 26759)। ফরম্যাট না মিললে অ্যাপ parse-এ ভেঙে যেতে পারে, আর ফরম্যাট-চেকেই fake ধরা পড়ে। এছাড়া `provisioningUniqueId`, `serviceCertificate` আর `securityLevel`-এর কোনো হুকই ছিল না — MediaDrm পড়া অ্যাপ ওই তিনটায় আসল মান পেত। এই প্যাচে ইঞ্জিন হুক + প্রোফাইল UI + Diagnostics — তিনটাই শেষ করা হয়েছে।

## কী বদলানো হয়েছে
- **ইঞ্জিন (আগেই working copy-তে ছিল, এখানে যাচাই করা হয়েছে)** — `Bcore/src/main/java/top/niunaijun/blackbox/app/VirtualUserSettings.java`: DEVICE_TABLE এখন ১০ কলাম (৮ নম্বরে প্রতি-মডেল দশমিক systemId: SM-A546B 26759, Pixel 7a 33098, Redmi Note 12 34953, SM-S911B 40417, V2310 41556, CPH2487 2147483647; ৯ নম্বরে securityLevel — সব সারিতে "L1")। নতুন API: `setSystemId`/`getSystemId`/`effectiveSystemId` (দশমিক, stored decimal জিতলে সেটাই, নইলে মডেলের টেবিল মান, হাতে-লেখা মডেলে MD5-derived 10000–99999), `setProvisioningId`/`effectiveProvisioningHex`/`effectiveProvisioningId` (৩২-hex, MD5 সল্ট `widevine-provisioning:`), `setServiceCertificate`/`effectiveServiceCertificateHex`/`effectiveServiceCertificate` (৩২-hex, সল্ট `widevine-service-cert:`), `setSecurityLevel`/`effectiveSecurityLevel` ("L1"/"L3", নইলে মডেলের টেবিল মান)। হেল্পার: `systemIdForModel` (টেবিল সারি না হলে null), `isAutoSystemId` (টেবিলের systemId হলেই true), `securityLevelForModel`, `deviceRowForModel`, `isDecimalString`, `fallbackSystemId`। `BActivityThread.java`: `getPropertyString("systemId")` এখন দশমিক `effectiveSystemId()` ফেরত দেয় (catch-fallback-ও দশমিক — পুরনো ৩২-শূন্য fallback নেই); `getPropertyByteArray` এখন `provisioningUniqueId` + `serviceCertificate` ধরে (PROFILE + bytes(16) রেকর্ড); `getPropertyString("securityLevel")` case যোগ হয়েছে। `deviceUniqueId` হুক ছোঁয়া হয়নি।
- **প্রোফাইল স্টোর** — `app/src/main/java/com/clonelab/app/data/profile/VirtualProfileStore.kt`: Settings-এ `systemId`, `provisioningId`, `serviceCertificate`, `securityLevel` (null = per-user derived মান); widevineId-র মতোই `_widevine_system_id` / `_widevine_provisioning_id` / `_widevine_service_cert` / `_widevine_security_level` কী-তে সেভ, খালি হলে remove।
- **Apply** — `app/src/main/java/com/clonelab/app/view/main/BlackBoxLoader.kt`: `applyUserProfile`-এ `setWidevineId`-র পাশে `setSystemId` / `setProvisioningId` / `setServiceCertificate` / `setSecurityLevel` (খালি হলে null — একই প্যাটার্ন)।
- **প্রোফাইল UI** — `app/src/main/res/layout/activity_user_profile.xml`: Widevine device ID ব্লকের পরেই চারটি ব্লক (লেবেল + hint + EditText + Generate বাটন), widevine ব্লকের হুবহু কাঠামো; `app/src/main/java/com/clonelab/app/view/profile/UserProfileActivity.kt`: সেটিংস থেকে লোড, Generate লিসেনার, Reset-এ খালি, দেশ বাছলে খালি ফিল্ডে অটো-ফিল (হাতে-লেখা মান কখনো overwrite হয় না), সেভ-এ ভ্যালিডেশন (systemId দশমিক হতে হবে, provisioning/serviceCertificate ৩২-hex, securityLevel L1/L3)। Generate: systemId — স্ক্রিনের মডেলের টেবিল দশমিক (হাতে-লেখা মডেলে effective derivation); provisioning/serviceCertificate — `generateWidevineId`-র মতো ১৬ র‍্যান্ডম বাইটের ৩২-hex; securityLevel — মডেলের টেবিল লেভেল ("L1")। লেবেলগুলো বাংলা (`values/strings.xml`), চীনা অনুবাদও যোগ হয়েছে (`values-zh-rCN`, `values-zh-rTW`)।
- **মডেল বদলে systemId re-roll** — ইঞ্জিনে এর কোনো হুক পয়েন্ট নেই, তাই UI-ই করে (`rerollSystemIdForNewModel()`): মডেল Generate বাটন (`addDeviceField`-এ নতুন `afterGenerate` প্যারামিটার), পুরো ডিভাইস ব্লক Generate (`regenerateDeviceFromCountry`), দেশ বদলে ডিভাইস re-roll (`regenerateStaleDeviceFields`), খালি ডিভাইস ফিল্ড ভরা (`fillEmptyDeviceFields`), আর সেভ-এর সময় (হাতে-লেখা মডেলের ক্ষেত্রেও ধরে — সেভের সময় মডেল চূড়ান্ত থাকে)। নিয়ম: পুরনো stored systemId `isAutoSystemId` পাস করলেই নতুন মডেলের `systemIdForModel` বসে; হাতে-লেখা মান কখনো ছোঁয়া হয় না; খালি ফিল্ডে কিছুই লাগে না (effective getter মডেল থেকেই derive করে)। নতুন মডেল টেবিলে না থাকলে টেবিল মান নেই বলে ফিল্ড খালি করা হয় (খালি থাকলে রানটাইমে ওই মডেলের জন্য স্থিতিশীল দশমিক derive হয় — পুরনো মডেলের id রেখে দিলে ভুল হতো)। **দেশ systemId চালায় না** — মডেলের কোনো দেশ নেই, তাই `applyCountryDefaults`-এ subscription ফিল্ডের মতো systemId regenerate হয় না।
- **Diagnostics Identity** — `app/src/main/java/com/clonelab/app/view/setting/LogsActivity.kt`: "Widevine device ID" লাইনের পাশে চারটি নতুন লাইন — systemId (দশমিক), provisioning ID (hex), service certificate (প্রথম ১৬ hex অক্ষর, লাইন ছোট রাখতে), security level — সব effective getter দিয়ে, তাই দেখানো মান হুক যা জানায় ঠিক সেটাই (from profile / auto per-user ট্যাগসহ)।

## সীমা (সৎ কথা)
- **কম্পাইল হয়নি এখানে** — GitHub Actions-ই কম্পাইল চেক; ফোনেও টেস্ট হয়নি।
- আসলে পাঠানো systemId ফোনে প্রমাণ হয়নি — নতুন Diagnostics এক্সপোর্টে "Widevine system ID" লাইনের মান ওই ইউজারের Identity systemId-র সমান হলেই প্রমাণ হবে (Meto-কে `getPropertyString("systemId")` ডাকতে হবে)।
- হাতে-লেখা systemId টেবিলের কোনো systemId-র সাথে হুবহু মিলে গেলে auto বলে ধরে মডেল বদলে re-roll হয়ে যাবে — Patch 23-এর subscription নিয়মের মতোই সীমা; per-field Generate বাটন দিয়ে ফিরিয়ে আনা যায়।
- টেবিলে ৬টা ডিভাইস — userId ৬ ব্যবধানে দুই ইউজার একই মডেল (আর একই systemId) পায়; fingerprint/serial/provisioning তখনো আলাদা। বৈচিত্র্য বাড়াতে টেবিলে সারি যোগ করতে হবে।
- systemId সর্বোচ্চ ১০ ডিজিট (লেআউট maxLength 10) — CPH2487-র 2147483647 (int-সর্বোচ্চ) ঢোকে; এর চেয়ে বড় দশমিক টাইপ করা যায় না, তবে effective getter স্ট্রিং হিসেবেই ফেরত দেয়, int-এ parse করে না।
- হার্ডওয়্যার keybox/TEE-র আসল MediaDrm মান, Play Integrity, পাবলিক IP, Build.* static ফিল্ড — এই প্যাচে ছোঁয়া হয়নি (NOT_DONE.md দেখুন)।

## Patch 27 টেস্ট করার তালিকা (ফোনে)
1. GitHub Actions-এ বিল্ড সবুজ হলে প্রোফাইল খুলুন — Widevine device ID-র নিচে চারটি নতুন ফিল্ড (বাংলা লেবেল) দেখা যায় কিনা, Generate চাপলে systemId-তে মডেলের দশমিক (যেমন SM-A546B-তে 26759) বসে কিনা।
2. মডেল Generate চাপলে systemId নতুন মডেলের টেবিল মানে বদলায় কিনা; systemId-তে হাতে-লেখা মান বসিয়ে মডেল বদলালে সেটা একই থাকে কিনা।
3. Meto চালিয়ে Diagnostics export-এ দেখুন: "Widevine system ID" লাইনের মান ওই ইউজারের Identity systemId-র সমান (দশমিক), provisioning/serviceCertificate লাইনে ৩২-hex derived মান, security level "L1"।
4. পুরনো প্রোফাইল (Patch 27-এর আগে সেভ করা) খুললে নতুন ফিল্ডগুলো খালি থাকে কিনা, আর দেশ বাছলে ভরে যায় কিনা।

## Patch 26 — নেটিভ হুকের ভিত্তি: bhook + নেটিভ প্রপার্টি হুক + __openat সম্প্রসারণ (2026-12-03)

## কেন
ফিঙ্গারপ্রিন্ট-ফেকিং রিসার্চের গ্রুপ ২ ও ৩: Java হুক (Pine) দিয়ে শুধু Java রিডার ধরা যায় — নেটিভ কোড `__system_property_get` দিয়ে `ro.*` পড়লে আর `open`/`openat` দিয়ে `/proc/cpuinfo` পড়লে আসল মান পেয়ে যায়। তাই সিগন্যাল ফেক করার আগে নেটিভ হুকের ভিত্তি লাগবে — এই প্যাচ সেটাই বানায়।

## কী বদলানো হয়েছে
- **bhook v1.1.2 + shadowhook 2.0.1 vendored** (`Bcore/src/main/cpp/third_party/bytehook/` ও `third_party/shadowhook/`, দুটোরই MIT LICENSE রাখা আছে)। **v1.1.0 ব্যবহার করা হয়নি** — ওটার Android 16 সাপোর্টের দাবি নেই (README: Android 4.1–14) আর ওর CMakeLists `cmake_minimum_required 3.30.5` চায় (প্রজেক্টে CMake 3.10.2)। v1.1.2 দাবি করে Android 4.1–17, C11-এ নামা (C17 নয়), NDK 21-এ চলে। `bh_jni.c`/`sh_jni.c` বাদ দেওয়া হয়েছে (দুটোতেই `JNI_OnLoad` আছে — `BoxCore.cpp:192`-এ already আছে, ডুপ্লিকেট সিম্বল হতো)। ভেন্ডর করা সোর্সে কোনো পরিবর্তন করা হয়নি। Prefab/AAR পথ ব্যবহার করা হয়নি (schema v2 + ndk 23 মেটাডাটা, AGP 4.0.1-এ যাচাই হয়নি)।
- **CMakeLists.txt**: explicit ফাইল তালিকা, arm/arm64-এই `enable_language(ASM)`, arm64-এ `-Wl,-z,max-page-size=16384` `LINK_FLAGS` প্রপার্টি দিয়ে (`target_link_options` নয় — CMake 3.13+ চায়)। Gradle-এ কিছু বদলানো হয়নি।
- **নতুন `NativePropertyHook.{h,cpp}`**: `__system_property_get`, `__system_property_find`, `__system_property_read`, `__system_property_foreach` — চারটাই `bytehook_hook_all("libc.so", ...)` দিয়ে হুক করা (শুধু `get` হুক করলে `CachedProperty` ক্যাশ দিয়ে আসল মান বেরিয়ে যেত)। Init ক্রম: `shadowhook_init(SHADOWHOOK_MODE_SHARED, false)` আগে, তারপর `bytehook_init(BYTEHOOK_MODE_AUTOMATIC, false)`; শুধু `:pN` প্রসেসে (`enableIO` পথে, `NativeIOHook::install()`-এর পাশে, একই per-app opt-out)। মান একটাই source of truth: নেটিভ প্রক্সি → `BoxCore::fakeSystemProperty` → `NativeCore.getFakeSystemProperty` → `BActivityThread.fakeSystemProperty` → Pine হুকেরই `fakeOperatorProperty`/`fakeIdentityProperty` — Java আর নেটিভ একই কী-তে একই per-user effective মান দেয় (প্রোফাইল থাকলে প্রোফাইল, নইলে userId-derived, কখনো ফিক্সড শেয়ার্ড fake নয়)। মান প্রতি কলে lazily পড়া হয়, নেটিভে ক্যাশ করা হয় না। Allowlist: `ro.product.*`, `ro.build.{id,fingerprint,version.release,version.incremental,tags,type}`, `ro.hardware`, `ro.soc.*`, `ro.serialno`, `gsm.*` — এর বাইরে কিছু fake হয় না (`ro.build.version.sdk`, `ro.secure`, `ro.debuggable`, `ro.boot.*`, `persist.sys.*` কখনো নয়)। `find`/`foreach` ইচ্ছা করে transparent forwarder (জাল `prop_info` বানানো নিরাপদ নয় — opaque struct, shared memory); `read` আসল read স্ক্র্যাচ বাফারে ডেকে তারপর fake মান বদলে দেয়। সব হুক fail-open (ব্যতিক্রম হলে আসল মান, কখনো ক্র্যাশ নয়)।
- **__openat সম্প্রসারণ (`NativeIOHook.cpp`)**: নতুন GOT এন্ট্রি — `__openat`/`__open`, `creat`/`creat64`, `freopen`, `readlink`/`readlinkat` (ফেরত আসা টার্গেটও rewrite হয়), `getcwd`/`__getcwd`। `openat` dirfd ফাঁক বন্ধ (Audit 8): `dirfd != AT_FDCWD` হলে `readlink("/proc/self/fd/<dirfd>")` দিয়ে বেস পাথ রেজোলিউশন — dirfd ডিরেক্টরি না হলে, `"(deleted)"` থাকলে, বা readlink ব্যর্থ হলে আসল কল যেমন আছে তেমনই চলে (fail-open, errno-সেমান্টিক্স রক্ষা)। `stat`/`access` আগেই ছিল, এখন dirfd-সহ সম্পূর্ণ; `fstat` বদলানো হয়নি (redirect করা open-এর fd এমনিতেই fake ফাইল দেখায়)। ইচ্ছা করে বাদ: `statx` (compileSdk 28-এর NDK হেডারে নেই, API 30+ লাগে), `read`/`pread`/`fread` ফিল্টার (stateful fd-ট্র্যাকিংয়ে deadlock ঝুঁকি), `readdir` (opendir redirect-ই যথেষ্ট), `/proc/self/maps` ফেক (চেষ্টাই করা হয়নি)।
- **Dobby vendored হয়নি** — রিসার্চে লেখা ছিল "Dobby ইতিমধ্যে vendored", কিন্তু এই working copy-তে `cpp/Dobby/` নেই (যাচাই করা হয়েছে)। তাই `__openat` সম্প্রসারণ GOT-স্তরের, Dobby-ইনলাইন চোক-পয়েন্ট নয় (NOT_DONE.md দেখুন)।

## সীমা (সৎ কথা)
- **কম্পাইল হয়নি এখানে** — GitHub Actions-ই কম্পাইল চেক; ফোনেও টেস্ট হয়নি।
- নেটিভ হুক ফোনে প্রমাণ হয়নি — Diagnostics export-এ কোনো নেটিভ রিডার (যেমন Meto-র .so) `__system_property_get("ro.product.model")` ডেকে প্রোফাইল মান পেলে তবেই প্রমাণ হবে।
- PLT হুকের সীমা: libc-র ভেতরের সরাসরি কল, `dlsym` দিয়ে নেওয়া পয়েন্টার, হুকের আগে ক্যাশ করা পয়েন্টার, আর `prop_info`/property shared memory সরাসরি পড়া — এগুলো ধরা যায় না। `find` আসল `prop_info` ফেরত দেয়, তাই struct সরাসরি পড়া কোড আসল মানই দেখবে।
- প্রোফাইল লোডের আগে কোনো নেটিভ কোড faked কী পড়লে user-0-এর derived মান পাবে (ভুল ইউজার, তবু fake — আসল নয়)। Pine হুকেরও একই আচরণ।
- `ro.build.version.release` / `ro.hardware` / `ro.soc.*` নেটিভে এখনো আসল — ওগুলোর কোনো VirtualUserSettings সোর্স নেই, আর শুধু নেটিভে fake করলে Java-র সাথে অমিল হতো (Java-তে আসল "16", নেটিভে নকল "14")। Java + নেটিভ একসাথে fake করা পরের প্যাচের কাজ।
- `bh_util.c`-তে `android_get_device_api_level()` (API 24 সিম্বল) minSdk 21-এ সরাসরি লিংক হয় — টেস্ট ফোন (Android 15/16)-এ সমস্যা নেই, কিন্তু API 21–23 ডিভাইসে রানটাইমে সিম্বল থাকবে না।
- Allowlisted কী পড়লে প্রতি কলে JNI round-trip হয় (ক্যাশ নেই — ইচ্ছাকৃত); খুব ঘন ঘন পড়া হলে পারফরম্যান্স নজরে রাখতে হবে।

## Patch 26 টেস্ট করার তালিকা (ফোনে)
1. GitHub Actions-এ বিল্ড সবুজ হলে Meto চালান — Hook audit / Diagnostics-এ নেটিভ রিডারের লাইন (যেমন `__system_property_get("ro.product.model")` বা fingerprintjs-এর `/proc/cpuinfo` পড়া) প্রোফাইল মান দেখাতে হবে।
2. `openat` dirfd-সহ পাথ আর `readlink(/proc/self/fd/…)` পথ দুটো fake মান দেয় কিনা দেখুন।

## Patch 25 — WebView UA audit-এর install-time ভুল মান সারানো (2026-12-03)

## কেন
Diagnostics #16-এ Hook audit-এর `Pine.WebView.UserAgent` লাইন তিন ইউজারে একই UA দেখায় (SM-A546B / en-US / Chrome/124), অথচ Identity-তে তিনটা আলাদা প্রোফাইল UA। কারণ: লাইনটা `WebViewUserAgentHook.install()`-এ লেখা হতো, যা `applyUserProfile`-এর আগে চলে — `effectiveUserAgent()` তখন uninitialized statics (user 0, locale নেই) থেকে default বানাতো।

## কী বদলানো হয়েছে
- `install()`-এর install-time `recordPine("Pine.WebView.UserAgent", "PROFILE", ...)` মুছে ফেলা হয়েছে (বদলে অন্য PROFILE রেকর্ড বসানো হয়নি)। ধাপ-১-এর আসল default UA পড়া (`sRealDefaultUa`) রাখা হয়েছে — call-time REAL শ্রেণিবিভাগে লাগে।
- `WebSettings.getDefaultUserAgent`-এর Pine হুক এখন আসলে ফেরত দেওয়া মানটাই রেকর্ড করে: PROFILE — ফেরত মান live `effectiveUserAgent()`-এর সমান হলে; REAL — `sRealDefaultUa`-র সমান হলে; FAKE — বাকি সব (যেমন synthetic fallback)। ফেরত মান একটা local-এ রাখা হয়, `getDefaultUserAgent()` আবার ডাকা হয় না (re-entrancy নেই); রেকর্ড try/catch-এ মোড়া, ফেরত মান বদলায় না। api নাম `WebSettings.getDefaultUserAgent`।
- `HookAudit`-এ নতুন `matchesProfile` case লাগেনি — দুটো UA রেকর্ডই `recordPine` পথে, যেখানে caller নিজেই source দেয়।
- `applyFakeUserAgent` (`WebView.UserAgent`) যাচাই করা হয়েছে: WebView construction শুধু `makeApplication`-এর পরেই হতে পারে, যা `onBeforeCreateApplication` → `applyUserProfile`-এর পরে — তাই মান post-profile-load UA-ই হয়।
- অন্য Patch 24 রেকর্ড যাচাই: `fakeSystemProperties`-এর PROFILE রেকর্ড `beforeCall`-এ (call time), `fakeProcIdentityFiles`-এর PROFILE রেকর্ড `onBeforeCreateApplication`-এর পরে — দুটোই ঠিক, ছোঁয়া হয়নি।
- ccmni0 যোগ করা হয়নি — সব diagnostics এক্সপোর্টে ccmni ০ হিট; একমাত্র দেখা ইন্টারফেস wlan0।

## সীমা (সৎ কথা)
- **কম্পাইল হয়নি এখানে** — GitHub Actions-ই কম্পাইল চেক; ফোনেও টেস্ট হয়নি।
- দুই fallback-ই ফেল করলে fall-through-এ কোনো রেকর্ড হয় না (NOT_DONE.md দেখুন)।
- WebView না বানানো রানে `WebView.UserAgent` লাইন আসবে না — স্বাভাবিক।

## Patch 25 টেস্ট করার তালিকা (ফোনে)
1. GitHub Actions-এ বিল্ড সবুজ হয় কিনা দেখুন।
2. Meto চালিয়ে Hook audit-এ দেখুন: UA লাইনের মান ওই ইউজারের Identity UA-র সমান হতে হবে (একই মডেল, একই ভাষা, একই Chrome major)।
3. `Pine.WebView.UserAgent` লাইন আর আসবে না — এটাই ঠিক।
4. WebView না বানানো রানে `WebView.UserAgent` লাইন না থাকা স্বাভাবিক।

## Patch 24 — প্রতি ইউজারে আলাদা ভুয়া ডিভাইস পরিচয় + WebView User-Agent (2026-12-03)

## কেন
Audit 8-এর কারণ #1: Meto Hook audit-এ 0 REAL থাকা সত্ত্বেও আগের অ্যাকাউন্ট ফিরিয়ে দেয়, কারণ Build ফিল্ড (MODEL/BRAND/DEVICE/MANUFACTURER/PRODUCT/FINGERPRINT), `getSerialForPackage()` (সব ইউজারে একই মান), WebView User-Agent, Firebase ID আর GAID ক্লোনে হুক ছাড়াই পৌঁছায়। এই প্যাচে হুকযোগ্য সবকিছু বানানো হয়েছে: প্রতি ইউজারে আলাদা ভুয়া ডিভাইস পরিচয় (ro.* প্রপার্টি হুক + সিরিয়াল প্রক্সি + /proc আর /sys ভুয়া ফাইল), WebView User-Agent হুক, আর মোবাইল-ডেটা (rmnet) local IP ঢাকা — সাথে প্রোফাইলে হাতে লেখা override, দেশ সিলেক্টে অটো-ফিল, আর Diagnostics-এ দেখা। হুক করা যায়নি এমনগুলো (Firebase ID, GAID, পাবলিক IP, Build ফিল্ড সরাসরি পড়া, নেটিভ প্রপার্টি পড়া) NOT_DONE.md-এ কারণসহ আছে।

## কী বদলানো হয়েছে
- **নতুন getter (VirtualUserSettings)** — `effectiveModel()`, `effectiveBrand()`, `effectiveDevice()`, `effectiveManufacturer()`, `effectiveProductName()`, `effectiveBuildId()`, `effectiveFingerprint()`, `effectiveSerial()` — প্রতিটার `(int userId, String stored)` overload-ও আছে। নিয়ম আগের মতোই: প্রোফাইলে মান থাকলে সেটাই যায়, না থাকলে userId দিয়ে derived মান। Derived মান আসে ৬টা আসল ডিভাইসের টেবিল থেকে (SM-A546B, Pixel 7a, Redmi Note 12, SM-S911B, V2310, CPH2487) — userId দিয়ে সারি বাছা হয়, তাই ইউজার আলাদা হলে ডিভাইস আলাদা হয়, আর এক সারির সব ফিল্ড (মডেল/ব্র্যান্ড/ডিভাইস/ম্যানুফ্যাকচারার/প্রোডাক্ট/বিল্ড আইডি) পরস্পরের সাথে মেলে। ফিঙ্গারপ্রিন্ট টেবিলের সারি থেকে বানানো হয় (`brand/product/device:version/buildId/buildNumber:user/release-keys`), শুধু build number-এর শেষ ৪ অক্ষর userId দিয়ে derived hex দিয়ে বদলানো হয় — তাই একই সারির দুই ইউজারের ফিঙ্গারপ্রিন্টও আলাদা। সিরিয়াল ১২ অক্ষরের বড় হাতের hex, MD5("serial:" + userId + ":" + hostPkg) থেকে — আগে `getSerialForPackage()` সব ইউজারে একই MD5(hostPkg) দিতো, সেটা আর cross-user correlator থাকছে না।
- **ইঞ্জিন হুক (BActivityThread + IDeviceIdentifiersPolicyProxy)** — `getSerialForPackage()` এখন `effectiveSerial()` দেয় (সব ইউজারে এক মান নয় — সিরিয়াল প্রক্সি, ro.serialno, /proc/cpuinfo-র Serial লাইন আর /sys সিরিয়াল ফাইল সবখানে একই মান, নাহলে চ্যানেলের অমিলেই ধরা পড়তো)। ro.* Pine হুকে ৮টা identity key যোগ হয়েছে: `ro.product.model/brand/device/manufacturer/name`, `ro.build.fingerprint/id`, `ro.serialno` — মান আসে প্রোফাইল getter থেকে, আর প্রতিটা পড়া HookAudit-এ `SystemProperties.get(ro.*)` হিসেবে PROFILE দেখায়। /proc/cpuinfo (শুধু Hardware/Serial/Revision বদলানো হয়) আর /proc/version আর /sys সিরিয়াল পাথগুলোতে ভুয়া ফাইল রিডাইরেক্ট বসেছে (ফাইল না থাকলে রিডাইরেক্টও বসে না)। `getInetAddresses` হুকে rmnet0–9 + rmnet_data* যোগ হয়েছে (Audit 8-এর কারণ #4 — মোবাইল ডেটায় আসল local IP আর যায় না)। WebView User-Agent হুক (নতুন ফাইল `WebViewUserAgentHook.java`) — ৫টা public WebView constructor-এর পরে আর `WebSettings.getDefaultUserAgent`-এ fake UA সেট করে; মান আসে প্রোফাইলের `effectiveUserAgent()` থেকে, তাই Diagnostics আর তারের UA একই। `BlackBoxLoader.applyUserProfile`-এ ৯টা setter-ই বসেছে (মডেল...সিরিয়াল + UA) — হাতে লেখা override এখন ক্লোনে পৌঁছায়। একই সাথে একটা পুরনো বাগ সারানো হয়েছে: proxy ছাড়া ইউজারে আগের ইউজারের proxy আর আটকে থাকে না (clear করা হয়)।
- **User-Agent getter** — `effectiveUserAgent()`: ভুয়া মডেল + ভাষা/দেশ + plausible Chrome/Android ভার্সন দিয়ে বানানো WebView UA (`Mozilla/5.0 (Linux; Android 14; SM-A546B Build/UP1A.231005.007; bn-BD) AppleWebKit/537.36 ... Chrome/131.0.6778.39 Mobile Safari/537.36`)। Chrome ভার্সন userId দিয়ে derived (major 120–135), তাই দুই ইউজারের UA-ও আলাদা। UA-র আলাদা stored override আছে — প্রোফাইলে UA ফিল্ড খালি থাকলে মডেল থেকে বানানো হয়, ভরা থাকলে সেটাই যায় (হুকও একই মান দেয়)।
- **প্রোফাইল স্টোর (VirtualProfileStore)** — ৯টা নতুন nullable ফিল্ড (model, brand, device, manufacturer, productName, buildId, fingerprint, serial, userAgent), আগের ফিল্ডগুলোর মতোই per-user SharedPreferences-এ থাকে (খালি মান মুছে ফেলা হয় = derived মান ব্যবহার হবে)। আগের কোনো ফিল্ড বদলানো হয়নি।
- **প্রোফাইল UI (UserProfileActivity)** — ৯টা এডিট করা যায় এমন ফিল্ড, প্রতিটার নিজের Generate বাটন, আর পুরো ব্লকের একটা Generate বাটন + read-only বিবরণ (summary) যেটা সবসময় ইঞ্জিনের getter থেকে বর্তমান মান দেখায় (খালি ফিল্ডেও derived মান দেখায় — fake-SIM বিবরণের ফোন নম্বরের "(none)" সমস্যাটা এখানে নেই, কারণ derived মানের parameterised getter আছে)। UA ফিল্ড খালি থাকলে মডেল থেকে UA বানানো হয়; ভরা থাকলে সেটাই যায়। দেশ বদলালে UA-ও re-roll হয় — শুধু তখনই যখন UA খালি বা auto-আকৃতির (হাতে লেখা UA ছোঁয়া হয় না)। Per-field Generate মডেল ফিল্ডে যে ডিভাইস লেখা আছে সেটার সারি থেকে মান নেয় (তাই ব্র্যান্ড/ডিভাইস মডেলের সাথে মেলে); ব্লক Generate একটা random সারি থেকে পুরো ব্লক একসাথে ভরে। হাতে লেখা মান কখনো overwrite হয় না — আগে ফিল্ড খালি করতে হয়। সবকিছু programmatic (Patch 22-এর মতো) — strings.xml ছোঁয়া হয়নি, লেবেলগুলো Kotlin-এ লেখা স্ট্রিং।
- **দেশের নিয়ম** — মডেলের কোনো দেশ নেই, তাই দেশ সিলেক্টে শুধু খালি ডিভাইস ফিল্ড ভরে (একটা random সারি থেকে, যাতে ব্লক consistent থাকে)। দেশ বদলালে শুধু সেই ফিল্ডগুলো আবার বানানো হয় যেগুলোতে এখনো আগের pick-এর টেবিল-মান আছে ("stale" = মানটা টেবিলের কোনো সারির মান, ফিঙ্গারপ্রিন্টের ক্ষেত্রে টেবিলের আকৃতি, সিরিয়ালের ক্ষেত্রে ১২ অক্ষরের বড় হাতের hex); হাতে লেখা মান থাকলে ছোঁয়া হয় না। ভাষা, টাইমজোন, লোকেশন আর সাবস্ক্রিপশন ফিল্ডের নিয়ম আগের মতোই আছে।
- **Diagnostics Identity (LogsActivity)** — প্রতি ইউজারে নতুন লাইন: Device model, brand, codename, manufacturer, product, Build ID, fingerprint, serial (from profile / auto per-user চিহ্নসহ) আর User agent। Identity হেডারের লাইন বদলানো হয়েছে: "Device model (real, NOT faked)" আর নেই — এখন লেখা "Device model: per-user fake from Patch 24", আর "Also NOT faked" তালিকায় এখনো আছে public IP, camera/mic/sensors, native model/CPU reads, native ro.* property reads, Firebase ID / advertising ID।

## সীমা (সৎ কথা)
- **কম্পাইল হয়নি এখানে** — GitHub Actions-ই কম্পাইল চেক; ফোনেও টেস্ট হয়নি।
- **Build ফিল্ড সরাসরি পড়া এখনো আসল** — Pine মেথড হুক করে, static-ফিল্ড পড়া নয়। `Build.MODEL` সরাসরি পড়া অ্যাপ আসল মডেল দেখে; SystemProperties দিয়ে পড়া অ্যাপ ভুয়া মান পায়। UA-র মডেল আর আসল Build.MODEL না মিললে সার্ভার ধরতে পারে। Client Hints (Sec-CH-UA-Model) নেটিভ থেকে আসে, UA হুক ঢাকে না।
- **নেটিভ পড়া ঢাকা হয়নি** — `__system_property_get` / `property_get` / ioctl হুক বসানো হয়নি (framework startup-এ চলে, global ফেক ক্লোন ভাঙতে পারে)। নেটিভে /proc/cpuinfo পড়লেও ভুয়া ফাইল রিডাইরেক্ট কাজ করে না (Java FileInputStream-ও একই সীমা — আগের arp/route ফেকের মতোই)। openat-এ dirfd != AT_FDCWD বাইপাস এখনো আছে।
- **UA-র সীমা** — Chrome ভার্সন ফোনের আসল WebView ভার্সন নয়, userId দিয়ে derived (major 120–135)। অ্যাপ `setUserAgentString(null)`/`("")` দিয়ে রিসেট করলে আসল default UA ফিরে আসে (abstract মেথড, intercept করা যায় না)। অ্যাপ নিজে custom UA সেট করলে ভুয়া UA overwrite হয়ে যায়।
- **rmnet-এ ccmni0 নেই** — vivo MediaTek হলে তার মোবাইল-ডেটা ইন্টারফেস আসল local IP দিতে পারে (Patch 25-এর প্রশ্ন)।
- **টেবিলে ৬টা ডিভাইস** — userId ৬ ব্যবধানে দুই ইউজার একই মডেল পায় (যেমন user 0 আর user 6); তবে তাদের ফিঙ্গারপ্রিন্ট আর সিরিয়াল তখনো আলাদা হয় (userId দিয়ে derived)। মডেলের বৈচিত্র্য বাড়াতে চাইলে টেবিলে সারি যোগ করতে হবে।
- **Per-field Generate মডেল না মিলিয়ে মেশাতে পারে** — মডেল ফিল্ড খালি বা হাতে লেখা থাকলে প্রতিটা ফিল্ডের Generate আলাদা random সারি থেকে মান নেয়; consistent সেট চাইলে ব্লকের Generate বাটন ব্যবহার করুন।
- **হাতে লেখা মান টেবিলের মানের সাথে হুবহু মিলে গেলে দেশ বদলে re-roll হয়ে যায়** (যেমন হাতে "Pixel 7a" লিখলে) — auto-বানানো না হাতে লেখা, চেনা যায় না। per-field Generate বাটন দিয়ে ফিরিয়ে আনা যায়। UA-র ক্ষেত্রেও একই — হাতে লেখা UA auto-আকৃতির (`Mozilla/5.0 (Linux; Android ... AppleWebKit/537.36 ...)`) হলে দেশ বদলে re-roll হয়ে যায়।
- **Firebase ID / GAID বানানো হয়নি** — কারণ NOT_DONE.md-এ আছে। GAID-র workaround আগের মতোই: ফোনের Settings → Google → Ads থেকে রিসেট করুন।
- **UA-র "; ভাষা" অংশ পুরনো Android UA-র আকৃতি** — নতুন Chrome UA-তে ভাষা থাকে না; এটা ইচ্ছা করে রাখা হয়েছে যাতে ভাষা/দেশ UA-তে দেখা যায়।

## Patch 24 টেস্ট করার তালিকা (ফোনে)
1. GitHub Actions-এ বিল্ড সবুজ হয় কিনা দেখুন (Bcore + app দুটোই)।
2. নতুন ইউজারে দেশ (যেমন JP) সিলেক্ট করুন — প্রোফাইলে ডিভাইস ব্লকের ৯টা ফিল্ড একসাথে ভরে কিনা, আর মডেল/ব্র্যান্ড/ডিভাইস পরস্পরের সাথে মেলে কিনা দেখুন।
3. Diagnostics Identity-তে দেখুন: Device model/brand/fingerprint/serial আর User agent লাইন আছে কিনা; একই দেশে আরেক ইউজার বানিয়ে দেখুন মানগুলো আলাদা কিনা (বিশেষ করে ফিঙ্গারপ্রিন্ট আর সিরিয়াল)।
4. প্রোফাইলে মডেল হাতে বদলে (যেমন "Pixel 7a") Save করুন — Diagnostics-এ সেই মডেল আর তার সাথে মিলিয়ে বদলে যাওয়া UA আসে কিনা দেখুন।
5. দেশ JP থেকে DE বদলে দেখুন: টেবিল-মান থাকা ডিভাইস ফিল্ড re-roll হয় কিনা, আর হাতে লেখা কোনো মান থাকলে সেটা অপরিবর্তিত থাকে কিনা।
6. ডিভাইস ব্লকের Generate বাটন চাপলে পুরো ব্লক একটা consistent ডিভাইসে বদলায় কিনা, আর হাতে লেখা মান থাকলে "Kept values typed by hand" টোস্ট আসে কিনা দেখুন।
7. ইঞ্জিন হুক বসার পর Meto চালিয়ে দেখুন: Hook audit-এ Build-সংক্রান্ত পড়ায় PROFILE আসে কিনা, আর Quick Start-এ নতুন অ্যাকাউন্ট আসে নাকি আগেরটা।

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

## Patch 23 — ভুল REAL লেবেল ঠিক + সাবস্ক্রিপশন এখন দেশ অনুযায়ী, প্রতি ইউজারে আলাদা (2026-12-03)

## কেন
Diagnostics #14 (iQOO, user 0, KR) দেখিয়েছিল ৩টা REAL — `getDefaultSubIdAsUser=1`, `getDefaultDataSubId=1`, `getActiveDataSubscriptionId=1`। আসলে লিক ছিল না: হুকগুলো `fakeSubscriptionId()` = 1 দেয়, আসল সার্ভিস ডাকেই না — কিন্তু HookAudit-এর classifier-এ ওই মেথডগুলোর case ছিল না, আর 1 খালি মানও নয় (0/-1-ই খালি), তাই PROFILE না লিখে REAL লিখেছিল। একই ভুল আগের getDhcpInfo-তেও ছিল। আর সাবস্ক্রিপশন id সব ইউজারে একই 1 ছিল — Patch 21/22-এর নিয়ম (প্রতি ইউজারে আলাদা মান) ভাঙছিল। এই প্যাচে classifier ঠিক করা হয়েছে, sub id প্রতি ইউজারে আলাদা করা হয়েছে, আর দেশ বদলালে সাবস্ক্রিপশনসহ সবকিছু নতুন দেশের হবে — হাতে লেখা মান কখনো মুছবে না।

## কী বদলানো হয়েছে
- **Classifier (HookAudit)** — `getDefaultSubId` / `getDefaultDataSubId` / `getDefaultSmsSubId` / `getDefaultVoiceSubId` / চারটা `*AsUser` ভ্যারিয়েন্ট / `getActiveDataSubscriptionId` / `getSubscriptionId` এখন PROFILE দেখায় শুধু যখন মান `fakeSubscriptionId()`-এর সমান — অন্য id এলে এখনো REAL দেখাবে (লিক ঢাকা পড়বে না)। `getActiveSubIdList` / `getSubId` PROFILE দেখায় `int[]{fakeSubscriptionId()}` হলে; `getActiveSubInfoCount` / `getActiveSubInfoCountMax` PROFILE দেখায় 1 হলে। `getSimStateForSubscriber`-এর 5 → PROFILE case আগের মতোই আছে।
- **Per-user sub id (VirtualUserSettings + ISubProxy)** — `fakeSubscriptionId()` এখন `1 + userId` (user 0 → 1, user 1 → 2)। no-arg signature আগের মতোই আছে, নতুন `fakeSubscriptionId(int userId)` overload যোগ হয়েছে। `createFakeSubscriptionInfo`-র তিনটা constructor (12/13/18-arg) এখন shared 1-এর বদলে এই id ব্যবহার করে — SubscriptionInfo-র id আর scalar হুকগুলোর id সবসময় মিলবে। `getActiveSubInfoCount`-এর 1 আগের মতোই আছে — ওটা একটা ভুয়া SIM-এর COUNT, id নয়।
- **প্রোফাইল UI (UserProfileActivity)** — Fake SIM অংশে নতুন Generate বাটন: বাছা দেশ থেকে ফোন নম্বর, IMSI (তাই ICCID-ও) আর অপারেটরের নাম আবার বানায়। হাতে লেখা মান থাকলে ছোঁয় না — আগে ফিল্ড খালি করতে হয়। বিবরণ (summary) এখন সবসময় ইঞ্জিনের getter থেকে বর্তমান মান দেখায় — per-user sub id, SIM state, ICCID, নম্বর, অপারেটর (নাম + কোড), দেশের ISO (ছোট হাতের, যেমন clones দেখে)। দেশ বদলালে, Generate চাপলে, আর হাতে এডিট করলেও বিবরণ সাথে সাথে বদলায়।
- **দেশ বদলের নিয়ম (সিদ্ধান্ত)** — দেশ OLD → NEW বদলালে চারটা stored ফিল্ড (ফোন নম্বর, IMSI, অপারেটরের নাম, স্ক্যান SSID) শুধু তখনই নতুন দেশ থেকে আবার বানানো হয়, যখন ওই ফিল্ডে এখনো OLD দেশের জন্য auto-বানানো মান আছে। হাতে লেখা মান কখনো overwrite হয় না। কেন shape test: ফোন/IMSI/স্ক্যান generator প্রতিবার নতুন random digit তোলে, তাই OLD দেশের exact মান আবার হিসাব করা যায় না — বদলে OLD দেশের auto *আকৃতি* চেনা হয় (ফোন = "+" + OLD dial code + ঠিক OLD digit সংখ্যা; IMSI = OLD MCC + "01" + 10 digit; অপারেটরের নাম = OLD দেশের টেবিলের নাম হুবহু; স্ক্যান = `<OLD>-<নাম>-<4 digit>`)। ভাষা, টাইমজোন আর লোকেশন আগের নিয়মেই আছে (শুধু খালি থাকলে ভরে)। প্রথমবার System default থেকে দেশ বাছলে শুধু খালি ফিল্ড ভরে — তখন কিছুই auto-বানানো প্রমাণ করা যায় না।
- **Diagnostics Identity (LogsActivity)** — "subscription id 1" লেখা এখন per-user id দেখায় (`fakeSubscriptionId(userId)`)।

## সীমা (সৎ কথা)
- **কম্পাইল হয়নি এখানে** — GitHub Actions-ই কম্পাইল চেক; ফোনেও টেস্ট হয়নি।
- **`isActiveSubId` এখনো ঠিক হয়নি** — ফলাফল শুধু true/false, কোন sub id জিজ্ঞেস করা হয়েছে classifier জানে না (`record()`-এ args যায় না)। তাই true এখনো REAL দেখাবে, false FAKE। ঠিক করতে `record()`-এর signature বদলে args পাঠাতে হবে — পরের প্যাচের কাজ (NOT_DONE.md দেখুন)।
- **হাতে লেখা মান পুরনো auto আকৃতির সাথে হুবহু মিলে গেলে দেশ বদলে regenerate হয়ে যায়** — চেনা যায় না বলে। মানগুলো এডিট করা যায় আর per-field Generate বাটন আছে, তাই ফিরিয়ে আনা যায়।
- **বিবরণে ফোন খালি থাকলে "(none)" দেখায়** — derived নম্বরের parameterised getter নেই, আর UI-তে derivation ডুপ্লিকেট করা হয়নি। ICCID-তে derived মান ঠিকই দেখায়।
- **sub id-র সংখ্যা আসল sub id-র সাথে মিলে যেতে পারে** (যেমন user 1 → 2, আসল ফোনেও sub id 2 থাকতে পারে) — কিন্তু এতে লিক ঢাকা পড়ে না: মানটা হুকই দেয় (আসল সার্ভিস ডাকা হয় না), আর হুক ফেল করলে -1 ফেরে (FAKE), আসল মান নয়।
- **অপারেটরের নাম বনাম numeric কোডের অমিল (১৪টা দেশ)** আগের মতোই আছে (Patch 22 দেখুন)।

## Patch 23 টেস্ট করার তালিকা (ফোনে)
1. GitHub Actions-এ বিল্ড সবুজ হয় কিনা দেখুন (Bcore + app দুটোই)।
2. Diagnostics-এ Meto চালিয়ে দেখুন: `getDefaultSubIdAsUser` / `getDefaultDataSubId` / `getActiveDataSubscriptionId` এখন PROFILE দেখায় কিনা (আগে REAL ছিল)।
3. নতুন ইউজার (user 1) বানিয়ে দেখুন: Identity-তে Fake SIM-এর subscription id 2 আসে কিনা, আর audit-এ sub id মেথডগুলো PROFILE থাকে কিনা।
4. প্রোফাইলে দেশ JP থেকে DE বদলে দেখুন: ফোন (+81 থেকে +49), IMSI (440 থেকে 262), অপারেটরের নাম (SoftBank থেকে Telekom), স্ক্যান SSID (JP- থেকে DE-) নতুন দেশের হয় কিনা; আর হাতে লেখা কোনো মান থাকলে সেটা অপরিবর্তিত থাকে কিনা।
5. Fake SIM-এর Generate বাটন চাপলে ফোন/IMSI/অপারেটরের নাম বাছা দেশ থেকে আবার বানায় কিনা, আর হাতে লেখা মান থাকলে "Kept values typed by hand" টোস্ট আসে কিনা।

## Patch 22 — খালি মানগুলো দেশ অনুযায়ী ভরে দেওয়া (2026-12-02)

**হটফিক্স (2026-12-03):** প্রথম GitHub Actions বিল্ডে ১টাই এরর — `ScanResult()`-র no-arg constructor SDK 28-এ public নয় (`IWifiManagerProxy.java:175`), তাই `new ScanResult()` কম্পাইল হয়নি। এখন `ScanResult.class.getDeclaredConstructor()` + `setAccessible(true)` দিয়ে বানানো হয় — কোডবেসে CellIdentityGsm / LinkProperties-এ একই প্যাটার্ন আগেই আছে। ফোনে reflection না খুললে স্ক্যান আগের মতো খালি আসবে (ক্র্যাশ নয়, আসল স্ক্যান নয়)। বাকি Patch 22-এর সবকিছু প্রথম বিল্ডেই কম্পাইল হয়েছিল।

## কেন
Diagnostics #11/#12 (iQOO, Android 16) আর #13 (vivo, Android 15) প্রমাণ করেছে হুকগুলো কাজ করে — Hook audit-এ 0 REAL লিক, সব PROFILE/FAKE। কিন্তু কয়েকটা জিনিস এখনো খালি আসতো: SIM/সাবস্ক্রিপশন (-1), Wi-Fi স্ক্যান (খালি), সেভ করা নেটওয়ার্ক (খালি), Bluetooth bonded ডিভাইস (খালি), অপারেটরের নাম ("")। আর খালি মানগুলোও নিজেই একটা পরিচয় — প্রতিটা ক্লোনে একইরকম খালি বলে সার্ভারের চোখে সব ক্লোন একই "ডিভাইস" (SIM নেই, স্ক্যান নেই, Bluetooth নেই)। Meto Quick Start-এ "the device info is not reported" লিখে তারপর আগের অ্যাকাউন্ট ফিরিয়ে দেয় — ডিভাইস তথ্য না পেয়েও অ্যাকাউন্ট মেলায়। এই প্যাচে খালি জায়গাগুলো দেশ অনুযায়ী ভুয়া মানে ভরে দেওয়া হয়েছে, যাতে ক্লোন একটা আসল, আলাদা ডিভাইসের মতো দেখায়। সব মান দেশ থেকে আসে (প্রোফাইলের দেশ সিলেক্ট করলেই), একই দেশের দুই ইউজারেও আলাদা হয় (userId দিয়ে derived), আর Diagnostics-এ সব দেখা যায়।

## কী বদলানো হয়েছে
- **ভুয়া SIM (ISubProxy)** — ক্লোনের এখন একটা SIM আছে: subscription id 1, slot 0, SIM READY (state 5), ডিফল্ট সাবস্ক্রিপশন -1-এর বদলে 1, `getActiveSubscriptionInfoList` / `getAvailableSubscriptionInfoList`-এ একটা `SubscriptionInfo` (প্রোফাইলের ICCID, ফোন নম্বর, অপারেটর কোড+নাম, দেশ)। `SubscriptionInfo`-র কোনো public constructor SDK 28-এ নেই, তাই শুধু reflection দিয়ে বানানো হয় (12-arg, তারপর 13-arg, তারপর 18-arg — তিনটেই না মিললে আগের খালি আচরণে ফিরে যায়, ক্র্যাশ নয়, আসল মান নয়)।
- **অপারেটরের নাম** — ৩৩টা দেশের টেবিল (`VirtualUserSettings.operatorAlphaName()`): JP SoftBank, DE Telekom, US T-Mobile, GB EE, ES Movistar, TH AIS ইত্যাদি। `getSimOperatorName` / `getNetworkOperatorName` আর `gsm.operator.alpha` / `gsm.sim.operator.alpha` এখন এই নাম দেয় (আগে "" আসতো)।
- **ফোন নম্বর** — `effectiveLine1Number()`: প্রোফাইলের নম্বর থাকলে সেটা, না থাকলে দেশের ডায়াল কোড + userId দিয়ে derived নম্বর (৩৩টা দেশের ফরম্যাট প্রোফাইল স্ক্রিনের টেবিলের সাথে মিলিয়ে যাচাই করা)।
- **Wi-Fi স্ক্যান + সেভ করা নেটওয়ার্ক (IWifiManagerProxy)** — `getScanResults`-এ এখন ৩টা ভুয়া নেটওয়ার্ক (প্রোফাইলের SSID প্রথমে, বাকি দুটো দেশ-কোড দিয়ে derived, যেমন `JP-Home-XXXX`; BSSID প্রতি ইউজারে আলাদা), `getConfiguredNetworks` / `getPrivilegedConfiguredNetworks`-এ একটা ভুয়া সেভ করা নেটওয়ার্ক (প্রোফাইলের SSID)।
- **Bluetooth bonded ডিভাইস (IBluetoothProxy + IBluetoothManagerProxy)** — `getBondedDevices`-এ এখন একটা ভুয়া ডিভাইস (প্রোফাইলের ডিভাইস নাম + derived MAC)। `getRemoteDevice` public API দিয়ে বানানো হয়, না পারলে hidden constructor reflection, তারপরও না পারলে আগের খালি আচরণ।
- **No-profile পথ বন্ধ (অ্যাসেম্বলি ফিক্স)** — প্রোফাইল না থাকলেও এখন আসল অপারেটর/দেশ আর যায় না: numeric কোড per-user IMSI থেকে derived (001 + per-user digits), নাম "" , দেশ ""। আগে এই পথে আসল মান pass-through হতো (Patch 21-এর ডিজাইন) — Patch 22-এ সেটা বদলে গেছে।
- **Hook audit classifier (HookAudit)** — ভরা মানগুলো PROFILE দেখায়, REAL নয়: subscription লিস্ট/একক (ICCID/অপারেটর কোড দিয়ে মেলানো), স্ক্যান/সেভ করা নেটওয়ার্ক (SSID/BSSID দিয়ে), bonded ডিভাইস (MAC দিয়ে), অপারেটরের নাম, SIM state 5 → PROFILE। সাথে pending hotfix 2: `getDhcpInfo`-র case যোগ করা হয়েছে (প্রোফাইলের IP দিয়ে মেলানো) — আগের ভুল REAL লেবেল আর আসবে না। পুরনো "getDhcpInfo-র হুক নেই" কমেন্টও ঠিক করা হয়েছে।
- **Diagnostics Identity (LogsActivity)** — এখন দেখায়: Fake SIM (READY, id 1, ICCID, নম্বর, অপারেটর নাম+কোড, দেশ), Wi-Fi স্ক্যান লিস্ট (SSID + BSSID, দেশসহ), সেভ করা নেটওয়ার্ক, bonded Bluetooth ডিভাইস (নাম+MAC, দেশসহ), অপারেটর নাম+কোড একসাথে। ফোন নম্বরের লাইনেও এখন derived নম্বর দেখায়।
- **প্রোফাইল UI (UserProfileActivity + VirtualProfileStore + BlackBoxLoader)** — অপারেটরের নাম এডিট করা যায় (Generate বাটনে দেশ থেকে ভরে), Wi-Fi স্ক্যান নেটওয়ার্ক এডিট করা যায় (কমা দিয়ে আলাদা SSID), fake-SIM-এর বিবরণ read-only দেখায়। দেশ সিলেক্ট + Generate সব ফিল্ড ভরে, হাতে বসানো মান কখনো overwrite করে না (আগের নিয়ম)।

## সীমা (সৎ কথা)
- **কম্পাইল হয়নি এখানে** — GitHub Actions-ই কম্পাইল চেক; ফোনেও টেস্ট হয়নি।
- **বিজ্ঞাপন ID (GAID) ভরা যায় না** — GMS-এর দরজা বন্ধই আছে। ফোনের Settings → Google → Ads → Reset advertising ID দিয়ে বদলানো যায় (ব্যবহারকারী এভাবেই বদলান)।
- **অপারেটরের নাম বনাম কোড, ১৪টা দেশে মেলে না** — numeric কোড সব দেশে MCC+"01", কিন্তু নাম সবচেয়ে বড় ক্যারিয়ারের (যেমন JP-তে SoftBank নাম, কোড 44001; US-তে T-Mobile নাম, কোড 31001)। ১৯টা দেশে দুটো একই ক্যারিয়ারকে বোঝায়, ১৪টায় নয়। ঠিক করতে দেশ-অনুযায়ী MNC টেবিল লাগবে, যা শেয়ার করা numeric কোড বদলে দিত — এই প্যাচে করা হয়নি (NOT_DONE.md দেখুন)।
- **`GetConnectionInfo`-র SSID এখনো "BlackBox_Wifi"** — প্রোফাইলে SSID না থাকলে। স্ক্যান SSID এখন derived, কিন্তু connection-info SSID-টা আগের মতোই।
- **SubscriptionInfo reflection** — 12/13/18-arg তিনটে চেষ্টা করা হয়; সব ফেল করলে SIM হুকগুলো চুপচাপ আগের খালি আচরণে ফিরে যায় (Diagnostics-এ তখন FAKE দেখাবে, ক্র্যাশ হবে না)।
- **প্রোফাইল UI-র নতুন অংশগুলো programmatic** — layout XML / strings.xml ছোঁয়া হয়নি, তাই লেবেলগুলো Kotlin-এ লেখা স্ট্রিং। কাজ করে, তবে পরে XML-এ নেওয়া উচিত।
- **এই প্যাচ প্রমাণ করে না Meto-র অ্যাকাউন্ট লিংকই খালি মান ছিল** — শেয়ারড স্টোরেজের টোকেন / IP এখনো সন্দেহভাজন। ইনস্টলের পর ফোনে টেস্ট করে দেখতে হবে (নিচে)।

## Patch 22 টেস্ট করার তালিকা (ফোনে)
1. GitHub Actions-এ বিল্ড সবুজ হয় কিনা দেখুন (Bcore + app দুটোই)।
2. নতুন APK ইনস্টল করে একটা নতুন ইউজারে JP প্রোফাইল বানান — Diagnostics Identity-তে দেখুন: Fake SIM READY, ICCID/নম্বর/SoftBank (44001) আছে কিনা; Wi-Fi স্ক্যানে `JP-Home-XXXX` ধরনের ৩টা SSID; bonded Bluetooth-এ একটা ডিভাইস।
3. একই দেশে (JP) আরেক ইউজার বানান — Android ID, IMSI, ফোন নম্বর, SSID, BSSID আলাদা কিনা দেখুন।
4. প্রোফাইল ছাড়া ইউজারে Meto চালান — Hook audit-এ operator/numeric derived (001xx) দেখায় কিনা, আসল অপারেটর যায় কিনা।
5. Meto-তে Hook audit ট্যাব খুলে দেখুন — ভরা মানগুলো PROFILE লেখা কিনা (REAL নয়); `getDhcpInfo` আর REAL লেখা কিনা (লেখা উচিত নয়)।
6. Meto Quick Start দিন — নতুন অ্যাকাউন্ট আসে নাকি আগেরটা। নতুন এলে খালি-মানই লিংক ছিল; আগেরটা এলে শেয়ারড স্টোরেজ/IP টেস্ট (ফাইল ম্যানেজারে Meto-র পড়ে থাকা ফাইল খোঁজা) করুন।

## Patch 21 হটফিক্স — বিল্ড ফেলের ফিক্স (2026-12-02)

## কেন
প্রথম Patch 21 বিল্ড GitHub Actions-এ `:Bcore:compileDebugJavaWithJavac`-এ ফেল করেছে — ১৮টা Java কম্পাইল এরর। কারণ একটাই: Bcore SDK 28-এর stub দিয়ে কম্পাইল হয়, আর Patch 19/20/21-এর কোডে ফ্রেমওয়ার্কের এমন API ব্যবহার করা হয়েছিল যা ওই stub-এ নেই (লুকানো / hidden API)। রানটাইমে (ফোনে) এগুলো আছে, কিন্তু কম্পাইলার সেগুলো দেখতে পায় না। আমার ভুল — AOSP সোর্স দেখে লেখা হয়েছিল, stub দেখে নয়।

## কী বদলানো হয়েছে
- **ParceledListSlice (৫টা এরর):** `new ParceledListSlice<>(...)` বাদ — ক্লাসটাই stub-এ নেই। খালি slice এখন `ParceledListSliceCompat.create(...)` দিয়ে বানানো হয় (এই কোডবেজে আগে থেকেই আছে — IPackageManagerProxy/INotificationManagerProxy একইভাবে ব্যবহার করে)। HookAudit-এর `instanceof` চেকও mirror দিয়ে (`ParceledListSliceCompat.isParceledListSlice` + `BRParceledListSlice.get(...).getList()`)।
- **LinkProperties (৬টা এরর):** কপি কনস্ট্রাক্টর, `LinkAddress(InetAddress, int)`, `setLinkAddresses`/`setDnsServers`/`setRoutes`, `RouteInfo(IpPrefix, ...)` — সবই stub-এ লুকানো। এখন reflection দিয়ে ডাকা হয় (৬টা ছোট helper); কোনোটা ফেল করলে আগের মতোই null ফেরে — আসল IP কখনো যায় না।
- **MediaDrm PROPERTY_SYSTEM_ID (২টা এরর):** কনস্ট্যান্টটা stub-এ লুকানো — `"systemId"` লিটারাল দিয়ে বদলানো হয়েছে (একই মান)।
- **CellIdentityGsm (১টা এরর):** `BRCellIdentityGsm.get()._new()` mirror টাইপ ফেরায়, আসল `android.telephony.CellIdentityGsm`-এ বসে না। একই লুকানো no-arg কনস্ট্রাক্টর এখন সরাসরি reflection দিয়ে ডাকা হয় — আসল অবজেক্ট মেলে; ফিল্ড সেট করা আগের মতোই mirror দিয়ে।

## সীমা (সৎ কথা)
- এখানে কম্পাইল করা হয়নি — GitHub Actions বিল্ডই আসল পরীক্ষা। Bcore-এর ১৮টা এররই এই ফিক্সে ধরা হয়েছে, কিন্তু app মডিউল (Kotlin) এখনো কম্পাইল হয়নি — সেখানে ফেল করলে আবার লগ পাঠাবেন।
- reflection দিয়ে ডাকা hidden মেম্বার কোনো রানটাইমে ব্লক হলে fail-safe আছে (LinkProperties null, CellIdentity fallback) — অ্যাপ ক্র্যাশ করবে না, তবে সেই ফেকটা কাজ করবে না।

## Patch 21 — Audit 7-এর বাকি ক্রিটিক্যাল ফাঁক বন্ধ + দেশ সিলেক্টে সব ফিল্ড অটো-ফিল (2026-12-02)

## কেন এই প্যাচ
Audit 7-এ যে ক্রিটিক্যাল ফাঁকগুলো ছিল, তার বেশিরভাগই এই প্যাচে বন্ধ করা হলো। সবচেয়ে বড়টা: খালি প্রোফাইলে বা fixed মানের কারণে আসল তথ্য বা সব ইউজারে একই মান চলে যেত। এখন প্রতিটা ইউজারের আলাদা derived মান যায় — আর দেশ সিলেক্ট করলে প্রোফাইলের সব ফিল্ড একসাথে ভরে যায়, অ্যাপ ঠিক সেই মানগুলোই পায়।

## কী বদলানো হয়েছে
- **প্রতি-ইউজার derived fake:** Android ID, IMEI, MEID, IMSI, MAC, local IP, SIM serial — আর সব ইউজারে একই fixed মান নয়। প্রতিটা ইউজারের আলাদা মান (userId + host package থেকে MD5 দিয়ে তৈরি; IMEI/IMSI ১৫ ডিজিট, Luhn-সঠিক — ১০০০ স্যাম্পলে যাচাই করা)। প্রোফাইলে মান সেট করা থাকলে সেটাই যায়, না থাকলে derived মান যায় — আসল মান আর যায় না।
- **অপারেটর:** প্রোফাইল থাকলে ৬টা gsm.* কী-তে আসল অপারেটর আর কখনো যায় না — দেশ থাকলে MCC+01 (৩৩ দেশের তালিকার বাইরের দেশে 00101), দেশ না থাকলে "" (SIM নেই মনে হয়)। প্রোফাইল একেবারেই না থাকলে আগের মতো আসল মান যায়।
- **আসল local IP-র পথ বন্ধ:** DhcpInfo, LinkProperties, NetworkInterface.getInetAddresses() — সব এখন প্রোফাইলের IP-ই দেয়; WifiInfo-র IP-র সাথেও মিলে যায়। WifiInfo-র MAC-ও এখন derived (আগে fixed `ac:62:5a:82:65:c4` যেত)।
- **Widevine getPropertyString (systemId), wlan1/p2p0/eth0 MAC, /sys + /proc/net/arp ও /proc/net/route ফেক ফাইল** — ফাইলে পড়লেও প্রোফাইলের মানই মিলবে।
- **লোকেশন:** RemoveUpdates/RequestLocationUpdates ফিক্স; দেশ বদলালে আগের CLOSE অ্যাপও নতুন default লোকেশনে যায় (আগে আসল GPS-এ থেকে যেত)।
- **ক্লিপবোর্ড এখন প্রতি ইউজারে আলাদা,** খালি থেকে শুরু, হোস্টের ক্লিপবোর্ড ছোঁয় না।
- **host fall-through বন্ধ:** startService/resolveIntent/resolveService-এ স্পষ্ট টার্গেট virtual-এ না মিললে আর হোস্টে যায় না (GMS / Advertising ID / Install Referrer-এর দরজা বন্ধ)।
- **দেশ সিলেক্ট:** খালি সব ফিল্ড ভরে — ফোন, IMSI, ভাষা, টাইমজোন, লোকেশন, ডিভাইস নাম, স্ক্রিন, local IP, SSID (নতুন Generate বাটনসহ); হাতে লেখা মান কখনো ওভাররাইট হয় না।
- **ছোট ফিক্স:** v2 ব্যাকআপ আর restore হয় না; fresh uninstall-এ প্রোফাইল সেটিংসও মোছে; ব্যাকআপে shared ফোল্ডার (media/obb/sdcard); clear-data ফেল করলে আর "Data cleared" বলে না; ডিসপ্লে/লোকেল/জব হুক দৃঢ় করা; হুক ফেল করলে লগসহ আসল কলে fallback (অ্যাপ ক্র্যাশ করে না)।

## ইচ্ছা করে বদলানো আচরণ
- প্রোফাইল থাকলে operator/country/IMSI/MAC/IP/Android ID হুকে আর আসল মান যায় না (আগে খালি প্রোফাইলে আসল যেত)।
- Pictures এখন প্রতি ইউজারে আলাদা — আগে Java I/O হোস্টের Pictures দেখতো আর নেটিভ per-user দেখতো; দুই লেয়ার এখন একমত।
- startService/resolve* এখন অজানা স্পষ্ট টার্গেটে null দেয় (আগে হোস্টে যেত)।
- PendingIntent-ভিত্তিক লোকেশন আপডেট fake ON থাকলে আর আসে না (আগে আসল GPS যেত)।

## সীমা (সৎ কথা)
- এখানে কম্পাইল করা হয়নি — GitHub Actions বিল্ডই আসল পরীক্ষা, ফোন টেস্ট ছাড়া কোনো আচরণ নিশ্চিত নয়।
- same-UID ছিদ্র বন্ধ করা যায়নি — নিরাপদ নিয়ম নেই (ইঞ্জিনের নিজের পড়া একই প্রসেসে চলে); NOT_DONE-তে কারণ লেখা আছে।
- WebView User-Agent, সেন্সর, নেটিভ Build//proc, Play Integrity — আগের মতোই ফেক করা যায় না।
- হুক ফেল করলে এখন আসল কলে fallback হয় — অ্যাপ বাঁচে, কিন্তু সেটা Hook audit-এ REAL হিসেবে দেখা যাবে (এটাই উদ্দেশ্য: চোখে পড়বে)।
- `getSubscriptionId(int)` নাম AOSP জ্ঞান থেকে নেওয়া — ভুল নাম হলে শুধু ম্যাচ করবে না, ক্র্যাশ করবে না।

## Patch 20 — Hook audit Diagnostics: অ্যাপ কী চাইলো আর কী পেলো (2026-12-02)

## কেন এই প্যাচ
Diagnostics-এ শুধু প্রোফাইলের মান দেখা যেত — অ্যাপ আসলে কোন API
ডাকলো, আর কী ফেরত পেলো (প্রোফাইলের ভুয়া মান নাকি আসল মান),
সেটা দেখা যেত না। এই প্যাচে Diagnostics-এ নতুন "Hook audit"
ট্যাব যোগ হয়েছে: প্রতি ক্লোন অ্যাপে কোন identifier API ডাকা
হলো, কী ফেরত গেল, সফল (আসল কিছু যায়নি) নাকি ব্যর্থ (আসল মান
লিক করেছে) — সব এক জায়গায়। শুধু রেকর্ড করা হয়েছে; কোনো হুকের
ফেরত মান বদলানো হয়নি।

## কী বদলানো হয়েছে
- নতুন HookAudit.java (Bcore, `top.niunaijun.blackbox.app`) —
  কেন্দ্রীয় রেকর্ডার। dispatcher (ClassInvocationStub) থেকে সব
  binder হুকের কল এক জায়গায় রেকর্ড করে; ৬৫টি identity API-র
  তালিকা (Audit 7 §2 — টেলিফনি, IPhoneSubInfo, ISub, Wi-Fi,
  ব্লুটুথ, লোকেশন)। প্রতিটা কল classify করে: PROFILE (প্রোফাইলের
  ভুয়া মান), FAKE (খালি/ফিক্সড ভুয়া মান), REAL (আসল মান লিক),
  EMPTY (null — কিছু যায়নি), BY_DESIGN (ইচ্ছা করে আসল মান),
  ERROR (কল throw করেছে), PASSTHROUGH (Pine/Settings-এ ফেক
  বসানো হয়নি)। একই (ইউজার, অ্যাপ, API) বারবার ডাকলে শুধু
  প্রথমবার আর source বদলালে লেখে (নইলে লগ ভরে যেত)। ফাইল:
  filesDir/diagnostics/hook-audit.log, 2 MB-এ rotate
  (AppLogger-এর মতো)। record()/recordPine() কখনো throw করে
  না, কখনো ব্লক করে না — context/filesDir না থাকলে চুপচাপ
  ফিরে যায়।
- ClassInvocationStub.java — invoke()-এ finally-তে রেকর্ড;
  আসল মেথড/হুকের সব return/throw পথ আগের মতোই আছে।
- BActivityThread.java — ৩ Pine হুকে recordPine (Widevine,
  wlan MAC, operator properties — শুধু ম্যাচ করা কলেই,
  হট পথে নয়)। SystemProviderStub.java — android_id /
  DEVICE_NAME intercept-এ recordPine (PROFILE নাকি
  PASSTHROUGH)।
- LogsActivity.kt — নতুন "Hook audit" ট্যাব (viewMode 3),
  নতুন লাইন আগে, ৫০০ লাইন ক্যাপ; export-এ `=== HOOK AUDIT ===`
  সেকশন (Identity-র পর); ফাইল না থাকলে খালি অবস্থা দেখায়।
  ৩ নতুন স্ট্রিং (en + zh-rCN + zh-rTW), apostrophe নেই।
- Classifier ঠিক করা (যাচাইয়ে ধরা) — খালি ParceledListSlice
  (scan/configured networks) এখন FAKE চেনে (আগে ভুল করে REAL
  দেখাতো); SIM_STATE_ABSENT (1) FAKE; md5(hostPkg) fallback
  (IMEI/MEID/IMSI-তে প্রোফাইল না থাকলে) FAKE।

## সীমা (সৎ কথা)
- হুক দিয়ে যায় না এমন পড়া (Build ফিল্ড, /proc, সেন্সর,
  নেটিভ system property) রেকর্ড হয় না — ওগুলো দেখা যায় না
  বলেই ফেকও করা যায় না।
- `getCurrentLocation`-এর মান listener দিয়ে যায়, return
  দিয়ে নয় — তাই audit লাইনে EMPTY দেখাবে (আসল লিক হয়নি,
  সেটাই আসল কথা); PROFILE দেখাবে না।
- audit ফাইলে আসল identifier থাকতে পারে (লিক দেখানোর
  জন্যই) — ফাইল private diagnostics ফোল্ডারে থাকে, শুধু
  user Diagnostics export করলে বাইরে যায়।
- classification মান-ভিত্তিক: ফেরত মান প্রোফাইলের মানের
  সাথে মিললেই PROFILE; disabled হুক আসল মান দিলে REAL
  দেখাবে (হুক আছে কিন্তু বন্ধ — সেটাও লিকই)।
- `getDhcpInfo` / `getSingleScanResults` তালিকায় আছে কিন্তু
  হুক নেই — dispatcher ডাকলে তবেই রেকর্ড হবে; এখনো ডাকা
  হয় না।
- ফোনে যাচাই হয়নি; GitHub Actions বিল্ডই কম্পাইলের যাচাই।
  বিল্ডের পর: Meto ক্লোন খুলে Diagnostics → Hook audit
  ট্যাবে লাইন আসে কিনা দেখুন; App log-ও (Patch 19 ফিক্স)
  একসাথে যাচাই করুন; export-এ HOOK AUDIT সেকশন আছে কিনা
  দেখুন।

## Patch 19 — Audit 7-এর মৃত ও ক্র্যাশ-করা হুক ঠিক করা (2026-12-02)

## কেন এই প্যাচ
Audit 7 (Clonelab-main__7.zip, Patch 18-এর কোড) লাইন বাই লাইন দেখে
পেয়েছে: ১৪০টি জিনিসের মধ্যে ১৮টা হুক আছে কিন্তু কোনোদিন চলে না,
আর ৫ জায়গায় হুক অ্যাপ ক্র্যাশ করে। এই প্যাচে শুধু সেই দুটোই ঠিক
করা হয়েছে — নতুন কোনো ফিচার নেই, UI/স্ট্রিং বদলানো হয়নি।

## কী বদলানো হয়েছে
- Wi-Fi (IWifiManagerProxy.java, IWifiScannerProxy.java) — সেভ করা
  নেটওয়ার্ক এখন `ParceledListSlice` ফেরত দেয় (খালি ArrayList-এ
  caller ClassCastException খেতো); `getScanResults` ভুল সার্ভিস
  ("wifiscanner") থেকে আসল জায়গায় (IWifiManagerProxy) সরানো
  হয়েছে — খালি slice ফেরত দেয়, তাই আশেপাশের আসল রাউটার আর
  দেখা যায় না; লোকাল IP রিফ্লেকশন ফেল করলে এখন লগে দেখা যাবে
  (আগে চুপচাপ আসল IP থেকে যেত)।
- সেল + লোকেশন (ITelephonyManagerProxy.java, ILocationManagerProxy.java) —
  fake location অন থাকলে `getCellLocation` আর null দেয় না, আসল
  সেলেও যায় না — ফেক সেল থেকে CellIdentityGsm বানিয়ে দেয় (সেল
  না থাকলে খালি identity, তাও null নয়); `getAllCellInfo` এখন
  খালি `List<CellInfo>` দেয় (আগে `List<BCell>` দিয়ে caller
  ClassCastException খেতো); `getLastLocation` / `getLastKnownLocation`
  লোকেশন না থাকলে null দেয় (আগে NPE); `getCurrentLocation` নতুন
  হুক — fake on থাকলে স্টোর করা ফেক লোকেশন listener-এ পৌঁছে দেয়,
  না থাকলে কিছুই করে না, আসল GPS-এ যায় না; `GetProviderProperties`
  আর আসল মেথড দুবার ডেকে ফেকটা ফেলে দেয় না।
- জব (IJobServiceProxy.java) — API 34-এ schedule/enqueue/cancel-এ
  `namespace` প্রথম আর্গুমেন্ট এসেছে বলে `args[0]`-তে JobInfo খুঁজে
  প্রতিটা জব কলে ClassCastException হতো; এখন API লেভেল দেখে
  `args[1]` (৩৪+) বা `args[0]` (৩৩-) থেকে নেওয়া হয়, আর
  `cancelAllInNamespace` হুক যোগ হয়েছে। Patch 10-এর null-JobInfo
  আচরণ (RESULT_FAILURE) অক্ষত।
- অপারেটর (BActivityThread.java) — TelephonyManager অপারেটর/
  দেশ SystemProperties (`gsm.*operator*`) থেকে পড়ে বলে Patch 11-এর
  ৬টা হুক কোনোদিন চলেনি। নতুন Pine হুক `fakeOperatorProperties()`
  `SystemProperties.get()`-এর দুটো ওভারলোডেই বসে: প্রোফাইলের দেশ
  থাকলে operator code (MCC+MNC), operator নাম "" আর দেশ
  (ছোট হাতের) দেয়; প্রোফাইলে না থাকলে আসল মানই যায়। অন্য কোনো
  কী-তে হাত দেওয়া হয় না। মৃত ITelephonyManagerProxy হুকগুলো
  যেমন ছিল তেমনই আছে (ক্ষতিকর নয়)।
- IPhoneSubInfo + ISub (IPhoneSubInfoProxy.java, ISubProxy.java) —
  IMSI/ICCID/ফোন নম্বর/IMEI/MEID এখন আসল লেয়ার
  (IPhoneSubInfo)-এ হুক করা হয়েছে, একই ফেক নিয়মে; ISub-এ
  `getAvailableSubscriptionInfoList` সহ ১৩টা নতুন হুক — ক্লোন
  এখন কোনো সাবস্ক্রিপশনই দেখায় না (Wi-Fi-শুধু ডিভাইসের মতো)।
  `getSubId`-এর রিটার্ন int[] বলে -1-এর বদলে খালি int[] দেওয়া
  হয়েছে (নইলে ক্র্যাশ করত)।
- ব্লুটুথ (IBluetoothProxy.java নতুন + HookManager.java) — নতুন
  প্রক্সি আসল "bluetooth" সার্ভিসে: `getBondedDevices` খালি,
  `getAddress` 02:00:00:00:00:00, `getName` প্রোফাইলের ডিভাইস
  নাম (না থাকলে "Android")। ম্যানেজার প্রক্সির মৃত
  getBondedDevices হুক যেমন ছিল তেমনই আছে।
- App log (AppLogger.kt, এক লাইন) — `initialize()` এখন পাওয়া
  base context-টাই রাখে (`context.applicationContext` নয়, সেটা
  attachBaseContext-এ null থাকে বলে সব লগ চিরকাল হারিয়ে যেত)।
  এই প্যাচের পর Diagnostics → App log-এ লাইন দেখা যাওয়া উচিত।

## সীমা (সৎ কথা)
- android-mirror-এ IWifiManager / IPhoneSubInfo / ISub /
  IJobScheduler-এর কোনো মেথড সিগনেচার নেই (শুধু Stub) — তাই
  নতুন হুকগুলোর নাম/সিগনেচার AOSP জ্ঞান + Audit 7 দিয়ে যাচাই
  করা হয়েছে, মিরর দিয়ে নয়। নাম-ভিত্তিক dispatch-এ ভুল নাম
  থাকলে হুকটা শুধু কোনোদিন মেলে না, ক্র্যাশ করে না।
- `getSingleScanResults` আবার যোগ করা হয়নি — Android 16-এর
  IWifiManager-এ সেটা আছে কিনা যাচাই করা যায়নি (মিররে নেই,
  ওয়েব সার্চেও AIDL পাওয়া যায়নি)।
- `fakeCellIdentity` এক কোণায় null দিতে পারে — mirror
  constructor আর পুরনো 4-int constructor দুটোই ফেল করলে
  (তখনই শুধু আগের NPE ফিরে আসে); ফোনে যাচাই করতে হবে।
- `SystemProperties.get` স্ট্যাটিক মেথড — Pine-এর আগের হুকগুলো
  সব instance মেথডের; স্ট্যাটিক হুক করতে না পারলে লগ লিখে
  আগের মতো পাস-থ্রু হবে, কিছু ভাঙবে না। অপারেটর/দেশ ভুল
  দেখালে এই হুকটাই প্রথম সন্দেহ।
- `getCurrentLocation`-এর ডেলিভারি সরাসরি binder কল
  (BLocationManagerService-এর মতো handler-এ পোস্ট করা নয়) —
  ফোনে যাচাই করতে হবে।
- IPhoneSubInfo-র injection বদলানো হয়নি — ServiceManager
  ক্যাশ থেকে সরাসরি "iphonesubinfo" নেওয়া caller-রা প্রক্সি
  এড়াতে পারে (বাকি ফাঁক)।
- এই প্যাচে Meto-র পুরনো অ্যাকাউন্টের মূল সন্দেহ (সার্ভারের
  IP/ইতিহাস/মডেল ফিঙ্গারপ্রিন্ট) ঠিক হয় না — সেটা কোডের
  বাইরে। ফোনে যাচাই না করে কোনো ফিক্স নিশ্চিত বলা যায় না;
  GitHub Actions বিল্ডই কম্পাইলের যাচাই।

## Patch 18 হটফিক্স (2026-12-02)
প্রথম বিল্ড GitHub Actions-এ রিসোর্স মার্জে ফেল করেছে — AAPT এরর, `strings.xml`-এর ১৬০ ও ১৬৪ নম্বর লাইনে (Patch 17-এর `user_profile_device_name_hint` আর `user_profile_screen_hint`) "unescaped apostrophe"। কারণ: ওই দুটো স্ট্রিংয়ে `phone's` / `app's`-এর আগে দুটো ব্যাকস্ল্যাশ (`\\'`) ছিল — AAPT-তে `\\` মানে একটা ব্যাকস্ল্যাশ, তারপর `'` থাকে খালি, তাই এরর। আমার ভুল — Patch 17-এর স্ট্রিং লেখার সময় ডাবল ব্যাকস্ল্যাশ ঢুকে গিয়েছিল, আর আমার স্ক্যান শুধু ঠিক আগের অক্ষরটা দেখতো বলে ধরা পড়েনি। ৩ জায়গাতেই একটা করে ব্যাকস্ল্যাশ (`\'`) করা হয়েছে, আর স্ক্যানও ঠিক করা হয়েছে (অ্যাপোস্ট্রফির আগে বিজোড় সংখ্যক ব্যাকস্ল্যাশ থাকলেই এস্কেপ ধরা হয়) — এখন ৩ ফাইলেই ০টা আনএস্কেপড অ্যাপোস্ট্রফি।

দ্বিতীয় বিল্ড আবার ফেল করেছে, এবার Java কম্পাইলে — `IDisplayManagerProxy.java`-তে `import android.view.DisplayInfo` "cannot find symbol" (৪টা এরর, সব একই কারণে)। কারণ: `DisplayInfo` হিডেন API — পাবলিক SDK-তে নেই, তাই import করা যায় না। আমার ভুল — Patch 17-এর স্ক্রিন হুকে সরাসরি টাইপটা ব্যবহার করেছিলাম। ঠিক করা হয়েছে: import তুলে দিয়ে ক্লাসটা নাম দিয়ে চেক করা হয় (`"android.view.DisplayInfo"`) আর ফিল্ডগুলো (logical/physical width/height/density, physicalXDpi/YDpi) রিফ্লেকশনে বসানো হয় — কোনো ফিল্ড কোনো ভার্সনে না থাকলে সেটা বাদ যায়, কল ভাঙে না। একই নামের `clonelab-patch18.zip` আবার দেওয়া হলো — আবার আনজিপ করে বিল্ড দিন।

## Patch 18 — লোকাল IP এখন প্রোফাইল থেকে Generate করা যায় + দেশ বাছলেই IP ও স্ক্রিন বসে (2026-12-01)

ব্যবহারকারী জিজ্ঞেস করলেন: লোকাল IP আর ব্লুটুথ কেন ফিক্সড? ব্লুটুথের উত্তর: Android নিজেই আসল ফোনে অ্যাপকে `02:00:00:00:00:00` দেয় (Android 6 থেকে সাধারণ অ্যাপ আসল ব্লুটুথ MAC পায় না), তাই ফিক্সড মানটাই সবচেয়ে স্বাভাবিক — ওটা বদলানো হয়নি। লোকাল IP-র উত্তর: প্রাইভেট IP কোনো ডিভাইসের পরিচয় নয়, তাই একটা ফিক্সড মানই যথেষ্ট ছিল — কিন্তু এখন চাইলে প্রোফাইল থেকে বদলানো যায়।

## কী বদলানো হয়েছে
- প্রোফাইলে নতুন "Local IP" ফিল্ড — টেক্সট + Generate বাটন। Generate দিলে র‍্যান্ডম `192.168.x.x` বসে। খালি থাকলে আগের ফিক্সড `192.168.1.100`-ই ব্যবহার হয়।
- দেশ বাছলে IP-ও অটো বসে: খালি থাকলে Generate হয়ে যায়। একই দেশ আবার বাছলেও খালি ফিল্ডগুলো (IP, স্ক্রিন, ডিভাইসের নাম...) ভরে যায় — তবে ফোন নম্বর আর IMSI আবার Generate হয় না।
- স্ক্রিন: দেশ বাছলে স্ক্রিন বসার কাজটা Patch 17-এই ছিল (System default থাকলে র‍্যান্ডম প্রিসেট) — এই প্যাচে সেটা একই দেশ আবার বাছলেও কাজ করে। স্ক্রিন স্পিনার + Generate বাটন দিয়ে বদলানো যায়।
- হুক: `IWifiManagerProxy.GetConnectionInfo` এখন প্রোফাইলের IP ব্যবহার করে (খালি বা ভুল হলে ফিক্সড ডিফল্ট)। `VirtualUserSettings.effectiveLocalIp()` একটাই নিয়ম — হুক আর Diagnostics দুটোই সেটা ব্যবহার করে, তাই Diagnostics-এ যা দেখায় ক্লোন ঠিক সেটাই রিপোর্ট করে।
- Diagnostics → Identity-তে Local IP লাইন এখন প্রোফাইলের মান দেখায় ("(from profile)" / "(fake default)")।
- ভ্যালিডেশন: শুধু প্রাইভেট IP নেওয়া হয় (`192.168.x.x`, `10.x.x.x`, `172.16-31.x.x`) — ভুল লিখলে সেভ হবে না। স্ট্রিং ইংরেজি + চীনা (সরল ও ঐতিহ্যবাহী) দুটোতেই যোগ করা হয়েছে।

## সীমা (সৎ কথা)
- প্রাইভেট IP-র কোনো দেশ নেই — তাই দেশ বাছলে IP "সেই দেশের" হয় না, শুধু র‍্যান্ডম প্রাইভেট IP বসে। সার্ভার যে দেশ দেখে সেটা পাবলিক IP (VPN-এর দেশ)।
- ব্লুটুথ অ্যাড্রেস আগের মতোই ফিক্সড `02:00:00:00:00:00` — এটাই Android আসল ফোনে অ্যাপকে দেয়, তাই কাস্টম মান বসালে বরং সন্দেহজনক দেখাতো।
- ফেক লোকাল IP LAN-এর কাজে (কাস্টিং, লোকাল প্লে) প্রভাব ফেলতে পারে — আগের মতোই।

## Patch 17 — বাকি ৯টা লিকও বন্ধ: Wi-Fi স্ক্যান, সেভ করা নেটওয়ার্ক, SIM, ডিভাইসের নাম, IP, ব্লুটুথ, /sys MAC, ফেক লোকেশন চালু + স্ক্রিন (2026-12-01)
Patch 16-এর পরও (ডেটা ক্লিয়ার + USA VPN অন) Meto
পুরনো অ্যাকাউন্টেই ঢুকছে — তাই পুরো প্রজেক্ট লাইন বাই
লাইন চেক করে ১১টা লিকের লিস্ট করা হয়। এর মধ্যে হুক
বানানো যায় ৬টা, অন্য উপায়ে করা যায় ৩টা, আর ২টা
একদম ফেক করা যায় না — এই প্যাচে ৯টাই করা হলো,
সাথে স্ক্রিন সাইজ/রেজুলেশনও।

**হুক (৬টা):**
- আশেপাশের Wi-Fi রাউটার — IWifiScannerProxy-তে
  getScanResults হুক: ক্লোন কোনো রাউটারই দেখে না
  (খালি লিস্ট), তাই বাড়ির রাউটারের BSSID/SSID আর
  লিক হয় না।
- সেভ করা Wi-Fi নেটওয়ার্ক — IWifiManagerProxy-তে
  getConfiguredNetworks হুক: ক্লোনের কোনো সেভ করা
  নেটওয়ার্ক নেই (খালি লিস্ট)।
- SubscriptionManager — নতুন ISubProxy (isub সার্ভিস):
  ক্লোনে কোনো সাবস্ক্রিপশন নেই — আসল ক্যারিয়ার,
  MCC/MNC 470, দেশ BD, নম্বর, ICCID আর আসে না।
- ডিভাইসের নাম — SystemProviderStub-এ
  Settings.Global.DEVICE_NAME হুক: প্রোফাইলের নাম,
  না থাকলে “Android” — আসল নাম (সাধারণত মডেল)
  আর আসে না।
- লোকাল IP — GetConnectionInfo হুকেই IP সেট করা:
  192.168.1.100 (ফিক্সড প্রাইভেট IP)। LAN ডিসকভারি
  (কাস্টিং, লোকাল গেম) ব্যবহার করা অ্যাপ এই IP-ই
  দেখবে — আসল IP আর নয়।
- ব্লুটুথ — নতুন IBluetoothManagerProxy: পেয়ার করা
  ডিভাইস নেই (খালি), অ্যাড্রেস 02:00:00:00:00:00,
  নাম প্রোফাইলের ডিভাইসের নাম।

**অন্য উপায়ে (৩টা):**
- ফেক লোকেশন চালু — হুক আগেই ছিল, শুধু বন্ধ ছিল:
  Meto Patch 5-এর আগে ইনস্টল হয়েছিল বলে তার
  প্যাটার্ন CLOSE_MODE-ই থেকে গেছে। এখন প্রোফাইল
  সেভ করলে ডিফল্ট লোকেশন থাকা সব অ্যাপের ফেক
  লোকেশন চালু হয় (CLOSE_MODE → OWN_MODE) — আগে
  ইনস্টল করা অ্যাপও। নিজের লোকেশন দেওয়া অ্যাপ আর
  GLOBAL_MODE অ্যাপ ছোঁয়া হয় না। **মনে রাখবেন:
  ডিফল্ট লোকেশন দিয়ে প্রোফাইল সেভ করলে ওই
  ইউজারের সব অ্যাপের ফেক লোকেশন চালু হয়ে যায় —
  কোনো অ্যাপ আসল লোকেশনে রাখতে চাইলে প্রোফাইল
  সেভের পর তার Fake Location মেনুতে গিয়ে CLOSE
  করে দিন।** ফেক লোকেশন চালু হলে সেল ইনফোও
  (GetCellLocation/GetAllCellInfo) আসল নয়, ফেক
  আসে।
- /sys-এর MAC ফাইল — Java হুক দিয়ে ফাইল পড়া ধরা
  যায় না, তাই native IO redirect রুল বসানো হয়েছে:
  /sys/class/net/wlan0/address পড়লে প্রোফাইলের
  MAC লেখা ফেক ফাইল পড়া হয় (BlackBoxLoader-এ
  প্রোফাইল লাগানোর সময় রুল বসে)।
- শেয়ার্ড স্টোরেজ — ডেটা ক্লিয়ার করলে এখন অ্যাপের
  নিজের শেয়ার্ড ফোল্ডারও মুছে যায় (Android/media/&lt;pkg&gt;,
  Android/obb/&lt;pkg&gt;, /sdcard/&lt;pkg&gt;) — টোকেন বা
  UUID ফাইল আর বেঁচে থাকে না। অন্য অ্যাপের ফোল্ডার
  ছোঁয়া হয় না।

**স্ক্রিন (নতুন):** প্রোফাইলে Screen size স্পিনার —
1080×2400 (420 dpi), 720×1600 (320 dpi), 1440×3200
(560 dpi), 1080×2340, 720×1520, আর System default
(আসল স্ক্রিন)। ক্লোনের মূল ডিসপ্লে এই মান দেখায়।
**সাবধান:** ফেক সাইজে অ্যাপের লেআউট একটু অন্যরকম
দেখাতে পারে (টেক্সট/আইকন ছোট-বড়) — কোনো অ্যাপের
UI খারাপ লাগলে স্ক্রিন System default-এ ফিরিয়ে
দিন।

**প্রোফাইলে নতুন ফিল্ড (কাস্টমাইজ + Generate):**
- Device name — টেক্সট + Generate (নিরপেক্ষ নাম:
  Android, My Phone ইত্যাদি — কোনো মডেলের নাম নয়)।
- Screen size — স্পিনার + Generate (র‍্যান্ডম
  প্রিসেট)।
- দেশ সিলেক্ট করলে আগের মতো ভাষা, টাইমজোন, ফোন,
  IMSI, ডিফল্ট লোকেশন (রাজধানী) বসে — আর ডিভাইসের
  নাম খালি থাকলে Generate হয়, স্ক্রিন System
  default থাকলে একটা প্রিসেট বসে। ভরা ফিল্ড
  ছোঁয়া হয় না, সবই এডিট করা যায়।
- Diagnostics → Identity-তে এখন নতুন মানগুলোও
  দেখা যায় (ডিভাইসের নাম, স্ক্রিন, স্ক্যান রেজাল্ট,
  সেভ করা নেটওয়ার্ক, সাবস্ক্রিপশন, ব্লুটুথ, লোকাল
  IP, /sys MAC) — আর “Also NOT faked” লাইনের
  পুরনো ভুল তথ্য (wlan MAC) ঠিক করা হয়েছে।

**যা এখনো ফেক করা যায় না (সত্যি কথা):** native
কোড সরাসরি system property থেকে মডেল পড়ে
(ro.product.model) — Java হুক দিয়ে ধরা যায় না;
আর CPU /proc + লাইভ সেন্সর ভ্যালু। তবে এগুলো
মডেল-লেভেল — প্রতিটা iQOO I2302T-তেই একই, একা
একটা ডিভাইস চেনা যায় না এগুলো দিয়ে।

**ফোনে টেস্ট:** এই প্যাচে বিল্ড করুন → FI বা DE
প্রোফাইল খুলে দেশ আবার সিলেক্ট করুন (ডিভাইসের
নাম + স্ক্রিন ভরে যাবে) → Save → Meto ক্লোনের
ডেটা ক্লিয়ার করুন → পুরো বন্ধ করে আবার খুলুন →
Quick Start। Diagnostics → Identity-তে নতুন
মানগুলো মিলিয়ে দেখুন। নতুন অ্যাকাউন্ট চাইলে তবেই
কাজ করেছে।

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

## Patch 137 ধাপ ১ — host-code exemption + un-creatable sink (2026-12-30)
- আগে: Patch136 scope sink guest process-এ CloneLab host-code-এর নিজের লেখাও (diagnostics/HookHealth/Gate marker/audit/watchdog) আটকাত; sink guest data dir-এর ভেতরে থাকায় mkdirs সেটাকে directory বানিয়ে ফেলত, তারপর সব blocked পথে exists()=true (chook_disable মিথ্যা true হয়ে libc/native hook বন্ধ) আর FileWriter নীরবে ব্যর্থ হত।
- এখন: (1) sink-bound পথে stack check — প্রথম non-framework caller trusted CloneLab frame (top.niunaijun.blackbox.* / com.clonelab.app.*) হলে original path, guest/Xposed caller হলে sink-ই। Path whitelist নেই। (2) sink /dev/null/.patch137-blocked — mkdir/open/stat সব ব্যর্থ, exists কখনো true নয়; native mirror-এ একই string setIOScope দিয়ে যায়। পুরনো .patch136-blocked/ directory ফোনে থেকে যেতে পারে, এখন inert। (3) HookHealth/HookAudit লেখা ব্যর্থ হলে process-এ একবার logcat লাইন।
- ফাইল: IOCore.java, HookHealth.java, HookAudit.java (+ এই ডক দুটো)। vcam ছোঁয়া হয়নি। ANR fix-এর দাবি নেই — exact stall line অপ্রমাণিত, পরের ধাপে stack dump।
- যাচাই: extracted logic test PASS (guest direct/FileUtils exemption পায় না, host পায়, sink exists/mkdir/mkdirs false)। Full compile হয়নি (Android SDK নেই) — GitHub Actions green-ই compile প্রমাণ।

## Patch 137 ধাপ ২–৭ (2026-12-30)
- ধাপ ২ ANR নির্ণয়: Patch117 stage marker (initProcess/bind-start/hooks-installed ইত্যাদি) এখন Diagnostics OFF থাকলেও logcat-এ যায়, file append gated-ই; main-thread stall dump (2s/4s) logcat-এ main-only, full dump gated। Gate.entered/eligible/passed logcat-এ একবার করে। Flood নয়।
- ধাপ ৩ Unknown Binder: identity proxy-তে unknown getter-like method (get/is/has/query/list/find/read/peek) fail-closed empty answer; publishContentProviders-সহ lifecycle delegate (কারণ code-এ নথিভুক্ত), অন্য non-getter unknown REAL marker-সহ delegate (residual)।
- ধাপ ৪ Gate critical: GetpropExec/GpuRenderer/KeyStoreAlias/NativeIOHook.install CRITICAL; NativeIOHook SKIPPED শুধু ব্যবহারকারীর explicit libc-disable-এ warning, অন্য SKIPPED/FAILED block।
- ধাপ ৫ Symlink/early pass-through: নিরাপদ ছোট fix নেই — per-open realpath race/launch ঝুঁকি, identity-আগের framework pass-through সংকীর্ণ করলে bind ভাঙতে পারে। সীমা নথিভুক্ত, code বদল হয়নি।
- ধাপ ৬: HookHealth per-process ফাইল (hook-health-<user>-<process>.txt), Diagnostics সব per-process + legacy ফাইল পড়ে; gate verification Build.DEVICE/MANUFACTURER/PRODUCT/ID + ro.product.brand/device/manufacturer + ro.build.fingerprint পর্যন্ত বাড়ানো।
- ধাপ ৭ Wipe: virtual external user dir-এর Android/-এর বাইরের shared ফাইল (Download/DCIM/Documents) identity wipe-এ মোছা হয়, verified। Legacy unprefixed KeyStore alias মোছা হয়নি — owner চেনা যায় না, মুছলে অন্য profile/host-এর key যাবে (সীমা)।
- ধাপ ১ audit blocker fix: $Proxy frame skip, trust-এ host classloader যাচাই, generic util transparent, SharedPreferences load thread exemption।

## Patch 137 final audit blocker fix (2026-12-30)
- ধাপ৩: functional getter allowlist (hasSystemFeature, getActiveNetwork, isWifiEnabled, getDisplayIds ইত্যাদি) delegate — launch/call ভাঙবে না।
- ধাপ৪: GetpropExec প্রত্যাশিত সংখ্যা API<26-এ 7/7 (startPipeline নেই); NativePropertyHook SKIPPED-ও explicit libc-disable-এ warning।
- ধাপ৭: external root unreadable হলে wipe FAIL; Android/-এর non-package residue মোছা; symlink শুধু link মোছা, target নয়।
- ধাপ২ দাবি সংশোধন: stall/recovered file append Diagnostics OFF-এও হয় (logcat-এর পাশাপাশি)।

## Patch 138 — stage-progress watchdog (2026-12-30)
- আগে: watchdog শুধু main-thread heartbeat দেখত। Patch137 ফোন টেস্টে (22:38, Diagnostics ON ছিল) Mako :p0 attach+watchdog-start-এর পর ~29.6s startup ANR, Gate/HookHealth নেই, stack dump আসেনি। [অনুমান] main looper heartbeat চলছিল, binder/bind thread আটকে ছিল — তাই heartbeat dump fire হয়নি। আরেক সূত্র: log-এ watchdog-start আছে, তার ঠিক পরের mark (initProcess/bind-start) নেই — stall mark()-এর ভেতরেও হতে পারে।
- এখন: mark(stage) শুরুতেই lastStage+সময় volatile-এ রাখে (log/file কাজের আগে); app-onCreate-done এলে stage-watch বন্ধ, পরের mark (launch-swap) আবার চালু করে না। Watchdog loop-এ terminal না হলে শেষ stage-এর 3s পর আর 8s পর নতুন stage না এলে heartbeat যাই হোক ALL-thread stack dump logcat-এ (thread প্রতি আলাদা Log.e chunk, সর্বোচ্চ 80 thread, main 12 frame অন্যরা 8 frame; পুরো dump file-এ আগের নিয়মে)। Header-এ kind=stage, lastStage, stageAgeMs, heartbeatAgeMs — binder বনাম main আলাদা করা যাবে। প্রতি stage episode-এ সর্বোচ্চ 2 dump, stage এগোলে reset + recovered লাইন। Threshold যুক্তি: 3s বেশিরভাগ bind/hooks stage gap-এর চেয়ে বেশি (তবে waitForNativeLibs-এর বৈধ ~10s অপেক্ষা বা ধীর Application.onCreate-এ অযথা dump হতে পারে), 30s ANR kill-এর অনেক আগে; ধীর startup-এ প্রতি stage episode-এ সর্বোচ্চ 2 bounded dump (একাধিক stage ধীর হলে মোট বেশি হতে পারে), flood নয়। Stage dump Diagnostics OFF থাকলেও full all-thread logcat-এ যায় (Patch137-এর logcat-সবসময় নীতি, rate-limiter-এর বাইরে) — ইচ্ছাকৃত, প্রমাণের জন্য।
- Dump logcat আগে, file append পরে — আটকে থাকা thread file lock ধরে থাকলে dump নিজে আটকাবে না। Candidate তালিকায় blackbox/binder frame-ওয়ালা thread যোগ।
- ফাইল: Patch117Watchdog.java (+ এই ডক দুটো)। vcam ছোঁয়া হয়নি, zip দেওয়া হয়নি।
- এটা প্রমাণ ধরার fix, ANR ঠিক হওয়ার দাবি নেই। Compile/ফোন টেস্ট হয়নি — GitHub Actions green + ফোন run-ই প্রমাণ: logcat-এ Patch138 STAGE-WATCHDOG stage-3s/stage-8s, lastStage, সব thread-এর stack।

- Patch138 audit blocker fix: stage dump-এর পর watchdog thread file lock-এ park হয়ে stage-8s ও heartbeat watchdog মরে যেতে পারত — এখন dump/recovered/SAMPLE file append সব tryLock, logcat-ই primary evidence, file copy drop হতে পারে। Stage episode বদলালে mainTop তুলনা reset।

## Patch 139 ধাপ ১ — watchdog-কে mConfigLock থেকে মুক্ত (2026-12-30)
- আগে: watchdog thread নিজেই file IO করত — loop শুরুর cpuTicks() /proc/self/stat read, 10s flag poll, dump/sample/recovered append। সব OsStub scope decision হয়ে BActivityThread.mConfigLock চায়। Patch138 ফোন টেস্টে initProcess binder thread ওই lock ধরে আটকে থাকায় watchdog cpuTicks()-এই park করে, stage check পর্যন্ত যায়নি, dump আসেনি। Dump ব্যর্থ হলে episode নীরবে খেয়ে ফেলত (flag dump-এর আগে বসত), start ব্যর্থ হলে retry হতো না।
- এখন: (1) cpuTicks() native Process.getElapsedCpuTime() (API 24+ guard, মান এখন CPU ms, label export-compat-এ একই) — file IO নেই। (2) watchdog-এর সব file IO (flag poll, dump/sample/recovered append) bounded queue (16) দিয়ে আলাদা Patch117WatchdogIO thread-এ; ওটা mConfigLock-এ park করলে queue ভরে file copy drop হবে logcat ঘোষণাসহ, watchdog loop থামবে না, logcat-ই primary। (3) dump header (Patch139 STAGE-WATCHDOG dump-begin) block বানানোর আগে logcat-এ; ব্যর্থ dump logcat-এ নামসহ, সর্বোচ্চ 3 attempt retry। (4) start claim/started আলাদা — ব্যর্থ হলে logcat line + পরের start()-এ retry।
- ফাইল: Patch117Watchdog.java (+ এই ডক দুটো)। vcam ছোঁয়া হয়নি, zip দেওয়া হয়নি।
- যাচাই: স্বাধীন read-only audit PASS (blocker নেই); watchdog loop-এ file IO আর নেই grep-প্রমাণিত। Compile হয়নি (Android SDK/JDK নেই) — GitHub Actions green + ফোন run-ই প্রমাণ: stall থাকলে logcat-এ Patch139 dump-begin + Patch138 STAGE-WATCHDOG stage-3s/stage-8s all-thread stack, binder thread কোন frame-এ আটকে সরাসরি দেখা যাবে।
- Residual (ধাপ ২): mark() caller thread-এ direct append আর start()-এ readFlag() caller thread-এ — initProcess binder mConfigLock ধরে ওই IO-তেই আটকেছে বলে সন্দেহ, ধাপ ২-তে initProcess-এর লেজ lock-এর বাইরে নেওয়া হবে। ANR নিজে ঠিক হওয়ার দাবি নেই — এটা প্রমাণ ধরার fix।

## Patch 139 ধাপ ২ — initProcess-এর লেজ mConfigLock-এর বাইরে (2026-12-30)
- আগে: পুরো initProcess লেজ (watchdog start-এর flag read, watchdog-start/initProcess mark append, snapshot preload file read, HookAudit marker, linkToDeath) mConfigLock ধরে চলত। একটা file operation আটকালেই getAppConfig() caller সবাই — main thread, watchdog, প্রতিটা OsStub scope decision — park করত (Patch137/138 ANR চিত্র)।
- এখন: (1) mConfigLock শুধু reject check আর identity+sFakeUid publish-এ। (2) Init call গুলো আলাদা mInitLock-এ serialized (আগের ক্রম অক্ষত, lock order mInitLock->mConfigLock, cycle নেই)। (3) Watchdog start/mark আর snapshot preload identity publish-এর আগে — ওই file IO OsStub scope dormant থাকা অবস্থায় যায়, snapshot seed হয়ে তারপর identity দেখা যায়। (4) HookAudit marker + linkToDeath publish-এর পরে lock-এর বাইরে; binderDied শুধু নিজের initConfig clear করে।
- ফাইল: BActivityThread.java (+ এই ডক দুটো)। vcam ছোঁয়া হয়নি, zip দেওয়া হয়নি।
- যাচাই: স্বাধীন read-only audit PASS (blocker নেই) — tail-এর কোনো ধাপ mAppConfig-এর উপর নির্ভর করে না, অন্য package reject-এ tail চলে না, publish সবসময় পৌঁছায়। Compile/ফোন টেস্ট হয়নি — Actions green + ফোন run-ই প্রমাণ: initProcess/bind-start/hooks-installed mark, Gate.passed, HookHealth data, Mako খোলে; stall থাকলে Patch139 dump-এ binder stack।
- Residual: fresh process-এ identity publish tail-এর IO সময়টুকু দেরি (scope dormant জানালা process শুরু থেকেই ছিল, guest তখনো bound নয়); recycled same-package অন্য user-এ tail চলাকালে পুরনো config + নতুন holder mismatch জানালা (bound হলে preload skip); preload marker attribution user=0/pkg=- হতে পারে (শুধু diagnostics লেবেল)। ANR ঠিক হওয়ার দাবি নেই।

## Patch 140 — gate-এর দুই critical FAILED fix (2026-12-30)
- ফোন প্রমাণ (Diagnostics #15, Patch139): ANR stall গেছে — Mako bind 23:25:12, gate সিদ্ধান্ত 23:25:13, HookHealth data আছে। Gate block করেছে দুটো critical FAILED-এ: Patch136GetpropExecHook.install 7/8 আর fakeProcIdentityFiles (/proc/cmdline unreadable)।
- আগে: (1) startPipeline API 26+ ধরে expected=8, কিন্তু method-টা Android-এই নেই (Java 9 API, Android 15-এও NoSuchMethod ফোন-প্রমাণিত) — guest ডাকতেই পারে না, তবু FAILED। (2) /proc/cmdline unreadable হলে redirect বসত না, inner skip = FAILED।
- এখন: (1) startPipeline existence probe — absent হলে SKIPPED + expected=7 (channel-ই নেই), present হলে hook বাধ্যতামূলক expected=8। (2) cmdline unreadable/empty হলে profile token (serial/bootloader/hardware) দিয়ে synthetic redirect, marker Cmdline.synthetic PROFILE; write ব্যর্থ হলে আগের মতোই FAILED/block।
- ফাইল: Patch136GetpropExecHook.java, BActivityThread.java (+ এই ডক দুটো)। vcam ছোঁয়া হয়নি, zip দেওয়া হয়নি।
- যাচাই: স্বাধীন read-only audit PASS। Compile/ফোন টেস্ট হয়নি — Actions green + ফোনে Gate.passed, Mako খোলে, login/Task/call + re-call-ই প্রমাণ। PickerUriHook 5/7 আর DataPath FAILED সারি gate-critical নয় (diag15 প্রমাণ), এই ধাপে ছোঁয়া হয়নি।

## Patch 141 — makeApplication root cause (2026-12-30)
- Diagnostics #16: Gate.passed but Mako exits on splash; FATAL Unable to makeApplication, Application.onCreate NPE on null. BRLoadedApk.makeApplication returned null silently, root exception absent from log.
- Fix: direct reflective LoadedApk.makeApplication, unwrap InvocationTargetException, log root to logcat + HookAudit (BActivityThread.makeApplication ERROR), rethrow wrapped; null result also logged + thrown. Stage mark makeApplication-done on success. No behaviour change on success path; failure now diagnosable instead of NPE cascade.
- Not done: root instantiation failure itself (next test log names it); compile/phone owed.

## Patch 142 — guest-safe prefs (2026-12-30)
- Root (Diagnostics #17): guest process getSharedPreferences throws credential-encrypted locked; killed Mako Application instantiation via isHideXposed prefs read, and applyUserProfile failed in guest.
- Fix: new Bcore GuestSafePrefs — settings + virtual_profile_store live in device-protected storage, one-time migration from credential prefs in host (BlackBoxLoader.attachBaseContext warm-up), guest reads migrated real values, never throws for locked case. Wired: AppSharedPreferenceDelegate, VirtualProfileStore (5 sites), Patch126Profile, Patch127Snapshot.
- Residual: guest before any host warm-up after update sees defaults until host runs once; UserRemark + Xposed module prefs unchanged (host/module scope). Compile/phone owed.

## Patch 143 — virtual user unlocked (2026-12-31)
- Diagnostics #18: Patch142 worked (makeApplication-done, our prefs fixed) but Mako App.onCreate died on its own getSharedPreferences, same credential-locked throw. Root: Patch137 unknown-getter fail-closed returned false for IUserManager.isUserUnlocked/isUserUnlockingOrUnlocked (marker lines in diag18), so ContextImpl deemed user locked.
- Fix: explicit IUserManagerProxy hooks returning true (virtual user unlocked; boolean lifecycle, no identity). Compile/phone owed.

## Patch 144 — identity exec blocking (2026-12-31)
- Beyond getprop: child-process identity reads blocked empty in the same exec hook (argv, shell segments, wrappers, busybox/toybox applets): settings/dumpsys/cmd/service/pm/uname/hostname/whoami/id/getenforce/ip/ifconfig/netstat/ss/arp/route/iw/iwconfig/wm/getevent/screencap/screenrecord; reader commands (cat/head/grep/dd/cp/strings/stat/ls/...) on sensitive paths (/proc, /sys, build.prop, /etc/hosts); shell redirection reads and substitution reads of sensitive paths; classify-error fail-closed extended.
- Residual: native execve/syscall bypass, shell-stdin interactive, renamed binary copy, non-reader custom binary reading /proc. Compile/phone owed; Mako regression check (login/Task/call) required.

Patch 144 audit PASS after 4 rounds.

## Patch 145 — secondary guest process gate (2026-12-31)
User rule: block before any real value, now or days later. Secondary guest processes (:push/:background/custom) now BLOCK on critical hook failure/gate error exactly like main, before makeApplication; stopPackage stops whole clone (no respawn loop). Host/:black/WebView renderer still never killed here (renderer residual declared).

Patch 145 audit PASS round2.

## Patch 146 step A — identity salt (2026-12-31)
Per-profile SecureRandom salt stored in profile prefs, regenerated on fresh profile, gone on uninstall. All VirtualUserSettings derivations (android-id/mac/meid/local-ip/scan/widevine/system-id/fingerprint/serial/ua/analytics/wifi-signal + seed-based) mix salt. Host creates salt at snapshot write; guest seeds from snapshot/loader; diagnostics seeds too. Existing derived values change once on update (they previously matched every user with same userId).
Patch 146 step B: derived + generated WiFi SSIDs realistic BD shapes (names/shop/router defaults), distinct shape families, salt-keyed; device-name pool widened. Old BD-Home/Cafe/Guest pattern gone.

## Patch 147 — native exec blocking (2026-12-31)
NativeIOHook GOT hooks: execve/execv/execvp/execvpe/execl/execlp/execle/fexecve/posix_spawn/posix_spawnp/system/popen. System binaries, shells, identity/reader commands refused EPERM; guest own /data/ helper allowed unless argv sensitive; system/popen only plain /data/ helper without chaining. Raw syscall residual declared.

## Patch 148 — unknown method deny-by-default (2026-12-31)
Identity-proxy unknown non-getter methods blocked empty unless documented lifecycle/teardown allowlist; hook exception on getter-like identity-proxy method fails closed instead of real fallback. Functional getters unchanged.

## Patch 149 — KeyStore alias prefix (2026-12-31)
KeyGenParameterSpec.Builder alias + KeyStore entry methods prefixed cl136:u<user>:<pkg>:; legacy unprefixed fallback on absent prefixed key (existing login preserved, declared residual); delete/setEntry prefixed only. 12/12 hooks gate-critical.

## Patch 150 — runtime identity re-verification (2026-12-31)
Watchdog re-checks Build model/brand/fingerprint + identity salt vs profile every 60s; two consecutive mismatches stop the guest process with marker. Covers hook death / stale profile days into a run.
Audit fixes: 147 shell first-token path resolve; 148 deny unknown on all binder proxies + callback-register hook fail-closed + raw transact/dump blocked; 149 other-clone alias absent, setKeyEntry/getCertificateChain/legacy spec hooked (16/16), delete removes legacy too.

## Patch 151 — native property deny-by-default (2026-12-31)
Identity prefixes (ro.product/vendor/odm/system/soc/board/boot/build, gsm, persist.radio, dhcp, wifi...) with no profile fake answer empty in prop_get/read/read_callback instead of real; functional ro.build.version/type/tags exempt.

## Patch 152 — symlink scope escape (2026-12-31)
Own-scope path resolving (realpath) outside own scope sinks; system/apex/vendor/product/data-app lib targets pass. Recursion-guarded.

## Patch 153 — dlsym bypass closure (2026-12-31)
GOT dlsym/dlvsym return the hook for any table symbol (exec/open/system/...), real resolution otherwise.
Audit fixes: 151 vendor prefixes + first_api_level exempt; 152 native IO.cpp mirror + alias-aware resolved verdict; 153 dlsym returns itself.

## Patch 154 — renderer gate (2026-12-31)
WebView renderer critical failure kills only renderer process before web content reads identity.
Patch154-fix1: environ global declaration (Actions link error undefined reference anonymous namespace environ).

## Patch 155 — black screen fix (Diagnostics #20)
getActivityClientController functional delegate (launch plumbing); handleApplicationCrash lifecycle delegate.

## Patch 156 — lag fix (Diagnostics #21)
Host package cache; symlink verdict cache 10s bounded, key includes user+package identity.

## Patch 157 — autofill lag fix (Diagnostics #22)
addServiceClient lifecycle delegate; blocked SyncResultReceiver stalled main thread ~5s per text focus.

## Patch 158 — receiver answer on block (Diagnostics #23)
Blocked unknown method answers any ResultReceiver arg empty; caller never parks to timeout.

## Patch 159 — IResultReceiver binder answer (Diagnostics #24)
answerReceivers also reflectively sends empty result to IResultReceiver binder args (vivo variant).

## Patch 160 — receiver answer all fail-closed paths
answerReceivers in identity/getter/hook-exception paths, empty Bundle not null, reflective send marker+setAccessible, disabled-hook classification.

## Patch 161 — host open fix (Patch160 regression)
Disabled-hook unknown classification only in guest process; :black server delegates known methods as pre-160 (MethodHook.isEnable()=isBlackProcess, server hooks disabled by design). Settings load-failure catch log-only, clone record files kept (no deleteDir). answerReceivers only IInterface args, silent NoSuchMethod.

## Patch 162 — server fail-closed guest-only + WebView redirect + legacy cleanup + hook-fail block
ধাপ ১: identity fail-closed ও unknown-method classification শুধু guest process-এ; :black server trusted বলে delegate করে (getVolumeList external fallback, getRunningAppProcesses খালি-list slot-0, getRecentTasks task-wipe সারল)। Server return scrub: getRunningAppProcesses/getServices-এর uid/pkgList/clientPackage virtual মান। getUsers/getInstalledApplications(+Packages) null-service guard + Patch162ServerDead marker। getUsingBPidL null-list-এ slot দেয় না, synchronizeTasks খালি উত্তরে task মোছে না।
ধাপ ২: WebView data/cache/prefs (app_webview_<uid>:<pkg>:<proc>, cache/webview_..., WebViewChromiumPrefs.xml+.bak) host folder থেকে clone-এর virtual data-তে redirect, Java (IOCore) + native (IO.cpp) একই নিয়ম; অন্য uid/package sink, user_de ছাড় নেই। Guest bind-এ virtual folder pre-create।
ধাপ ৩: পুরনো host WebView folder (strict uid+package prefix) clone/user delete, clear-data, Manual Clean ও server-side process-start sweep-এ মোছা হয়; virtual cookie অক্ষত।
ধাপ ৪: guest-এ identity proxy hook fail হলে fail-closed empty (functional getter + exact lifecycle ব্যতিক্রম); অচেনা teardown prefix (remove/stop/cancel/...) আর delegate নয়।
প্রতিটা ধাপে independent audit (ধাপ ৪ দুইবার FAIL→fix, final audit-এ bind-sweep blocking ধরা পড়ে server-side সরানো হয়েছে)। Static check মাত্র — compile/phone proof বাকি, zip দেওয়া হয়নি।
