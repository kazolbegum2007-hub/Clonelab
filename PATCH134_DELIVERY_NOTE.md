# Patch 134 — Claude audit: gate N/A / SKIPPED / error screen / result verify

## যা হলো
1. **BuildFields N/A আলাদা**: Android-এ field-ই নেই (যেমন SOC_MODEL,
   API 31-এর আগে) = `NA_SDK`, block নয় — ওই পথে আসল মান যাওয়ার
   উপায় নেই। Profile-এ মান নেই (custom model) = আগের মতোই `REAL`
   (আসল field থেকে যায়) → FAILED → block; error screen-এ table
   model বেছে নিতে বলা আছে। Write ব্যর্থ = `REAL` → block।
   প্রতিটা write-এর পর **readback যাচাই**: মান মিললেই PROFILE।
   খালি result = FAILED (আগে ভুল OK হতে পারত)।
2. **SKIPPED critical block**: critical hook SKIPPED হলে (service-এর
   নাম বদল/অনুপস্থিত, apply অসম্পূর্ণ) বা key-ই না থাকলে
   (never attempted) clone block — শুধু স্পষ্ট SDK N/A reason পাশ।
   `fake.IOCore.enableRedirect` এখন OK-ও record করে (আগে শুধু
   FAILED, তাই "চলেছে" আর "চলেইনি" আলাদা করা যেত না)।
3. **Error screen, kill loop নয়**: block হলে host main process-এ
   স্থায়ী error screen (কোন hook ব্যর্থ নামসহ), তারপর :black দিয়ে
   intentional stop (stub service record সরিয়ে kill — sticky
   restart হয় না, Patch 115 পথ)। Splash ঝুলবে না, loop হবে না।
4. **Result verification**: gate-এ Build.MODEL/BRAND/FINGERPRINT ও
   ro.product.model public API দিয়ে পড়ে profile-এর সঙ্গে মেলানো
   হয়; mismatch = block। Install ফিরলেই প্রমাণ ধরা হয় না।
5. Diagnostics: PROFILE / NA_SDK / REAL আলাদা count, header Patch134।

## সীমা / NOT_DONE
- Compile প্রমাণ GitHub Actions green-ই; ফোনে test হয়নি।
- Gate আগের মতোই শুধু guest main process block করে; secondary
  process warning-only (kill করলে respawn loop — Patch 133 সিদ্ধান্ত)।
- Custom model profile এখন block হবে (আসল BOARD/HARDWARE/SOC
  থেকে যেত বলে) — table model বেছে নিলে খুলবে।
- LibcHook কোনো app-এর জন্য বন্ধ থাকলে সেই clone block হবে
  (NativePropertyHook SKIPPED) — error screen-এ চালু করতে বলা আছে।
- কোনো ROM-এ critical service সত্যিই না থাকলে clone block হবে,
  error screen-এ নাম দেখাবে — সেটাই এই নকশার উদ্দেশ্য।
- আক্ষরিক "কোনো মুহূর্তেই না" অসম্ভব (syscall/attestation/IP) —
  Claude audit-এর সীমা অপরিবর্তিত।

## Test (ফোনে)
1. Actions green → install (uninstall লাগবে না)।
2. CloneLab খুলুন — host কখনো আটকাবে না।
3. Mako খুলুন — Diagnostics-এ `Patch134.Gate.passed`।
4. Call + re-call, Task, login।
5. Block হলে error screen-এ failed নাম দেখুন, splash ঝুলে থাকবে না।
