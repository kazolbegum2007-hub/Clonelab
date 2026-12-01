# CloneLab Patch — কী বদলানো হয়েছে

বেস: `Clonelab-main__4__0_u1er.zip`-এর বাইরের (নতুন) কপি — `Clonelab-main/`।
এই প্যাচ জিপে শুধু বদলানো আর নতুন ফাইল আছে। রেপো রুটে আনজিপ করলেই
Replace / Add হয়ে যাবে। ভেতরে `Clonelab-main/Clonelab-main/` নেস্টেড
ফোল্ডার নেই।

## কীভাবে লাগাবেন
1. রেপো রুটে এই জিপ আনজিপ করুন (overwrite করুন)।
2. GitHub-এ push করুন, অথবা `unzip-and-build.yml` চালান।
3. নতুন APK বানিয়ে আগেরটা uninstall করে ইনস্টল করুন, তারপর নিচের
   টেস্টগুলো করুন।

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

## টেস্ট করার তালিকা (ফোনে)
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
