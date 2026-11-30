# CloneLab Upgrade v4 — কাজের অবস্থা

## এই প্যাকেজে বাস্তবায়িত

- প্রতি virtual user-এর জন্য CloneLab-owned `Profile ID` ও `Test Fingerprint Token` স্থায়ীভাবে SharedPreferences-এ সংরক্ষণ; metadata write synchronous commit দিয়ে নিশ্চিত করা হয়।
- Toolbar subtitle-এ long-press করলে বর্তমান virtual user-এর Profile ID ও Test Token দেখা যায়।
- App uninstall flow-তে `Keep Profile Data`, `Fresh Profile Next Install`, এবং `Cancel` পছন্দ রয়েছে।
- Keep Data নির্বাচন করলে নির্বাচিত package/user-এর virtual internal, device-encrypted ও external app-data directory CloneLab-এর private storage-এ backup হয়।
- Backup সম্পূর্ণ হওয়ার পরেই completion marker লেখা হয়; staging/rename ব্যবহারে অসম্পূর্ণ backup valid backup হিসেবে ধরা হয় না।
- Reinstall সফল হলে package ও user মিলিয়ে backup যাচাই করে data restore হয়। Restore সফল না হওয়া পর্যন্ত backup মুছে ফেলা হয় না, ফলে retry করা যায়।
- Fresh নির্বাচন করলে uninstall সফল হওয়ার পর পুরোনো backup মুছে নতুন virtual profile metadata তৈরি হয়। Uninstall ব্যর্থ হলে আগের backup অক্ষত থাকে।
- শেষ app uninstall হলেও virtual user/profile metadata অকারণে মুছে না যাওয়ার ব্যবস্থা রাখা হয়েছে।

## পরিচয় ও নিরাপত্তার সীমা

`Profile ID` এবং `Test Fingerprint Token` হলো CloneLab-এর নিজস্ব QA/test metadata। এগুলো Android-এর আসল IMEI, serial, hardware-backed identifiers, biometric sensor বা অন্য অ্যাপের device identity পরিবর্তন করে না। Play Integrity, SafetyNet, anti-fraud বা anti-cheat bypass করা হয়নি।

## যাচাইয়ের ফল

- ZIP archive integrity: যাচাই করা হয়েছে।
- XML resource well-formedness: যাচাই করা হয়েছে।
- Source-level feature assertions: যাচাই করা হয়েছে।
- Android Gradle build: **চালানো যায়নি** — Gradle 6.7.1 distribution ডাউনলোডের সময় `services.gradle.org` DNS/network unavailable (`UnknownHostException`)।
- Device/emulator runtime tests: **চালানো হয়নি**।

## ডিভাইসে পরবর্তী acceptance test

1. User 1 ও User 2-তে একই test APK ইনস্টল করে data আলাদা আছে নিশ্চিত করা।
2. User 2-তে app data তৈরি করে `Keep Profile Data` দিয়ে uninstall করা।
3. একই package আবার User 2-তে install করে saved data restore হয়েছে নিশ্চিত করা।
4. User 1-এ একই package install করে User 2-এর backup/data সেখানে না এসেছে নিশ্চিত করা।
5. User 2-তে `Fresh Profile Next Install` দিয়ে uninstall করে reinstall; নতুন Profile ID/Test Token এবং খালি app data নিশ্চিত করা।
6. Backup চলাকালে বা restore চলাকালে app বন্ধ/ত্রুটি হলে backup retry করা যায় কি না পরীক্ষা করা।
7. Android 11+ এবং সমর্থিত পুরোনো Android সংস্করণে permission/storage আচরণ যাচাই করা।

**গুরুত্বপূর্ণ:** Runtime acceptance tests পাস না হওয়া পর্যন্ত এই build-কে production-ready বলা যাবে না।
