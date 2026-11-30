# CloneLab — পরবর্তী আপগ্রেড পাস (বাংলা)

## এই প্যাকেজে নিশ্চিতভাবে যা আছে
- আগের Premium UI pass-এর XML resource পরিবর্তনগুলো রাখা হয়েছে।
- আগের `UPGRADE_AUDIT_BN.md` রাখা হয়েছে।
- এই নথিতে source audit, build সীমাবদ্ধতা, এবং per-clone isolation-এর নিরাপদ acceptance criteria যোগ করা হয়েছে।

## সোর্সে পাওয়া বিদ্যমান ফিচার
- Virtual app install / launch / uninstall / clear-data এবং virtual-user ভিত্তিক clone management
- Xposed module list/manager ও enable/hide preference
- Fake Location manager
- Google Mobile Services environment manager
- Native libc hook manager/preferences
- Per-app Java/Dex hot-fix patch selection, save, clear এবং restart-to-apply flow
- App shortcut, per-user remarks, process refresh এবং floating rocker overlay

উপরের তালিকা সোর্সে থাকা implementation/entry points-এর audit; প্রতিটি Android version-এ runtime success-এর নিশ্চয়তা নয়।

## Per-clone আলাদা environment — লক্ষ্য ও সীমা

ব্যবহারকারীর প্রত্যাশা: Clone A ও Clone B যেন আলাদা virtual app instance/user হিসেবে নিজেদের app data, settings, cache, files এবং অনুমোদিত test configuration ধরে রাখে। Clone তালিকায় প্রতিটি instance-এর নিজস্ব নাম/label ও profile summary দেখা উচিত।

### গ্রহণযোগ্য QA scope
- প্রতিটি virtual clone-এর জন্য আলাদা local profile record (clone/user ID key করে)।
- Profile-এ কেবল developer-owned app testing-এর non-sensitive presentation/configuration data রাখা: test label, locale, timezone preference, display density/resolution preset, এবং synthetic test fixture values।
- প্রতিটি clone-এর profile CRUD, persistence, reset-to-default এবং export/import tests।
- UI-তে “Virtual test profile” বলে স্পষ্ট চিহ্নিত করা; বাস্তব hardware identity বলে উপস্থাপন নয়।

### এই পাসে ইচ্ছাকৃতভাবে করা হয়নি
- IMEI/MEID/serial/Android ID বা hardware-backed identifiers জাল করে তৃতীয়-পক্ষ অ্যাপকে অন্য ডিভাইস হিসেবে দেখানো।
- Play Integrity/SafetyNet, anti-fraud, anti-cheat, account limits, বা অ্যাপের security controls এড়িয়ে যাওয়ার ব্যবস্থা।
- Fingerprint values পরিবর্তন করে বাস্তব ডিভাইস attestation-এ প্রভাব ফেলার দাবি।

এ ধরনের কাজ নিরাপত্তা/বিশ্বাসযোগ্যতা যাচাই এড়িয়ে যেতে পারে। তাই এই প্যাকেজে সেগুলো implement করা হয়নি।

## Build configuration যাচাই
এই repository-র বর্তমান configuration:
- Android Gradle Plugin: 4.0.1
- Gradle wrapper: 6.7.1
- প্রয়োজনীয় Gradle JDK: 11
- compileSdk: app module-এ 29 (root ext-এ 30 সেট করা আছে)
- targetSdk: 30
- NDK: workflow-এ 21.4.7075529

এই কাজের execution environment-এ JDK 21 পাওয়া গেছে এবং Android SDK/NDK installation পাওয়া যায়নি। Gradle 6.7.1 + AGP 4.0.1-এ JDK 21 সমর্থিত নয়। ফলে এখানে APK compile বা runtime test চালানো হয়নি। Build সফল হয়েছে—এমন দাবি করা হচ্ছে না.

## Build ও acceptance checklist
1. JDK 11 দিয়ে `./gradlew assembleCloneLab64Debug --stacktrace` চালান।
2. CI artifact-এ APK তৈরি হয়েছে কিনা যাচাই করুন।
3. দুইটি clone তৈরি করে নিশ্চিত করুন: app data, cache, files, preferences এবং clear-data operation পরস্পর থেকে আলাদা।
4. Clone A-তে test preference বদলে Clone B খুলে দেখুন—B অপরিবর্তিত থাকতে হবে।
5. Clone A clear-data করলে original app এবং Clone B অক্ষত থাকতে হবে।
6. Restart-এর পর clone labels ও test profiles বজায় আছে কিনা দেখুন।
7. Fake Location, GMS, Xposed, libc hook ও hot-fix আলাদাভাবে test করুন; প্রতিটি feature-এর ফলাফল ও Android version নথিভুক্ত করুন।

## পরবর্তী বাস্তব implementation-এর ক্রম
1. JDK 11 toolchain-এ clean build এবং compile errors ঠিক করা।
2. Existing clone/user ID lifecycle-এ per-clone QA profile persistence যুক্ত করা।
3. Profile UI ও reset/export/import।
4. Clone isolation unit/instrumentation tests।
5. Android 15/16 device testing এবং regression fixes।

## এই implementation pass-এ যোগ করা হয়েছে
- `VirtualProfileStore`: প্রতিটি virtual user ID-এর জন্য CloneLab-owned Profile ID ও Test Token তৈরি/সংরক্ষণ করে। Main toolbar subtitle-এ long-press করলে এগুলো দেখা যায়; সাধারণ tap দিয়ে আগের মতো user remark edit করা যায়।
- Empty virtual user auto-delete বন্ধ করা হয়েছে, যাতে সব অ্যাপ uninstall হলেও user/profile record অকারণে হারিয়ে না যায়।
- App uninstall dialog-এ `Keep data & profile` এবং `Fresh profile next install` অপশন যোগ করা হয়েছে।
- Keep option বাছলে ঐ virtual user/package-এর internal, device-encrypted ও external app-data directory CloneLab-এর private files area-তে কপি হয়। একই package ঐ user-এ পুনরায় install সফল হলে backup restore করে backup সরিয়ে দেওয়া হয়।
- Fresh option বাছলে পুরোনো backup মুছে যায় এবং ওই virtual user-এর CloneLab-owned test token নতুন করে তৈরি হয়।

### গুরুত্বপূর্ণ implementation সীমা
- Test Token কেবল CloneLab-এর নিজস্ব profile metadata; এটি Android-এর প্রকৃত Build.FINGERPRINT, IMEI, MEID, serial, Android ID বা biometric hardware বদলায় না। এই pass-এ guest/third-party app-এ hardware identity inject করার ব্যবস্থা নেই।
- Keep Data backup-এর restore সফলতা এই environment-এ Android runtime-এ যাচাই করা যায়নি। বড় app data backup হলে storage প্রয়োজন হবে। CloneLab uninstall/clear-data করলে CloneLab-এর private backup-ও মুছে যাবে।
- Backup restore কেবল একই virtual user ID ও একই package name-এর জন্য। App update/signature compatibility এবং app-specific encryption state বাস্তব ডিভাইসে পরীক্ষা করতে হবে।
- Fresh option user-level Test Token ঘোরায়; অর্থাৎ ঐ virtual user-এর profile metadata বদলায়, শুধু একটি package-এর জন্য আলাদা device identity তৈরি করে না।
- Build চেষ্টা করা হয়েছিল, কিন্তু Gradle wrapper distribution download করতে network DNS unavailable হওয়ায় compile শুরু হয়নি। APK তৈরি হয়নি; runtime tests-ও NOT RUN।
