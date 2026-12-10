# Patch 106-fix2 অবস্থা — শুধু compile error ফিক্স, ফোন প্রমাণ বাকি (২০২৬-১২-১০)

- **এই fix2 শুধু GitHub compile error ঠিক করে (`process.pid()` মুছে reflection-only করা):** 106-1 keep-alive (MainKeepAliveService.java, MainKeepAlive.kt, App.kt, AndroidManifest.xml) ছোঁয়া হয়নি, renderer instantiation পথ ছোঁয়া হয়নি, ৩০ সেকেন্ড stuck threshold ছোঁয়া হয়নি, restart বাজেট (২০ attempt) ছোঁয়া হয়নি। P106 + fix1-র regression চেকলিস্ট (নিচে) অপরিবর্তিত — Task/Credit + লগইন + ৩০ সেকেন্ড খোলা পরের run-এ আবার যাচাই করতেই হবে।
- **(a) Gmail login:** অপ্রমাণিত (P106-র মতোই) — এই fix2 লগইন পথ ছোঁয়নি।
- **(b) Email login:** অপ্রমাণিত (P106-র মতোই) — এই fix2 লগইন পথ ছোঁয়নি।
- **(c) Task:** #31-তে RENDER PROVEN (P106-র মতোই) — পরের run-এ আবার রেন্ডার হতে হবে। এই fix2 renderer পথ ছোঁয়নি।
- **(d) Credit:** #31-তে RENDER PROVEN (P106-র মতোই) — পরের run-এ আবার রেন্ডার হতে হবে। এই fix2 renderer পথ ছোঁয়নি।
- **(e) ৩০ সেকেন্ড খোলা / main-এর বেঁচে থাকা + tee survival + compile — এই fix2-র আসল পরীক্ষা:** প্রথমে GitHub বিল্ড সবুজ হতে হবে (এই fix2-র আসল প্রমাণ — `compileCloneLab64DebugKotlin` পাস)। তারপর P106-র (e) চেক (একটাই session + keep-alive লাইন) আর fix1-র (e) চেক (restart লাইনে "attempt N of **20**", ১৪+ মিনিটে tee বেঁচে থাকে কি না) অপরিবর্তিত। বাড়তি চেক: mylog-এ `Patch106 logcat child oom_score_adj set to 0 (pid=...)` লাইন — set হলে reflection কাজ করেছে, `NOT set (child pid unknown)` হলে hidden-API ব্লক প্রমাণিত (NOT_DONE.md দেখুন)।
- **(f) MakoGate:** #31-তে LIVE PROVEN (P106-র মতোই) — এই fix2 gate ছোঁয়নি।
- **Patch 106-fix1 অবস্থা অপরিবর্তিত:** নিচে verbatim সংরক্ষিত — কোনো পুরনো লাইন rewrite/condense/delete করা হয়নি।

# Patch 106-fix1 অবস্থা — শুধু tee budget ফিক্স, ফোন প্রমাণ বাকি (২০২৬-১২-১০)

- **এই fix1 শুধু tee restart বাজেট বদলায় (MAX_TEE_RESTARTS 5 → 19, ২০ attempt):** 106-1 keep-alive (MainKeepAliveService.java, MainKeepAlive.kt, App.kt, AndroidManifest.xml) ছোঁয়া হয়নি, renderer instantiation পথ ছোঁয়া হয়নি, ৩০ সেকেন্ড stuck threshold ছোঁয়া হয়নি। P106-র regression চেকলিস্ট (নিচে) অপরিবর্তিত — Task/Credit + লগইন + ৩০ সেকেন্ড খোলা পরের run-এ আবার যাচাই করতেই হবে।
- **(a) Gmail login:** অপ্রমাণিত (P106-র মতোই) — এই fix1 লগইন পথ ছোঁয়নি।
- **(b) Email login:** অপ্রমাণিত (P106-র মতোই) — এই fix1 লগইন পথ ছোঁয়নি।
- **(c) Task:** #31-তে RENDER PROVEN (P106-র মতোই) — পরের run-এ আবার রেন্ডার হতে হবে। এই fix1 renderer পথ ছোঁয়নি।
- **(d) Credit:** #31-তে RENDER PROVEN (P106-র মতোই) — পরের run-এ আবার রেন্ডার হতে হবে।
- **(e) ৩০ সেকেন্ড খোলা / main-এর বেঁচে থাকা + tee survival — এই fix1-র আসল পরীক্ষা:** P106-র (e) চেক (একটাই session + keep-alive লাইন) অপরিবর্তিত। বাড়তি চেক: tee stall হলে restart লাইনে "attempt N of **20**" আসে কি না; লম্বা run-এ (১৪+ মিনিট) tee বেঁচে থাকে কি না — পুরনো "gave up after 6 attempts" লাইন আর আসা উচিত নয়। বাজেট এখনো finite — ২০+ মিনিট বারবার stall হলে give-up লাইন "gave up after 20 attempts" আসবে, সেটাই তখন signal (NOT_DONE.md দেখুন)।
- **(f) MakoGate:** #31-তে LIVE PROVEN (P106-র মতোই) — এই fix1 gate ছোঁয়নি।
- **Patch 106 অবস্থা অপরিবর্তিত:** নিচে verbatim সংরক্ষিত — কোনো পুরনো লাইন rewrite/condense/delete করা হয়নি।

# Patch 106 অবস্থা — Diagnostics #31-র প্রমাণ দিয়ে (২০২৬-১২-১০, সংক্ষেপে)

- **এই প্যাচের ফোকাস main-এর বেঁচে থাকা, renderer নয়:** P105-1 rewrite #31-তে PROVEN (Service12 → Service0, created=true ×3, পেজ রেন্ডার)। এই প্যাচ renderer instantiation পথ ছোঁয়নি — শুধু additive foreground service + tee diagnostic। তবু পরের instrumented run-এ Task/Credit + লগইন + ৩০ সেকেন্ড খোলা আবার যাচাই করতেই হবে।
- **(a) Gmail login:** লগে অপ্রমাণিত — #31-তে Gmail attempt-ই নেই। এই প্যাচ লগইন পথ ছোঁয়নি।
- **(b) Email login:** #31-তে অপ্রমাণিত (coverage gap — login উইন্ডো কোনো ফাইলে নেই; #28-এ NIM LOGINED আর #30-এ proceed-ই লগইনের প্রমাণ)। এই প্যাচ লগইন পথ ছোঁয়নি।
- **(c) Task:** **#31-তে RENDER PROVEN** (bridge standard, session 1–2: loadUrl + bridge; session 3-তে tap হয়নি)। এই প্যাচের regression চেক: পরের run-এ Task আবার রেন্ডার হতে হবে — keep-alive service Task-এর WebView পথ ছোঁয় না, কিন্তু main বেঁচে থাকলে session-ই বাঁচে।
- **(d) Credit:** **#31-তে RENDER PROVEN** (একই bridge standard, session 1–2; Task/Credit route attribution অপ্রমাণিত)। Regression চেক (c)-র মতোই।
- **(e) ৩০ সেকেন্ড খোলা / main-এর বেঁচে থাকা — এই প্যাচের আসল পরীক্ষা:** #31-তে রান ~৬ মিনিট ২২ সেকেন্ড চলেছে, FATAL real ০ — কিন্তু main ৩ বার মারা গেছে (WITHOUT clean shutdown ×3, session 1→2→3)। এই প্যাচের ফোন-প্রমাণ: পরের run-এ **একটাই session** পুরো টেস্ট জুড়ে (WITHOUT clean shutdown ০ বার) + `Patch106 main-process keep-alive service started` লাইন। সেটা না হলে 106-1 কাজ করেনি — তখন adj-200 সুরক্ষা এই ফোনে যথেষ্ট নয় বলে ধরে নিতে হবে।
- **(f) MakoGate:** #31-তে LIVE PROVEN (BASE-ONREQ ×20, BASEURL `https://api.matchu.app/mako/` ×77, 31/31 intercepts 23:30:15.726)। এই প্যাচ gate ছোঁয়নি।
- **Patch 105-fix1 অবস্থা অপরিবর্তিত:** নিচে verbatim সংরক্ষিত — কোনো পুরনো লাইন rewrite/condense/delete করা হয়নি।

# Patch 105-fix1 অবস্থা — শুধু ডক/নিট ফিক্স, ফোন প্রমাণ বাকি (২০২৬-১২-০৯)

- **এই fix1 P105-1/2/3-র আচরণ বদলায় না (nit 5–6 ছাড়া):** nit 5 (watchdogStarted reset) আর nit 6 (stop-এর পর heartbeat গার্ড) ছাড়া বাকি ৫টা nit শুধু ডক/কমেন্ট সংশোধন। P105-র ফোন-টেস্ট চেকলিস্ট (CHANGES_BN.md P105) অপরিবর্তিত — Task/Credit রেন্ডার, `created=true binder=non-null`, heartbeat প্রতি ১০ সেকেন্ডে — এখনো ফোন প্রমাণ বাকি।
- **(b) Email login — LOGINED attribution fix1-এ file-by-file যাচাই করা হয়েছে:** P105 (b) বুলেটে যাচাই-নোট যোগ করা হয়েছে (mylog-92988e79.txt L4553/L4584, session 3, main pid 31370 — বিস্তারিত ওই বুলেটে)। "টানা ১০ export-এ প্রথম" #28 audit record অনুযায়ী — fix1-এ ১০টা export আবার মেলানো হয়নি।
- **Patch 105 অবস্থা অপরিবর্তিত:** নিচে verbatim সংরক্ষিত — কোনো পুরনো লাইন rewrite/condense/delete করা হয়নি।

# REGRESSION.md — ইউজারের আসল ফ্লো (প্রতিটা প্যাচে ফোন লগ দিয়ে আবার যাচাই করতে হবে)

এই ফাইলটা Patch 100-এ নতুন। কারণ (Diagnostics #17, 2026-12-08): Gmail লগইন ক্র্যাশটা
"অনেক আগের সমস্যা" — পুরনো সমস্যা ফিরে এসেছিল। একটা ফিক্স কী ভাঙতে পারে, সেটা মনে রাখেনি —
কারণ যাচাই শুধু মার্কার দেখে হয়েছে, ইউজারের আসল ফ্লো দিয়ে নয় (Gmail লগইন clone-এ কখনো
কাজ করেছে বলে প্রমাণিতই ছিল না; Google লগইন ছিল email লগইনের অপরীক্ষিত বিকল্প)।

**নিয়ম:** Patch 100 থেকে প্রতিটা প্যাচ শিপ করার আগে নিচের প্রতিটা ফ্লো ফোনের লগ দিয়ে
যাচাই করতে হবে। মার্কার থাকলেই হবে না — ফ্লোটা আসলেই চলেছে, তার লগ-প্রমাণ লাগবে।
যে ফ্লো যাচাই হয়নি, সেটা NOT_DONE.md-তে "ফোন প্রমাণ বাকি" হিসেবে লিখতে হবে, "কাজ করে"
বলে দাবি করা যাবে না।

## Patch 105 অবস্থা — Diagnostics #28/#29-র প্রমাণ দিয়ে (২০২৬-১২-০৯, সংক্ষেপে)

- **(a) Gmail login:** লগে অপ্রমাণিত — #28/#29-তে Gmail লগইন attempt-ই নেই। এই প্যাচ লগইন পথ ছোঁয়নি।
- **(b) Email login:** **#28-র mylog-এ প্রথমবার LOGINED প্রমাণিত** (`V2NIM_LOGIN_STATUS_LOGINED` 21:57:52.381, session 3 — টানা ১০ export-এ প্রথম) + **USER-REPORTED instant লগইন** (2026-12-09 21:03 +06, পাসওয়ার্ডের পর কোনো loading নেই)। কিন্তু এটা P105-র প্রমাণ নয় — এই প্যাচ লগইন পথ ছোঁয়নি; লগইন গতির কারণ এখনো অজানা, "ঠিক হয়েছে" বলে দাবি করা হয়নি। **Patch 105-fix1-এ file-by-file যাচাই (2026-12-09):** `mylog-92988e79.txt` L4553 (একই লাইনের duplicate কপি L4584) — `12-09 21:57:52.381 I/LoginService(31462): :onLoginStatus: V2NIM_LOGIN_STATUS_LOGINED` — timestamp হুবহু মেলে; session 3 = #28-র ৩য় session (pid 12582 21:50:32 → pid 21289 21:53:27 → pid 31370 21:57:39); main pid 31370 প্রমাণিত — `am_proc_start [0,31370,10841,com.clonelab.app,...]` 21:57:38.936 (mylog L706) আর `SESSION: === new session pid=31370 ===` 21:57:39.504 (mylog L766); LOGINED লাইনটা guest pid 31462-র (LoginService/flutter)। `CloneLab-diagnostics__28-0ceb17c9.txt`-এ LOGINED ০ বার — ওই export-এর diary/logcat window তখন blind ছিল (tee stalled), তাই প্রমাণটা mylog-only — ওপরে "mylog-এ" বলাই ঠিক আছে। "টানা ১০ export-এ প্রথম" — #28 audit record অনুযায়ী, fix1-এ ১০টা export আবার file-by-file মেলানো হয়নি।
- **(c) Task:** **এই প্যাচের ফিক্স অপ্রমাণিত (ফোন প্রমাণ বাকি)।** #28(a)-তে Task Service0 দিয়ে খুলেছিল (প্রমাণিত), #28(b)-তে Service4/5 `created=false`, #28(c)-তে WebView channel dead ("poor network" লেবেল); #29-তে Task ১০ সেকেন্ড ঘুরে CNFE (Service12 22:19:05.500, Service13 22:19:14.723)। P105-1 (Service0 rewrite) এই CNFE-রই ফিক্স — কিন্তু Task পেজ কনটেন্টসহ রেন্ডার না হওয়া পর্যন্ত দাবি করা যাবে না। Resolver অর্ধেক **প্রমাণিত** (40/40, #28/#29 দুটোতেই)।
- **(d) Credit:** #28(a)-তে Task-এর মতোই খুলেছিল, তারপর #28(b)/(c)-তে একইভাবে ফেল করেছে; #29-তে চেষ্টাই হয়নি। **অপ্রমাণিত (ফোন প্রমাণ বাকি)।**
- **(e) ৩০ সেকেন্ড খোলা / gate:** #28/#29-তে `Mako.Gate.proceed`/`handleResponse` লাইন ০ — gate LIVE-এর লগ-প্রমাণ এই দুই export-এ নেই; #28-তে `:black` churn চলেছে (DeathRecipient restart কাজ করেছে)। **অপ্রমাণিত।**
- **(f) MakoGate:** #28/#29-তে proceed/handleResponse ০ — **অপ্রমাণিত।**
- **দুটো সংশোধন (এই প্যাচে রেকর্ড করা):** (1) #28-র "CNFE = 0" ভুল ছিল — Diary-blindness artifact (AppLogger diary-তে printStackTrace লাইন আসে না, System Logcat window blind ছিল); CNFE তখনো হচ্ছিল। (2) P103-র premise এই ফোনে ভুল — Trichrome library APK host-এ নেই, dex injection-এর source নেই; P103 কোড অপরিবর্তিত (harmless fail-open), P105-1 তার ওপর নির্ভর করে না।
- **P100–P104 ফ্লোর regression:** Patch 105 renderer instantiation পথ (P105-1), diary/filter (P105-2) আর tee watchdog (P105-3) ছোঁয় — Service0-র working পথ (#28(a)) অপরিবর্তিত থাকার কথা (rewrite Service0-কে pass-through করে), কিন্তু পরের instrumented run-এ Task/Credit + লগইন + ৩০ সেকেন্ড খোলা আবার যাচাই করতেই হবে। Tee watchdog-এর heartbeat লাইন (প্রতি ১০ সেকেন্ডে `LogcatTeeHeartbeat`) আর export header-এর age-ই পরের audit-এ tee alive-এর প্রমাণ হবে।

## Patch 104 অবস্থা — Diagnostics #27-র প্রমাণ দিয়ে (২০২৬-১২-০৯, সংক্ষেপে)

- **(a) Gmail login:** লগে অপ্রমাণিত — #27-তে Gmail লগইন সফলের কোনো লগ-প্রমাণ নেই। এই প্যাচ লগইন পথ ছোঁয়নি।
- **(b) Email login:** **USER-REPORTED (ইউজার, 2026-12-09 21:03 +06): পাসওয়ার্ড দেওয়ার পর লগইন এখন INSTANT — কোনো loading নেই**, আগের মিনিটখানেকের লোডিং থেকে বদলে গেছে। **লগইন গতি "ঠিক হয়েছে" বলে দাবি করা হয়নি — লগ-প্রমাণ বাকি।** #27-র প্রমাণে: একটাই `Mako.Gate.proceed` লগইন event (20:50:09.347), তার +১.৪৮ সেকেন্ডে প্রথম post-login business response, +৬.৬ সেকেন্ডে Task loadUrl — দ্রুত লগইনের সঙ্গে সামঞ্জস্যপূর্ণ, কিন্তু লগইনের duration মাপা যায় না (কোনো LOGINED/handleResponse লাইন নেই — **টানা ৯ম export**, #19–#27)। পরিবর্তনের কারণও অজানা — কোনো ফিক্স দাবি করা হয়নি।
- **(c) Task:** কোনো slot-এ রেন্ডার **প্রমাণ হয়নি** — #27-তে renderer কাজ করে (Chromium error পেজ রেন্ডার হয়, স্ক্রিনশট প্রমাণ: `net::ERR_HTTP_RESPONSE_CODE_FAILURE`), কিন্তু পেজ কনটেন্ট লোড হয়নি — ব্যর্থতা এখন HTTP স্তরে। আসল status P104-1 হুকের লাইনে পরের run-এ জানা যাবে। Resolver অর্ধেক **প্রমাণিত** (`=== WEBVIEW RENDERER STATE ===` + Diary লাইন, 40/40, pkg.services=53)।
- **(d) Credit:** #27-তে Task-এর মতোই Chromium error পেজ (`net::ERR_HTTP_RESPONSE_CODE_FAILURE`, 20:50:29 স্ক্রিনশট) — রেন্ডার **প্রমাণ হয়নি**।
- **(e) ৩০ সেকেন্ড খোলা / gate:** MakoGate LIVE; #27-তে FATAL ০; `:black` ~৪০ সেকেন্ডে ৪ বার মারা গেছে (DeathRecipient restart কাজ করেছে, কারণ অপ্রমাণিত — P104-6)।
- **(f) MakoGate:** #27-তে LIVE।
- **P100–P103 ফ্লোর regression:** Patch 104 ওই পথগুলোর hook আচরণ ছোঁয়নি — শুধু diagnostic লগিং যোগ হয়েছে (P104-1/2), একটা test-only flag (P104-3, default OFF), tee watchdog (P104-4), আর Pine লগ throttle (P104-5, hook অপরিবর্তিত)। তবু পরের instrumented run-এ Task/Credit + লগইন + ৩০ সেকেন্ড খোলা আবার যাচাই করতেই হবে।

## Patch 103 অবস্থা — Diagnostics #26-র প্রমাণ দিয়ে (২০২৬-১২-০৯, সংক্ষেপে)

- **(a) Gmail login:** লগে অপ্রমাণিত — #26-তে Gmail attempt-ই নেই (আগের মতোই)।
- **(b) Email login:** ইউজারের দেখা slow-but-successful, লগে অপ্রমাণিত — টানা ৮ম export (#19–#26) যেখানে কোনো LOGINED/handleResponse লাইন নেই।
- **(c) Task:** কোনো slot-এ রেন্ডার **প্রমাণ হয়নি** — #26-তে দুবার tap, loadUrl ৫ বার, DNS একবার, রেন্ডারের প্রমাণ ০। Resolver অর্ধেক **প্রমাণিত** (bind stub পর্যন্ত পৌঁছেছে, পুরনো bind-failure লাইন ০)। রেন্ডারের প্রমাণ Patch 103-র পরের instrumented run-এ বাকি।
- **(d) Credit:** #26-তে চেষ্টাই হয়নি (০ tap), অপ্রমাণিত।
- **(e) ৩০ সেকেন্ড খোলা / gate:** MakoGate আবার LIVE (11/11 + 31/31); #26-তে PEM force-stop লাইন ০; ২টা ব্যাখ্যাহীন restart (19:21:56, 18:46:54)।
- **(f) MakoGate:** #26-তে আবার LIVE (11/11 + 31/31)।
- **P100–P102 ফ্লোর regression:** Patch 103 ওই পথগুলোর কোড ছোঁয়নি — শুধু additive onBind লগিং আর WebView-প্যাকেজ-শুধু dex injection যোগ হয়েছে। তবু পরের instrumented run-এ Task/Credit + লগইন + ৩০ সেকেন্ড খোলা আবার যাচাই করতেই হবে।

## (a) Gmail / Google login — Gmail → Next → OAuth পেজ লোড, ক্র্যাশ নয়

- ফ্লো: Mako খুলে Gmail লগইন → Next চাপ → Google OAuth পেজ (`accounts.google.com`) লোড হয়।
- প্রমাণ (লগে যা থাকতে হবে):
  - OAuth পেজের `loadUrl` লাইন (URL-সহ) + `web.matchu.app` নয়, `accounts.google.com` ফেচ;
  - 0 FATAL, 0 `Service not registered`, 0 `Crashing due to uncaught Java exception`;
  - renderer মরলে: `WebView.onRenderProcessGone` লাইন (handled) — **কিন্তু Patch 100 নোট:**
    setup-phase-এ মরা renderer-এর কোনো `onRenderProcessGone` লাইন আসতেই পারে না (Chromium-এর
    কাছে তখন কোনো WebContents/delegate নেই) — তাই setup-phase মৃত্যুতে এই লাইনের অনুপস্থিতি
    wrapper-এর ব্যর্থতা নয়, আর এই লাইন দিয়ে setup-phase মৃত্যুর সাফল্য দাবি করা যাবে না।
- Patch 100 অবস্থা: **অপ্রমাণিত (ফোন প্রমাণ বাকি)।** Diagnostics #17-তেই এই ফ্লো ভেঙেছিল
  (`Service not registered: WV.lw2@dc7e131`, renderer `:p1` মৃত্যু, OAuth পেজ লোড হয়নি —
  0 loadUrl URL, 0 oauth/accounts.google.com লাইন)। F3 এই ক্র্যাশ ঠেকানোর জন্য লেখা, কিন্তু
  ফোনে Gmail লগইন করে প্রমাণ না হওয়া পর্যন্ত দাবি করা যাবে না।
- Patch 101 অবস্থা: **অপ্রমাণিত (ফোন প্রমাণ বাকি)।** Part 1 bind ফিক্স (Fix 1+2, onBind
  Layer 1+2) এই ফ্লোর প্রার্থী — renderer bind বসলে OAuth পেজ লোড হওয়ার কথা। কিন্তু
  (a) আলাদা ফ্লো (a2)-র সাথে গুলিয়ে লেখা যাবে না: এটা WebView-এ OAuth পেজ, native
  Google Sign-In বোতাম নয়।
- Patch 102 অবস্থা: **অপ্রমাণিত (ফোন প্রমাণ বাকি)।** Gmail লগইন #22-তে টেস্টই হয়নি —
  synthetic registration এই ফ্লোরও প্রার্থী (OAuth পেজ WebView-এ লোড হয়, renderer bind
  লাগে), কিন্তু Gmail → Next → OAuth পেজ ফোনে লোড না হওয়া পর্যন্ত দাবি করা যাবে না।
- Patch 103 অবস্থা: **অপ্রমাণিত (ফোন প্রমাণ বাকি)।** #26-তে Gmail লগইন attempt-ই নেই — এই প্যাচের তিনটে আইটেমই এই ফ্লোর প্রার্থী (renderer bind + Trichrome dex), কিন্তু Gmail → Next → OAuth পেজ ফোনে লোড না হওয়া পর্যন্ত দাবি করা যাবে না।

## (a2) Native Google Sign-In বোতাম (SignInHub) — অসম্ভব, ফিক্স নেই

- ফ্লো: Mako-র Google লগইন বোতাম → SignInHubActivity → NO_IMPL-এ 120 ms-এ নিজে finish।
- প্রমাণ (লগে যা ছিল): `Intent { act=com.google.android.gms.auth.NO_IMPL … }` + `SERVICE_INVALID`
  + `com.clonelab.app requires Google Play services, but their signature is invalid`।
- Patch 101 অবস্থা: **GENUINELY IMPOSSIBLE — কোনো ফিক্স নেই, ফোন প্রমাণ লাগবে না।**
  ক্লোনে email/password লগইন, বা আসল Mako অ্যাপে (ক্লোনের বাইরে) Google লগইন। এই ফ্লো
  REGRESSION-এর বাইরে রাখা হয়েছে — কোনো ভবিষ্যৎ প্যাচে "ঠিক হয়েছে" বলে দাবি করা যাবে না।

## (b) Email login — সঠিক পাসওয়ার্ড → লগইন সফল, ক্র্যাশ নয়

- ফ্লো: email + সঠিক পাসওয়ার্ড → লগইন সফল → হোম আসে, অ্যাপ মরে না।
- প্রমাণ: `BUSINESS-STATUS 100038` / `800003` (login success) + `LOGINED` + 0 FATAL;
  ভুল পাসওয়ার্ডে `10068` এসে অ্যাপ বেঁচে থাকা (এটা আলাদা পথ — সফল লগইনের প্রমাণ নয়)।
- Patch 100 অবস্থা: **অপ্রমাণিত (ফোন প্রমাণ বাকি)।** mylog #3-র উইন্ডোতে একবার পরিষ্কার
  লগইন দেখা গেছে (LOGINED 37.227, sync শেষ 37.734), কিন্তু Patch 100-র পর ফোনে আবার
  যাচাই হয়নি। login-success PEM/মেমরি প্রশ্ন এখনো খোলা (NOT_DONE.md দেখুন)।
- Patch 101 অবস্থা: **অপ্রমাণিত (ফোন প্রমাণ বাকি)।** mylog #4-তে password লগইন PEM-এ
  মরেছে ৪ বার (kill 4: foreground oom_adj 0) — এই প্যাচ PEM থামায় না, তাই ফোন-সাইড
  whitelist যাচাই (NOT_DONE.md D1) ছাড়া এই ফ্লো পাস করতে পারে না। প্রমাণের export
  attempt-এর ঠিক পরেই, একই সেশনে নিতে হবে (G3 নিয়ম) — পুরনো export দিয়ে 23:xx
  attempt প্রমাণ করা যাবে না।
- Patch 102 অবস্থা: **অপ্রমাণিত (ফোন প্রমাণ বাকি)।** #22-তে লগইন সফল প্রমাণিত হয়নি
  (কোনো ফাইলেই লগইন লাইন নেই; ইউজারের দাবি corroborate হয়নি; দুটো password spin
  4–6 মিনিটের — কোনো session-ই 4 মিনিট কভার করে না)। এই প্যাচ লগইন পথ ছোঁয়নি।
- Patch 103 অবস্থা: **অপ্রমাণিত (ফোন প্রমাণ বাকি) — লগে ৮ম টানা export।** #19–#26-তে কোনো LOGINED/handleResponse লাইন নেই; ইউজারের দেখা slow-but-successful লগে corroborate হয়নি। এই প্যাচ লগইন পথ ছোঁয়নি।

## (c) Task tap — পেজ কনটেন্ট লোড হয়

- ফ্লো: Task চাপ → `web.matchu.app` Task পেজ কনটেন্টসহ লোড হয়।
- প্রমাণ: `Net.WebView.loadUrl` (URL-সহ, `#/task`) + `getaddrinfo` → `web.matchu.app` ফেচ
  + পেজ রেন্ডার; renderer মরলে `WebView.onRenderProcessGone` লাইন (handled) — ফাঁকা WebView
  মানে "অ্যাপ বাঁচল" কিন্তু "পেজ লোড হলো না" (দুটো আলাদা দাবি, গুলিয়ে লেখা যাবে না)।
- Patch 100 অবস্থা: **অপ্রমাণিত (ফোন প্রমাণ বাকি)।** mylog #3-তে Task চাপে renderer মরেছে;
  Diagnostics #16-তে loadUrl + DNS ফেচ এসেছিল কিন্তু পেজ রেন্ডারের আগেই ক্র্যাশ।
  Patch 100 bind ঠিক করার চেষ্টা করেনি (F6: fail-closed `return 0` রাখা হয়েছে) — শুধু
  double-unbind মৃত্যু ঠেকায়। পেজ লোড হলে বুঝতে হবে bind-ও বসেছে।
- Patch 101 অবস্থা: **অপ্রমাণিত (ফোন প্রমাণ বাকি) — এই প্যাচের মূল প্রমাণ।** Part 1
  (Fix 1 stub check + Fix 2 forced re-parse + onBind Layer 1+2) এই ফ্লো ঠিক করার জন্য
  লেখা। প্রমাণ: F1 bind লাইনে AMS non-0 + `Patch101 webview services` লাইনে
  Service0/4/5 সব present + loadUrl `#/task` + getaddrinfo → `web.matchu.app` ফেচ +
  আসল রেন্ডার। **Part 5 সংশোধন:** P99 CHANGES-এর "no loadUrl log" ভুল ছিল — mylog #3-তে
  Pine `WebView.loadUrl(String, Map)` হুক ফায়ার করেছে (L21083); যা ছিল না তা হলো
  success/completion, DNS ফেচ, রেন্ডার। তাই (c)-র প্রমাণে loadUrl হুক-লাইন একা যথেষ্ট
  নয় — ফেচ + রেন্ডার লাগবেই।
- Patch 102 অবস্থা: **অর্ধ-প্রমাণিত — `:p0`-তে PROVEN, অন্য slot-এ বাকি।** Diagnostics
  #22-তে Task **প্রথমবারের মতো রেন্ডার হয়েছে** — 15:07:08.953 tap → পেজ JS চলেছে
  15:07:09.691, slot `:p0` pid 28733 (Service0, যেটা resolver-এ ছিল), Mako API কলসহ
  (`getAppUser`, `app/task/v2/list`, `app/sign/list`)। কিন্তু এটা P101 বিল্ডে, module
  OFF অবস্থায়, শুধু `:p0` slot-এ — synthetic registration-এর প্রমাণ নয়। **এই প্যাচের
  আসল প্রমাণ: `:p1`/`:p3`/`:p5` যেকোনো slot-এ Task পেজ কনটেন্টসহ লোড হওয়া**
  (AMS non-0 + ফেচ + রেন্ডার + 0 `Failed to establish the service connection`)।
- Patch 103 অবস্থা: **অপ্রমাণিত — রেন্ডার প্রমাণ বাকি, resolver অর্ধেক প্রমাণিত।** #26-তে Task দুবার চাপা হয়েছে, loadUrl ৫ বার, DNS একবার resolve হয়েছে, কিন্তু রেন্ডারের প্রমাণ ০। Bind stub পর্যন্ত পৌঁছেছে (পুরনো `Failed to establish the service connection` লাইন ০) — resolver অর্ধেক প্রমাণিত। আসল প্রমাণ: Patch 103-র পরের instrumented run-এ `:p1`/`:p3`/`:p5` যেকোনো slot-এ Task পেজ কনটেন্টসহ লোড হওয়া।

## (d) Credit tap — পেজ কনটেন্ট লোড হয়

- ফ্লো: Credit চাপ → `web.matchu.app` Credit পেজ কনটেন্টসহ লোড হয়।
- প্রমাণ: (c)-র মতোই — loadUrl (URL-সহ) + ফেচ + রেন্ডার; 0 FATAL।
- Patch 100 অবস্থা: **অপ্রমাণিত (ফোন প্রমাণ বাকি)।** Credit পথ কোনো লগে কখনো ধরাই পড়েনি —
  mylog #3-তে শুধু `#/task`, Diagnostics #16-তে শুধু ইউজারের গল্প (spin → crash)।
- Patch 101 অবস্থা: **অপ্রমাণিত (ফোন প্রমাণ বাকি)।** (c)-র মতোই — একই renderer bind
  ঠিক হলে Credit পেজও লোড হওয়ার কথা; আলাদা প্রমাণ লাগবে (loadUrl + ফেচ + রেন্ডার)।
- Patch 102 অবস্থা: **অর্ধ-প্রমাণিত — `:p0`-তে PROVEN, অন্য slot-এ বাকি।** Diagnostics
  #22-তে Credit **প্রথমবারের মতো রেন্ডার হয়েছে** — `#/user-income-diamond`
  15:07:21.726 tap → JS চলেছে 15:07:21.861, slot `:p0` pid 28733 (Mako API কল
  `app/mine/income` সহ)। কিন্তু (c)-র মতোই: P101 বিল্ডে, module OFF অবস্থায়, শুধু
  `:p0` slot-এ — synthetic registration-এর প্রমাণ নয়। আসল প্রমাণ: অন্য slot-এ Credit
  পেজ কনটেন্টসহ লোড হওয়া।
- Patch 103 অবস্থা: **অপ্রমাণিত (ফোন প্রমাণ বাকি)।** #26-তে Credit চেষ্টাই হয়নি (০ tap)। (c)-র মতোই — একই renderer bind + Trichrome dex ঠিক হলে Credit পেজও লোড হওয়ার কথা; আলাদা প্রমাণ লাগবে (loadUrl + ফেচ + রেন্ডার)।

## (e) Mako ৩০ সেকেন্ড খোলা থাকে, 0 FATAL

- ফ্লো: Mako খুলে ৩০ সেকেন্ড খোলা থাকে, কোনো FATAL/tombstone/SIGSEGV নেই।
- প্রমাণ: ৩০ সেকেন্ডের উইন্ডোতে 0 FATAL + `:p0` মেমরি স্থির/স্থিতিশীল (MEMORY লাইন) +
  `=== LOGCAT DIARY ===` সেকশনে ওপেন থেকে পুরো লগ।
- Patch 100 অবস্থা: **অপ্রমাণিত (ফোন প্রমাণ বাকি)।** Diagnostics #17-তে `:p0` 246.9MB-তে
  স্থির ছিল (23:11:37–23:13:53), কিন্তু সেটা Patch 100-র আগের বিল্ড।
- Patch 101 অবস্থা: **অপ্রমাণিত (ফোন প্রমাণ বাকি)।** Part 2 mitigant (Pine debug flag
  gate + File hook + getCallbacks cache + OsStub cap) এই ফ্লোর প্রার্থী — কিন্তু
  **Part 5 সংশোধন:** Diagnostics #18-র MEMORY section session 2-তে stale
  (`:p0=17189:228.5MB` repeat, am_kill-এর সাথে মেলে না) — তাই (e)-র মেমরি প্রমাণ
  am_pss লাইন দিয়ে নিতে হবে, MEMORY section দিয়ে নয়। লক্ষ্য: `:p0` PSS লগইন জুড়ে
  ~800 MB-এর অনেক নিচে থাকা।
- Patch 102 অবস্থা: **অপ্রমাণিত (ফোন প্রমাণ বাকি)।** এই প্যাচ মেমরি ছোঁয়নি। #22-তে
  MEMORY আবার frozen (Mako `:p0` 28733 ~915 MB, `:p3` 31626 ~1.18 GB — দুটোই single
  sample, বৃদ্ধি অপ্রমাণিত)।
- Patch 103 অবস্থা: **অপ্রমাণিত (ফোন প্রমাণ বাকি)।** এই প্যাচ মেমরি ছোঁয়নি। #26-তে PEM force-stop লাইন ০, কিন্তু ২টা ব্যাখ্যাহীন restart (19:21:56, 18:46:54) — ৩০ সেকেন্ড খোলা থাকার প্রমাণ পরের instrumented run-এ আবার নিতে হবে।

## (f) MakoGate verified + 11/11 + 31/31

- ফ্লো: MakoGate হুক ইনস্টল হয়, গেট পাস করে।
- প্রমাণ: Hook Audit / Live Trace-এ `[MAKO-GATE] libapp.so build verified` → `11/11` → `31/31`।
  (নোট: Diagnostics #17-তে এগুলো Hook Audit/Live Trace-এ ছিল, logcat diary-তে 0 MAKO-GATE
  লাইন — গেটের প্রমাণ diary-তে খুঁজতে হবে না।)
- Patch 100 অবস্থা: **অপ্রমাণিত (ফোন প্রমাণ বাকি)।** Patch 100 MakoGate ছোঁয়নি, কিন্তু
  নতুন বিল্ডে আবার যাচাই না হওয়া পর্যন্ত "আছে" বলা যাবে না।
- Patch 101 অবস্থা: **অপ্রমাণিত (ফোন প্রমাণ বাকি)।** Part 2 Pine-debug গেটের পরেও
  11/11 + 31/31 আসতে হবে — Pine লাইন বন্ধ থাকলে (tracing off) গেটের প্রমাণ Hook
  Audit / Live Trace-এ খুঁজতে হবে, logcat diary-তে Pine লাইন খুঁজে নয়।
- Patch 102 অবস্থা: **অর্ধ-প্রমাণিত — 4 Mako start-এর 2টায় PROVEN।** Diagnostics #22-তে
  MakoGate 2 of 4 starts-এ live ছিল (11/11 + 31/31); Dio collapse টানা ৩য় export-এ
  অনুপস্থিত; Mako-তে 0 FATAL। বাকি 2 starts-এ গেটের প্রমাণ নেই — এই প্যাচ MakoGate
  ছোঁয়নি, তাই 4/4 প্রমাণ নতুন বিল্ডে আবার নিতে হবে।
- Patch 103 অবস্থা: **LIVE — #26-তে আবার প্রমাণিত (11/11 + 31/31)।** এই প্যাচ MakoGate ছোঁয়নি; গেটের প্রমাণ নতুন বিল্ডে আবার নিতে হবে।

## (g) vcam আসল-কল পথ (আলাদা অ্যাপ — CloneLab প্যাচ দিয়ে পরীক্ষিত নয়)

- ফ্লো: আসল Mako ভিডিও কল, vcam দিয়ে আসল ক্যামেরা অন্য প্রান্তে যায় (অডিও মোড
  `video_audio` সেট করা থাকলে)।
- প্রমাণ: আসল কলে অন্য প্রান্তে আসল ক্যামেরা দেখা যায় + vcam লগে `joinChannelWithOptions`
  হুক লাইন (Fix 8-র dump লাইন)।
- Patch 100 অবস্থা: **CloneLab প্যাচের আওতার বাইরে — কখনোই এই ফাইল দিয়ে "প্রমাণিত" লেখা
  যাবে না।** vcam আলাদা অ্যাপ (bestforme), CloneLab প্যাচ vcam কোড ছোঁয় না। ইউজারের আসল
  কলের টেস্টই একমাত্র প্রমাণ।
- Patch 101 অবস্থা: **আওতার বাইরে — ছোঁয়া হয়নি, অপরিবর্তিত।**
- Patch 102 অবস্থা: **আওতার বাইরে — ছোঁয়া হয়নি, অপরিবর্তিত।** #22-তে নতুন তথ্য:
  vcam DiagnosticLog SIGSEGV (15:09:11.995, `pruneLimited` null deref) — vcam-সাইড
  ফিক্সের প্রার্থী (Fix 9), CloneLab প্যাচে নয়। আসল-কল পথ এখনো অপ্রমাণিত।
- Patch 103 অবস্থা: **আওতার বাইরে — ছোঁয়া হয়নি, অপরিবর্তিত।**

## Patch 100-র নিজের অবস্থা (সংক্ষেপে)

- zip থেকে যাচাই করা হয়েছে: F1–F6 + Q2 কোড লেখা আছে, সব পুরনো মার্কার (P89–P99+fix1)
  অক্ষত, ব্রেস/ব্যালান্স + Kotlin ≤1.4 স্ক্যান + প্রতিটা নতুন কল-সাইটের সিগনেচার হাতে মেলানো।
- ফোনে প্রমাণ হয়নি: (a)–(f) সবকটাই ফোন টেস্ট বাকি; (g) আলাদা অ্যাপ।
- double-unbind মেকানিজম "leading, not proven" — F1/F3-র লগ লাইনই ফোনে সেটা প্রমাণ করবে
  (F3 "swallowed double-unbind" লাইন + তারপর ক্র্যাশ না হওয়া = প্রমাণ)।
