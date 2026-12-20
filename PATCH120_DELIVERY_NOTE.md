# Patch 120 — running-check fix + manual clean buttons

User approved 2026-12-20, manual design: "মেন্যুয়ালি ক্লিয়ার বা কপি করা যাবে সে ব্যাবস্থা রাখলেই তো হয় কেউ বাধা দিতে পারবে না"

## কেন 119 আটকে ছিল
- Patch 119-এর নিয়ম ছিল যেকোনো `:pN` slot বেঁচে থাকলেই clean skip। Full stop-এর পর system নিজে job-service slot আবার চালু করায় পুরনো profile-এর quarantine দুইবার skip হয়েছে (2026-12-20 সকাল, log প্রমাণিত)।
- আরও একটা bug: WorkManager-এর DB থাকে `no_backup/`-এ, 119 শুধু `databases/` খুঁজতো — inventory-তে WorkDB row line আসতো না, clean-ও DB পেত না।

## 120-তে যা আছে
1. **Running-check বিস্তারিত কারণসহ:** auto path সাবধানীই আছে (orphan clone ঝুঁকি, audit B1) — যেকোনো slot বেঁচে থাকলে auto skip, কিন্তু log-এ লেখা থাকবে কোন slot আটকালো (`slot-alive[...]` / `target-running[...]` / `unknown-...`)। Job-slot false-positive-এর সমাধান manual বোতাম।
2. **Manual বোতাম (Settings):** Manual quarantine (.bak), Manual clean এখনই, Restore .bak — profile/app বেছে, confirm dialog (আগে clone Stop সতর্কতা), তারপর চলবে। Running-check বাধা দিতে পারবে না। Login/chat/shared_prefs কখনো মোছে না।
3. **WorkDB খোঁজা:** `no_backup/` + `databases/` দুটোতেই। Inventory-তে WorkDB dir/rows/terminal আর `.bak` আছে কিনা সবসময় ছাপা হবে।
4. Switch auto-clean আগের মতোই (OFF=নাম বদল, ON=আসল clean, শেষ-হওয়া সব record প্রতিবার)।

## Phone test
Actions green → 119-এর উপর uninstall ছাড়া install → পুরনো profile Mako লাল Stop → Settings → Manual quarantine → Profile 0 Mako বেছে confirm → toast দেখো → Mako খুলে সময় মাপো (আগে ৩১–৪২s) + login/chat অক্ষত কিনা → Diagnostics export + log পাঠাও। Stall কমলে switch ON করে স্থায়ী auto-clean। সমস্যা হলে Manual restore।

কম্পাইল এখানে প্রমাণ হয়নি — GitHub Actions green-ই প্রমাণ, phone test বাকি।
