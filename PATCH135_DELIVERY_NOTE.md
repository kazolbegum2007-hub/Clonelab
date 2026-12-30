# Patch 135 — external root null: host না-খোলার fix

## কারণ
`BEnvironment`-এর external root static initializer-এ একবারই নেওয়া
হতো: `getExternalFilesDir("blackbox")`। External storage তৈরি না
থাকলে Android এখানে **null** দিতে পারে। তখন:
- `load()`-এ `FileUtils.mkdirs(null)` → NPE, host খুলতেই ব্যর্থ।
- `getExternalUserDir()`-এ `new File(null, child)` → NPE।
- null-টা process-এর সারাজীবন frozen থাকত, retry হতো না।

## যা হলো
1. **FileUtils.mkdirs null guard**: `mkdirs(File)` null হলে কিছুই
   করে না, `mkdirs(String)` null/খালি হলেও তাই। কোনো caller-ই
   আর এই পথে NPE খাবে না।
2. **BEnvironment external root lazy + retry + internal fallback**:
   প্রথম ব্যবহারে external root ৩ বার retry; পেলে আগের মতোই
   external root (`Patch135.ExternalRoot.served` marker log-এ)।
   না পেলে এই process-এর জন্য internal fallback
   `blackbox/external` (`Patch135.ExternalRoot.fallback` marker,
   কারণসহ)। পরের process launch-এ আবার external retry হবে।
   এক process-এর ভেতরে root বদলায় না (sticky) — এক session-এর
   external data দুই tree-তে ভাগ হবে না।
3. Diagnostics header এখন Patch135।

## সীমা / NOT_DONE
- Compile প্রমাণ GitHub Actions green-ই; ফোনে test হয়নি।
- Fallback চলাকালীন লেখা external data internal tree-তে থাকবে;
  পরে external ফিরলে সেই data external tree-তে নিজে থেকে যাবে
  না (marker দেখে বোঝা যাবে কোন root served করেছে)।
- Sticky শুধু per-process: external এক process-এর resolve-মুহূর্তে
  null আর অন্যের সময় ঠিক থাকলে সেই session-এ process ভেদে root
  ভাগ হতে পারে (backup/clear/restore ভুল tree দেখতে পারে)।
  আগের আচরণ ছিল সরাসরি crash, তাই এটা regression নয়।
- Retry ৩ বার delay ছাড়া — storage mount-এ দেরি হলে fallback-ই
  চলবে ওই process-এর সারাজীবন।
- Marker diagnostics export-এ আসার জন্য LogcatTee/LogcatReader
  দুই filter-এই `Patch135` যোগ করা হয়েছে।
- `sVirtualRoot` (cache dir থেকে) আগের মতোই static — ওটা null
  হওয়ার পরিচিত পথ নেই, ছোঁয়া হয়নি।

## Test (ফোনে)
1. Actions green → install (uninstall লাগবে না)।
2. CloneLab খুলুন — host খুলতে হবে।
3. Mako খুলুন — login/Task/call আগের মতো।
4. Diagnostics-এ `Patch135.ExternalRoot.served` (স্বাভাবিক) বা
   `.fallback` (external অনুপস্থিত ছিল) marker দেখুন।
