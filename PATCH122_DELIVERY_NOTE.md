# Patch 122 — storage path-এ host নাম লুকানো + .bak মোছা + Force Stop popup

User-approved 2026-12-20। তিনটি item, প্রতিটি safety-gate করা।

## 1. Clone app-এর দেখা storage path-এ `com.clonelab.app` লুকানো

আগের অবস্থা (code audit): Patch 72 ইতিমধ্যে 10টি singular Context
getter (`getDataDir/getFilesDir/getCacheDir/getDatabasePath/
getCodeCacheDir/getNoBackupFilesDir/getDir/getExternalFilesDir/
getExternalCacheDir/getObbDir`) fake path `/data/user/0/<pkg>/...`
দেয়, File-এর native method swap + SQLite rewrite + IOCore redirect
দিয়ে IO চলে। `Environment` external path আগেই clean। বাকি leak
ছিল ApplicationInfo field, plural getter, DE storage, code path।

এই patch-এ ঢাকা হলো (সবই redirect-backed — presented path খুললে
আসল ফাইলই পাওয়া যাবে, IO ভাঙবে না):

- `Context.getApplicationInfo()` — framework-এর instance না বদলে
  rewritten copy: `dataDir` → `/data/user/<hostUid>/<pkg>`,
  `deviceProtectedDataDir` → `/data/user_de/<hostUid>/<pkg>`,
  storage-installed clone-এর `sourceDir/publicSourceDir/
  splitSourceDirs` → `/data/app/<pkg>/...`, hidden credential/
  device-encrypted dir ও host record থেকে আসা `scanSourceDir/
  scanPublicSourceDir` সহ। System-installed clone-এর sourceDir
  আগেই clean, ছোঁয়া হয়নি।
- PackageManager query ফলাফল: `getApplicationInfo/getPackageInfo/
  getInstalledApplications/getInstalledPackages` এবং
  activity/service/provider/receiver/resolve info-র ভেতরের
  ApplicationInfo — শুধু নিজের package-এর record।
- Plural getter: `getExternalFilesDirs/getExternalCacheDirs/
  getExternalMediaDirs/getObbDirs` (File[] element rewrite)।
- `getPackageCodePath/getPackageResourcePath/
  getSharedPreferencesPath`।
- Device-protected (DE) context-এর getter: DE family এখন rewrite
  map-এ, IOCore-এ নতুন redirect
  `/data/user_de/<hostUid>/<pkg>` → আসল DE dir।
- App-dir redirect: `/data/app/<pkg>/` → আসল blackbox app dir
  (trailing slash, sibling package-এ ভুল match হবে না)।
- প্রতিটি family install-time probe দিয়ে যাচাই: redirect না
  থাকলে ওই family-র rewrite বন্ধ (fail-closed), ভুয়া path দিয়ে
  IO ভাঙা হবে না। HookHealth-এ নতুন 9টি row
  (`fake.DataPath.Context.*` + `fake.DataPath.PMApplicationInfo`)।

সৎভাবে যা এখনো leak (ইচ্ছে করে ছোঁয়া হয়নি, কারণ IO ভাঙতো):

- `nativeLibraryDir` blackbox lib dir-এ থাকলে: fake lib path-এর
  কোনো consistent redirect backing নেই (Java trie shortest-prefix
  নেয়, native rule অন্য জায়গায় যায় — `File.exists` আর dlopen
  অমিল হতো)। Host lib dir ব্যবহার হলে আগেই clean।
- অন্য virtual package-এর record (installed list-এ): এই process-এ
  তাদের fake path-এর redirect নেই; ভুয়া path দিলে IO host-এর
  আসল data dir-এর দিকে যেতে পারতো।
- Reflection দিয়ে LoadedApk-এর field (`mDataDir/mLibDir/mAppDir`)
  পড়লে আসল path — field read hook করা যায় না।
- Native channel: `/proc/self/maps` (host APK/lib path),
  unhooked native code-এর `/proc/self/cmdline` read (Java/hooked
  পথে cmdline আগেই fake), `/proc/self/environ`, MediaStore-এর
  DATA column। এগুলো এই patch-এর বাইরে।

## 2. Manual Clean পুরনো .bak-ও মোছে

Tile বা Settings — যেখান থেকেই Manual Clean, এখন quarantine-এর
`androidx.work.workdb*.patch119.bak` set (no_backup + databases
দুটোতেই) আর marker স্থায়ীভাবে মুছে যায়। Exact filename, শুধু
regular file, symlink ছোঁয়া হয় না। Toast-এ কয়টি ফাইল/কত KB
মুছলো দেখায়। এরপর Restore করলে ".bak পাওয়া যায়নি" আসবে —
confirm dialog-এ আগেই সতর্ক করা আছে। Login/chat/shared_prefs/
files/NIM আগের মতোই কখনো মোছা হয় না।

## 3. চলমান app-এ Manual Clean → Force Stop popup

Tile-এর নীল Clean আর Settings-এর Manual Clean দুটোতেই: clone
চলমান থাকলে popup — "Force Stop + Clean" চাপলে আগে Force Stop,
process record clear হওয়ার অপেক্ষা (সর্বোচ্চ ~3 সেকেন্ড), তারপর
clean নিজে নিজে। তখনো চলমান থাকলে clean বাতিল, কিছু মোছা হয়
না, toast জানায়। বন্ধ থাকলে আগের confirm flow-ই। Running state
জানা না গেলে (binder ব্যর্থ) আগের confirm flow (fail-open)।
Quarantine/Restore-এর flow বদলায়নি।

কম্পাইল এখানে প্রমাণ হয়নি — GitHub Actions green-ই প্রমাণ।
Phone test: 121-এর উপর uninstall ছাড়া install → Mako খুলে
login/chat/call ঠিক আছে কিনা → চলমান অবস্থায় tile Clean চেপে
Force Stop popup → clean toast-এ .bak মোছার হিসাব → আবার খুলে
login/chat অক্ষত + cold open আগের মতো দ্রুত কিনা → Diagnostics
export-এ HookHealth `fake.DataPath.*` row গুলো OK কিনা।
