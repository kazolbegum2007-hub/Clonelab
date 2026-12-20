# Patch 124 — Chromium-কে guest নাম দেখানো

- B: Chromium caller-এর জন্য Context.getPackageName() guest নাম ফেরত দেয় (শুধু org.chromium frame থাকলে, host result হলেই scan)।
- A: Chromium host package query-তে guest PackageInfo/ApplicationInfo, fallback আসল host record, কখনো null না।
- অন্য caller-এর deny আগের মতোই। Fail-open: কিছু ভাঙলে আগের আচরণ।

Test: Mako খোলা → Task (H5 load, login টিকে আছে কিনা) → Claude WebView/login page → একটা call → Diagnostics-এ host query লাইন কমেছে কিনা।
Compile এখানে প্রমাণ হয়নি; GitHub Actions green-ই প্রমাণ।

Log marker: Diagnostics/LiveTrace-এ `Patch124.Chromium` লাইন — event=guest-name-served / guest-record-served-* / fallback-* , guest package, count (প্রথমবার, তারপর 10/50/100...), reason। Spam হবে না।
