# CloneLab Audit Ledger

Phase 0 (Map) completed on 2027-01-02. No code was changed in Phase 0.
No finding is recorded yet; findings will be added only with file path,
line number, exact code line(s), and a concrete failing input or sequence,
or else labelled SUSPECT and left unchanged.

Fail-closed rule set by Eftia on 2027-01-02: some business hooks in the app
have deliberate exemptions. Apart from those exemptions, if a real host
value/data is about to reach a clone, the clone must be stopped before it
goes. An exemption must be identified from the code, not guessed; a path
that only returns empty or only logs a marker does not satisfy this rule
unless it is one of those deliberate business exemptions.

Protected working behavior (do not break):
- Cloned apps open and run; native login works.
- Mako (`com.matchu.machat`) WebView page is logged in. This depends on
  `gluedTail250(...)` in `WebViewUserAgentHook.java`; `loginKeys253(...)`
  in `WebViewClientWrapper.java` is a related diagnostic. Do not remove or
  rewrite the User-Agent merge.

| ID | Area | File:line | Severity | Evidence | Status |
|---|---|---|---|---|---|
| BLD-01 | Build/native | `Bcore/pine-core/src/main/cpp/CMakeLists.txt:7` | Medium | `set(LINKER_FLAGS "-fuse-ld=lld -ffixed-x18 -Wl,--hash-style=both -Wl,--unresolved-symbols=ignore-all")` applied unconditionally at lines 12-14, while `Bcore/pine-core/build.gradle:22` has `abiFilters 'armeabi-v7a', 'arm64-v8a'` and `app/build.gradle:35` CloneLab32 uses `abiFilters "armeabi-v7a"`. Host clang 23.1.8 rejects `-ffixed-x18` for `armv7a-linux-androideabi21` (`error: unsupported option '-ffixed-x18'`) and accepts it for aarch64. Failing sequence: build 32-bit flavor or upgrade NDK/clang, link `libpine.so` for armeabi-v7a. Whether pinned NDK 21.4.7075529 clang rejects it is UNVERIFIED (no NDK here), and the working 64-bit CI build may already compile the armeabi-v7a library variant. | SUSPECT |
| BLD-02 | Build/test | `android-mirror/src/test/java/top/niunaijun/android_mirror/ExampleUnitTest.java:3` | Low | `import org.junit.Test;` and line 5 `import static org.junit.Assert.*;`, but no `junit`/`testImplementation` exists in any `*.gradle` file and `android-mirror/build.gradle:29-34` declares only appcompat, black-fake, BlackReflection. `DELETE_FILES.txt:9` already lists this file for deletion but it is still present. Failing sequence: `./gradlew :android-mirror:testDebugUnitTest` should fail with `package org.junit does not exist`. SUSPECT because Gradle could not be run here and transitive deps were not inspected; zero impact on `assembleCloneLab64Debug`. | SUSPECT |
| BLD-03 | Build/AIDL | `Bcore/src/main/aidl/top/niunaijun/blackbox/entity/location/BLocationConfig.aidl:1` | Low | Declares `package top.niunaijun.blackbox.core.system.location;` with `parcelable BLocationConfig;` (line 3), but the Java class is `top.niunaijun.blackbox.entity.location.BLocationConfig` (`Bcore/src/main/java/top/niunaijun/blackbox/entity/location/BLocationConfig.java:11`), matching the AIDL directory, not its declared package. Only package/path mismatch among 55 AIDL files. Nothing breaks today (no AIDL imports it); first AIDL interface importing `top.niunaijun.blackbox.entity.location.BLocationConfig` would fail AIDL compilation. | SUSPECT |
| BLD-04 | Build/native | `Bcore/build.gradle:31-34` | Low | Bcore CMake externalNativeBuild declares no `-DANDROID_STL=...`; the only active ANDROID_STL in the project is `Bcore/pine-core/build.gradle:21` `arguments '-DANDROID_STL=c++_static'`. Bcore C++ uses STL types heavily, so `libblackbox.so` relies on the AGP 4.0.1/NDK 21 toolchain default. Works today; risk is an AGP/NDK upgrade changing the default. No evidence STL types cross the libblackbox/libpine boundary. | SUSPECT |
| CRS-01 | Crashes | `Bcore/src/main/java/top/niunaijun/blackbox/fake/frameworks/BlackManager.java:38-41` | High | `catch (Throwable e) { e.printStackTrace(); return null; }` — `getService()` returns null when `:black` is dead; 127 `getService().` derefs in `fake/frameworks/`, about 103 sites in 8 files catch only `RemoteException` (e.g. `BPackageManager.java:86-89` `return getService().resolveActivity(...)`), and `BActivityManager.scheduleBroadcastReceiver` has no try. In-repo proof: `BPackageManager.java:392-396` Patch190 comment says dereferencing null threw NPE killing caller, log __21 FATAL; only single methods were guarded. Also `BlackManager.java:37` `return getService();` recurses if binder stays dead. Sequence: `:black` dead, guest/host calls unguarded wrapper, NPE escapes, guest or host process FATAL. | FOUND |
| CRS-02 | Crashes/data | `Bcore/src/main/java/top/niunaijun/blackbox/core/system/pm/BPackageManagerService.java:904-907` | High | `synchronized (mPackages) { for (BPackageSettings ps : mPackages.values()) { uninstallPackageAsUser(ps.pkg.packageName, userId); } }` and inside, when `removeApp` (line 773), line 781 `mSettings.removePackage(packageName)` removes from the same map (`mPackages = mSettings.mPackages`, line 70; `Settings.java:272-274`). Sequence: virtual user with at least 2 clones installed only there, delete user from host UI: ConcurrentModificationException or skipped package, half-deleted user; throw under `mUserLock` in `BUserManagerService.deleteUser:171-173` before user record/dir deletion, host caller catches only RemoteException, host main process dies. | FIXED-UNVERIFIED |
| CRS-03 | Crashes | `Bcore/src/main/java/top/niunaijun/blackbox/proxy/ProxyBroadcastReceiver.java:25-30` | High | `try { BlackBoxCore.getBActivityManager().scheduleBroadcastReceiver(...) } catch (RemoteException e) { pendingResult.finish(); }` in `:black` process. `getService()` null (CRS-01) NPEs at `BActivityManager.java:271-273` with no try; server-side RuntimeException and unchecked `PendingResultData` reflection also escape. Sequence: clone sendBroadcast routed via stub receiver while binder lookup/server throws; `:black` main thread dies, taking every clone. | FIXED-UNVERIFIED |
| CRS-04 | Crashes | `Bcore/src/main/java/top/niunaijun/blackbox/fake/service/IWifiManagerProxy.java:548,584,678-686` | High | `return ParceledListSliceCompat.create(new ArrayList<>());` / `create(results)` returned unconditionally by `getScanResults` hook, but current AOSP `IWifiManager.aidl` declares `List<ScanResult> getScanResults(...)` and `WifiManager.getScanResults()` catches only RemoteException; `android.content.pm.ParceledListSlice` does not implement `List`, and hook never checks `method.getReturnType()` though `ParceledListSliceCompat.isReturnParceledListSlice(Method)` exists. Sequence: guest `wifiManager.getScanResults()` on current Android, proxy checkcast to List fails, guest crashes every call. Same builder feeds `getSingleScanResults`. | FIXED-UNVERIFIED |
| CRS-05 | Crashes | `Bcore/src/main/java/top/niunaijun/blackbox/fake/provider/FileProvider.java:470-475` | Medium | `String path = uri.getEncodedPath(); final int splitIndex = path.indexOf('/', 1); final String tag = Uri.decode(path.substring(1, splitIndex));` with no null/`splitIndex==-1` check; reached unguarded from query/getType/delete/openFile (lines 161/200/248/271); provider exported=false, grantUriPermissions=true, no android:process, so host main process; guest runs under host UID. Sequence: guest queries `content://<host>.blackbox.FileProvider` with no path or `/tag` only, `substring(1,-1)` StringIndexOutOfBoundsException, host main process crashes. | FIXED-UNVERIFIED |
| CRS-06 | Crashes | `Bcore/src/main/java/top/niunaijun/blackbox/fake/hook/CameraCharacteristicsHook.java:932,950,995` | Medium | Fake supported lists served without intersecting real HAL capabilities and no setParameters translation hook: profile full-res picture size, always 1920x1080 preview, rear flash modes always include `torch`/`red-eye`. Guest picks from supported list, `camera.setParameters(params)` throws `RuntimeException: setParameters failed` in guest. | FOUND |
| CRS-07 | Crashes | `Bcore/src/main/java/top/niunaijun/blackbox/fake/hook/Patch136GetpropExecHook.java:1890-1896` | Medium | Shell variable expansion with no length cap, intermediates retained in `vars`; guest `sh -c` script with x10 expansion per assignment (1K to attempted 1G from under 1KB script) OOMs clone process during classification of every exec. | FOUND |
| CRS-08 | Crashes | `Bcore/src/main/java/top/niunaijun/blackbox/fake/hook/Patch136GetpropExecHook.java:459,472-473` | Medium | `private final OutputStream stdin = new ByteArrayOutputStream();` returned by `getOutputStream()`; guest streaming large input to fake process retains every byte and OOMs clone, where real process would broken-pipe/drain. | FOUND |
| CRS-09 | Crashes | `Bcore/src/main/java/top/niunaijun/blackbox/fake/hook/Patch110IdentityHook.java:998,1009-1012` | Medium | Firebase hook candidate selection accepts hint-named methods of any return type; `completedTask` failure catch sets result `""` for String else `null`, so `Task<String>` method can return null (guest NPE on addOnCompleteListener), non-String/non-Task method can receive Task (ClassCastException), primitive method can receive null (unboxing NPE). Fails closed for token but crashes guest. AppSet proxy same file lines 660-688 has no try/catch in invoke. | FOUND |
| CRS-10 | Crashes | `Bcore/src/main/java/top/niunaijun/blackbox/fake/service/context/providers/SystemProviderStub.java:236-248` | Medium | `safeDefault` lacks `refresh` (primitive boolean, null unbox NPE) and `applyBatch` (non-null array, null returned) cases, called exactly when real provider threw; sibling `ContentProviderStub.java:1973-1978` has both and warns of this NPE. | FIXED-UNVERIFIED |
| CRS-11 | Crashes | `Bcore/src/main/java/top/niunaijun/blackbox/fake/service/IContextHubServiceProxy.java:37-38` | Low | `addMethodHook(new ValueMethodProxy("getContextHubInfo", null));` while AIDL returns `ContextHubInfo[]` and framework iterates without null check; sibling correctly returns `new int[]{}`. Guest `ContextHubManager.getContextHubs()` NPEs deterministically where service exists. | FIXED-UNVERIFIED |
| CRS-12 | Crashes | `Bcore/src/main/java/top/niunaijun/blackbox/BlackBoxCore.java:531-545,146` | Medium | `getProcessName()` iterates `am.getRunningAppProcesses()` with no null check on list/am and throws `RuntimeException("processName = null")` if own pid absent; called unguarded in `doAttachBaseContext`. Same API is null-checked elsewhere (`BProcessManagerService.java:209-215`) as a real producer. Any process attaching in that state dies before init. | FIXED-UNVERIFIED |
| CRS-13 | Crashes | `Bcore/src/main/java/top/niunaijun/blackbox/core/system/BProcessManagerService.java:148-150` | Medium | `if (bpid == -1) { throw new RuntimeException("No processes available"); }` plus callers throwing `Unable to create ...` (ActiveServices:60,130; ActivityStack:280; BActivityManagerService:87; BJobManagerService:96-97) with no try/catch at stub entry points. Sequence: 51st concurrent clone process, deleted target, or client died during init; RuntimeException crosses Binder into calling guest, which dies, where real Android answers null/RESULT_FAILURE. | FOUND |
| CRS-14 | Crashes | `Bcore/src/main/java/top/niunaijun/blackbox/fake/hook/Patch111NetworkCallbackHook.java:953-996` | Medium | WifiInfo CREATOR hook: field scrub failure sets result to `emptyWifiInfo208()`, which returns null if reflective `WifiInfo()` constructor fails, overwriting a non-null parcel result; CREATOR contract is non-null, consumers dereference. Trigger depends on Android hidden-API denial, not provable from files. | SUSPECT |
| THR-01 | Threads | `Bcore/src/main/java/top/niunaijun/blackbox/core/system/user/BUserManagerService.java:171` | High | Found in Phase 2, held for Phase 3: lock-order reversal delete-user (`mUserLock` to `mPackages` to `mInstallLock`) vs install (`mInstallLock` to `mUserLock`/`mPackages`) can deadlock `:black` Binder threads; install while deleting a virtual user freezes package operations until `:black` killed. | FOUND |
| THR-02 | Threads | `Bcore/src/main/java/top/niunaijun/blackbox/core/system/location/BLocationManagerService.java:84-86,245-247,341-343` | High | Opposite lock orders via save(): per-package setters `synchronized (mLocationConfigs) { ...; save(); }`, global setters `synchronized (mGlobalConfig) { ...; save(); }`, and `save()` takes `synchronized (mGlobalConfig) { synchronized (mLocationConfigs) { ... file write } }`. One UI click (FakeManagerActivity.kt:150-151 setGlobalLocation then applyGlobalPattern, separate IO coroutines) reaches both on two Binder threads: T1 holds mGlobalConfig blocks on mLocationConfigs, T2 holds mLocationConfigs blocks on mGlobalConfig. Permanent deadlock, all location get/set block forever. | FIXED-UNVERIFIED |
| THR-03 | Threads | `Bcore/src/main/java/top/niunaijun/blackbox/core/system/BProcessManagerService.java:129,139,164,278` | High | `synchronized (mProcessLock)` held across untimed `app.initLock.block()` and synchronous outbound `ProviderCall.callSafely(... "_Black_|_init_process_" ...)` into guest stub with no timeout; callers also hold `mStack`/`mActiveServices`. Wedged guest cold start holds all locks forever; every other clone start/kill/death handling blocks. True lock-order cycle via guest callback not proven (SUSPECT part), indefinite stall confirmed. | FOUND |
| THR-04 | Threads/ANR | `Bcore/src/main/java/top/niunaijun/blackbox/core/system/ServiceManager.java:72-82` | High | `initBlackManager()` makes 9 sequential synchronous `getService(...)` calls from `BlackBoxCore.doCreate()` on main thread in every non-server process; each miss retries provider acquire with `SystemClock.sleep(400)` up to 5 times (`ContentProviderCompat.java:49,62`) and failures are not cached. `:black` dead/unpublished means about 18s main-thread sleep in onCreate per process, startup ANR/kill exactly when server unhealthy. | FOUND |
| THR-05 | Threads | `Bcore/src/main/java/top/niunaijun/blackbox/app/dispatcher/AppServiceDispatcher.java:41,453,564,573` | Medium | `private Map<...> mService = new HashMap<>();` no synchronization in class; main thread iterates `mService.values()` in lifecycle callbacks and mutates, Binder threads via BActivityThread stub call stopService (remove) and peekService (get). Configuration change iteration concurrent with stopService remove gives ConcurrentModificationException on guest main thread or lost service record. AppJobServiceDispatcher same pattern miniature with inconsistent locking and lock held across Binder call. | FIXED-UNVERIFIED |
| THR-06 | Threads | `Bcore/src/main/java/top/niunaijun/blackbox/fake/delegate/ServiceConnectionDelegate.java:24,39-53` | Medium | Static plain HashMap delegate registries (also InnerReceiverDelegate.java:29) unsynchronized check-then-act from guest bind/register threads, remove from Binder death thread; concurrent bind of same connection loses a delegate, concurrent put/remove can corrupt/lose entries, failed unbind/unregister. | FIXED-UNVERIFIED |
| THR-07 | Threads | `Bcore/src/main/java/top/niunaijun/blackbox/fake/frameworks/BlackManager.java:17,22,26-37` | Medium | `private Service mService;` non-volatile unsynchronized; concurrent re-fetch duplicates linkToDeath recipients, old binder death recipient can null newer live service, stale dead service can be seen indefinitely, recursion if re-fetched binder already dead. Compounds CRS-01. | FOUND |
| THR-08 | Threads/ANR | `Bcore/src/main/java/top/niunaijun/blackbox/app/HookAudit.java:374,739,768-769,1438` | Medium | HookAudit.record runs in finally on guest calling thread incl. main; classification does synchronous Binder round-trip to :black per getPackageInfo, first-seen lines do file IO under global synchronized writeLine (open/append/close, possible 2MB rotate). Busy :black parks guest main thread in audit path, ANR/jank. | FOUND |
| THR-09 | Threads | `Bcore/src/main/java/top/niunaijun/blackbox/app/BActivityThread.java:161,276-284` | Medium | Broken double-checked locking: `sBActivityThread` non-volatile, second thread can see non-null before constructor writes visible; bound state mBoundApplication/mInitialApplication plain fields read from any thread, stale null/partial AppBindData possible. | FOUND |
| THR-10 | Threads/data | `app/src/main/java/com/clonelab/app/view/apps/AppsFragment.kt:438-445` | High | Clone operations not serialized: BaseViewModel.launchOnUI starts parallel IO coroutine per call with no Job/mutex/guard; Manual Clean starts unguarded raw Thread per confirmation (also SettingFragment.kt:212-224), no lock in Patch119AutoClean, no disabled state. Confirm Manual Clean then again/launch/uninstall/clear same clone: concurrent prune/restore/delete or launch during clean. Absence of serialization proven; exact data-loss outcome timing-dependent SUSPECT. | FOUND |
| THR-11 | Threads/ANR | `app/src/main/java/com/clonelab/app/view/setting/LogsActivity.kt:200-234,262-266,1360-1367` | High | LogsActivity refresh reads/parses/joins MB-scale diagnostic files and layouts TextView on main thread (whole file read before takeLast 5000), identity build holds VirtualUserSettings monitor across Binder work, export has no in-progress guard (double-tap race on pendingExportText, two pickers), final export write in onActivityResult on main thread. Jank, ANR if :black/SAF slow. | FOUND |
| THR-12 | Threads/ANR | `app/src/main/java/com/clonelab/app/view/profile/UserProfileActivity.kt:2419-2428,2761-2807` | Medium | Profile Save and identity-wipe confirmation do Binder queries, directory listing, prefs commit, snapshot write, per-app location Binder calls and stopAllPackagesAsUser on main thread; many clones plus slow :black gives jank/ANR. | FOUND |
| THR-13 | Threads/ANR | `app/src/main/java/com/clonelab/app/view/main/ShortcutActivity.kt:30-37` | Medium | Home-screen shortcut: isInstalled in onCreate and lifecycleScope.launch (Main dispatcher) calls synchronous launchApk Binder work; slow/deadlocked :black freezes shortcut activity, possible ANR. Tile launch correctly uses IO. | FOUND |
| THR-14 | Threads | `app/src/main/java/com/clonelab/app/view/fake/FakeManagerActivity.kt:149-155` | Medium | Fake-location pattern/location/global/reload are separate parallel IO coroutines with no ordering; pattern can land before location, global mode before global location stored, reload can read stale. Ordering race proven; real-location leak in window SUSPECT not proven. | FOUND |
| THR-15 | Threads | `Bcore/src/main/java/top/niunaijun/blackbox/core/system/BProcessManagerService.java:51-53,158-163,343,535,560-565` | Medium | Inconsistent monitor discipline: inner map/list mutated under mProcessLock only, readers copy/iterate under collection monitor only; concurrent start/death vs query gives CME/corrupt entries or missed process record (caller misidentified). | FOUND |
| THR-16 | Threads/ANR | `Bcore/src/main/java/top/niunaijun/blackbox/core/system/pm/Settings.java:200-245` | Medium | scanPackage() holds synchronized(mPackages) rescanning every clone package, under lock does conf read, real-PM Binder getPackageInfo, killAllByPackageName, APK re-parse, save file write; triggered on server main thread by host PACKAGE_ADDED/REMOVED broadcast. Broadcast ANR risk and all PMS queries stall behind scan. | FOUND |
| MEM-01 | Memory | `Bcore/src/main/java/top/niunaijun/blackbox/core/system/am/BroadcastManager.java:38,131,140` | High | `mReceiversData` HashMap: only declaration, `put` in sendBroadcast, `get` in finishBroadcast; neither finishBroadcast nor MSG_TIME_OUT handler ever removes. Every broadcast routed to a clone receiver permanently retains PendingResultData (token/extras Bundle) in long-lived `:black`; unbounded linear growth with broadcast count. | FIXED-UNVERIFIED |
| MEM-02 | Memory | `Bcore/src/main/java/top/niunaijun/blackbox/core/system/location/BLocationManagerService.java:46,284-292` | High | Cached thread pool never shut down; removeUpdates removes record but not task, task loops sleep(1000) while guest binder alive; re-register spawns another permanent thread per request/remove cycle, systemReady duplicates tasks. Unbounded thread accumulation in `:black`, each waking 1/sec. | FOUND |
| MEM-03 | Memory | `Bcore/src/main/java/top/niunaijun/blackbox/fake/delegate/ServiceConnectionDelegate.java:24,45` | High | Static delegate registries (also InnerReceiverDelegate.java:29) only remove in binderDied, but map key strongly holds local binder so it never dies; unbind/unregister do no removal. Every distinct bind/register adds permanent entry; service entry retains guest IServiceConnection chain, often Activity. Unbounded heap growth for clone process life. | FOUND |
| MEM-04 | Memory | `Bcore/src/main/java/top/niunaijun/blackbox/core/system/am/BroadcastManager.java:164-172` | Medium | onPackageInstalled drops old receiver list with `mReceivers.remove(packageName)` without unregisterReceiver, then registers fresh set; uninstall only unregisters newest. Every update leaks a set of live ProxyBroadcastReceivers in `:black` and one broadcast is scheduled N+1 times after N updates. | FIXED-UNVERIFIED |
| MEM-05 | Memory | `app/src/main/java/com/clonelab/app/data/AppsRepository.kt:524-529` | High | Hotfix picker accepts `*/*` (AppsFragment.kt:575) and `val bytes = inputStream.use { it.readBytes() }` loads whole picked file into heap before magic validation, no size check. Picking large video/APK OOM-crashes host UI before rejection. | FIXED-UNVERIFIED |
| MEM-06 | Memory | `Bcore/src/main/java/top/niunaijun/blackbox/app/BActivityThread.java:8612-8661` | Medium | Virtual-provider acquire: ContentProviderClient acquired, only binder returned, client never stored/closed/released, no release counterpart; per-call provider refcount leak pins provider process/record. | FOUND |
| MEM-07 | Memory | `Bcore/src/main/java/top/niunaijun/blackbox/fake/hook/WebViewUserAgentHook.java:4498-4517` | Low | UA guard watcher reposts on main looper every 500ms forever after first WebView, no stop/removeCallbacks/empty exit; permanent twice-per-second wakeup and list copy even with zero WebViews. Deliberate fail-closed cadence, cost continues after leaving WebView screens. | FOUND |
| MEM-08 | Memory | `Bcore/src/main/java/top/niunaijun/blackbox/app/BActivityThread.java:588-603` | Medium | Diary append helpers (5 copies in Bcore plus WebViewClientWrapper logHttpFailure per HTTP error) append to diagnostics/clonelab-diagnostics.log open/write/close with no size check/dedup/cap, bypassing AppLogger 2MB rotation; repeated gate-block/service-fail/HTTP-error grows file past cap until host app happens to log. | FOUND |
| MEM-09 | Memory | `Bcore/src/main/java/top/niunaijun/blackbox/app/HookHealth.java:622-640,841-910` | Medium | Every record() rewrites whole health file (160 rows, tens of KB) under global sLock, 132 record call sites, startup bursts pay O(records x file size) serialized IO on hook-install thread; gate snapshot readers block behind it. Bounded/correct, cost finding. | FOUND |
| MEM-10 | Memory | `Bcore/src/main/java/top/niunaijun/blackbox/fake/hook/WebViewUserAgentHook.java:1827-1836` | Low | Per-WebView diagnostic seen sets sSettingsSeen252/sViewChanSeen252 static, monotonic view IDs added, never removed/capped; one Integer per WebView forever, slow unbounded growth. | FOUND |
| MEM-11 | Memory | `app/src/main/java/com/clonelab/app/view/apps/AppsFragment.kt:51,128` | Medium | ViewBinding lazy never cleared, no onDestroyView; fragment instance retained by ViewPagerAdapter list, old root/RecyclerView/adapter and destroyed Activity retained, stale root reused after rotation/view destroy. | FOUND |
| MEM-12 | Memory | `app/src/main/java/com/clonelab/app/view/setting/LogsActivity.kt:1305,1346-1356` | Medium | Export spawns unguarded raw Thread per tap capturing Activity, each building multi-MB string copies; pendingExportText retained if picker cancelled. Repeated tap/rotate multiplies heap and retains destroyed Activity. Retention aspect distinct from THR-11. | FOUND |
| MEM-13 | Memory | `app/src/main/java/com/clonelab/app/data/AppsRepository.kt:38,55-65` | Low | Singleton repository retains every installed app icon Drawable list for process lifetime after picker opened once; bounded by installed count, held when no picker open. | FOUND |
| MEM-14 | Memory | `app/src/main/java/com/clonelab/app/util/ToastEx.kt:14-20` | Low | Static toastImpl never cleared after hide; retains last Activity context until next toast/process death. | FIXED-UNVERIFIED |
| VER-01 | Versions/isolation | `Bcore/src/main/java/top/niunaijun/blackbox/fake/hook/Patch111NetworkCallbackHook.java:779-793,885-965,1132-1133` | High | CREATOR scrub field lists frozen at old field set; `mDhcpServerAddress` (API30+), `mStackedLinks`, WifiInfo `mInformationElements` (API31+), `mPasspointUniqueId`, `mSubscriptionId`, `mSecurityType` absent from scrub and mostly not getter-hooked; fieldEquals returns true on NoSuchFieldException so read-back passes. API30-34 guest network callback parcel copy then getDhcpServerAddress/getAllLinkAddresses/getInformationElements returns real host gateway/stacked/AP identity contradicting profile. Violates fail-closed rule, no business exemption shown in code. | FIXED-UNVERIFIED |
| VER-02 | Versions | `Bcore/src/main/java/top/niunaijun/blackbox/fake/service/IAppOpsManagerProxy.java:96-121` | High | Grouped note/start AppOps hooks return Integer MODE_IGNORED with no return-type check; IAppOpsService noteOperation/startOperation/noteProxyOperation return SyncNotedAppOp from API30 (int up to API29). API30-34 guest/framework noteOp/startOp checkcast ClassCastException, AppOpsManager catches only RemoteException. Overlay delegate only rescues noteOperation op24. | FIXED-UNVERIFIED |
| VER-03 | Versions/permissions | `Bcore/src/main/AndroidManifest.xml:103,114,158,193` | High | Dangerous permissions declared (CAMERA, ACCESS_FINE_LOCATION, RECORD_AUDIO, READ_CONTACTS, READ_SMS etc.) but only runtime request in whole host is FollowMyLocationOverlay.kt:129 WRITE_EXTERNAL_STORAGE below API29. Fresh install API23-34: guest permission checks remapped to host UID, DENIED, camera/mic/location/storage fail until user manually grants CloneLab in Settings; app never asks or directs. | FOUND |
| VER-04 | Versions | `Bcore/src/main/java/top/niunaijun/blackbox/core/system/am/ActivityStack.java:295-296` | High | `BlackBoxCore.getContext().startActivity(shadow); return 0;` Background activity launch restrictions API29+ device-level, target30 not exempt; SYSTEM_ALERT_WINDOW declared but no canDrawOverlays grant flow. Background clone service/receiver starts new-task activity, system blocks, guest told success, UI silently never appears. | FOUND |
| VER-05 | Versions | `Bcore/src/main/java/top/niunaijun/blackbox/fake/service/IAlarmManagerProxy.java:37-42` | High | Only hook is IAlarmManager.set returning 0; all AlarmManager set/setExact/setAlarmClock funnel there, every guest alarm silently dropped on every API, success returned. canScheduleExactAlarms unhooked API31+, exact denial SecurityException never thrown. Reminder/alarm guests never fire, no error. | FOUND |
| VER-06 | Versions | `Bcore/src/main/java/top/niunaijun/blackbox/fake/service/IWifiManagerProxy.java:646-671` | Medium | getConfiguredNetworks/getPrivilegedConfiguredNetworks return android.content.pm.ParceledListSlice, current WiFi APEX AIDL declares com.android.modules.utils.ParceledListSlice; API30-34 guest ClassCastException. Distinct from CRS-04. | FIXED-UNVERIFIED |
| VER-07 | Versions | `Bcore/src/main/java/top/niunaijun/blackbox/core/system/pm/PackageManagerCompat.java:547-548` | Medium | `ConcurrentHashMap.newKeySet()` API24 in static initializer, no guard/desugaring; API21-23 class init NoSuchMethodError/ExceptionInInitializerError, class poisoned, package queries broken. Same shape BAccountManagerService putIfAbsent and BXposedManagerService removeIf API24 unguarded. | FIXED-UNVERIFIED |
| VER-08 | Versions/isolation | `Bcore/src/main/java/top/niunaijun/blackbox/app/BActivityThread.java:1472-1477` | Medium | AppBindData only 5 fields overwritten, stub declares only those; host config/compatInfo/buildSerial/autofillOptions/contentCaptureOptions/disabledCompatChanges/sdk-sandbox fields remain in guest, more each release. Code confirmed, effect depends on reader SUSPECT. | FOUND |
| VER-09 | Versions/security | `app/src/main/AndroidManifest.xml:41-44` | Medium | ShortcutActivity exported=true no permission/caller check; any app explicit intent with pkg/userId extras launches any clone, all API21-34. | FOUND |
| VER-10 | Versions | `Bcore/src/main/AndroidManifest.xml:375-378` | Medium | DaemonService FGS no foregroundServiceType, two-arg startForeground; watchdog background startForegroundService. Current target30 exempt Android12-14; target31 raise breaks background restart, target34 SecurityException no type, keep-alive silently stops. | FOUND |
| VER-11 | Versions | `Bcore/src/main/java/top/niunaijun/blackbox/core/system/am/BroadcastManager.java:104-105` | Medium | Guest manifest receivers registered without RECEIVER_EXPORTED/NOT_EXPORTED flag; target30 exempt, target34 SecurityException caught fail-closed, guest receivers silently stop. Exact-alarm watchdog similarly target-raise blocker. | FOUND |
| VER-12 | Versions/permissions | `Bcore/src/main/AndroidManifest.xml:160-161` | Medium | Only legacy BLUETOOTH/BLUETOOTH_ADMIN declared, BLUETOOTH_SCAN/CONNECT/ADVERTISE absent, discovery/GATT/bond unhooked to real service. Host target30 legacy path may still work, but guest target31+ permission check remapped to host returns DENIED and well-behaved guests will not try; exact service outcome needs API31-34 phone test. | SUSPECT |
| VER-13 | Versions/permissions | `Bcore/src/main/java/top/niunaijun/blackbox/core/system/notification/BNotificationManagerService.java:218` | Medium | POST_NOTIFICATIONS undeclared/unrequested, guest notifications posted as host; Android13+ fresh install notifications off by default, target30 system dialog behavior when permission undeclared unproven. Needs fresh-install API33/34 test; if no grant, clone and FGS notifications suppressed. | SUSPECT |
| VER-14 | Versions/isolation | `Bcore/src/main/java/top/niunaijun/blackbox/fake/service/IWifiManagerProxy.java:678` | Medium | Wifi startScan unhooked (zero occurrences in wifi proxies), real scan under host identity with API29+ throttling/location state, results fake static; wasted radio, irreconcilable scan-failure broadcasts, real scan despite isolation design. | FOUND |
| VER-15 | Versions | `Bcore/src/main/java/top/niunaijun/blackbox/fake/service/IAppWidgetManagerProxy.java:51,75` | Medium | startListening returns int[0] vs current ParceledListSlice return, bindRemoteViewsService returns Integer 0 vs boolean; ClassCastException shape on modern versions, exact boundary SUSPECT. Also getPackageInfoVersioned absent: guest own-package query fail-closed null to NameNotFoundException API26-34. | SUSPECT |
| NAT-01 | Native/isolation | `Bcore/src/main/cpp/Hook/NativeIOHook.cpp:4719-4736` | High | Crashpad exec exemption checks only some argv contains substring crashpad and none sensitive; guest execve linker64 with own ELF named crashpad_helper runs fresh unhooked process, reads real proc/properties/other clones, can exec anything. Deliberate exemption not scoped to crashpad shape. | FIXED-UNVERIFIED |
| NAT-02 | Native/isolation | `Bcore/src/main/cpp/Hook/NativeIOHook.cpp:5077` | High | syscall() block table omits unlinkat, renameat/renameat2, newfstatat, faccessat, mkdirat, symlinkat, linkat, mknodat, chdir/fchdir/getcwd, inotify_add_watch, truncate, fchmodat, utimensat, arm32 open (grep absent). Guest syscall renameat moves other clone file into own scope and reads it, unlinkat deletes other clone data, stat/access oracles, real cwd. Same host UID. | FIXED-UNVERIFIED |
| NAT-03 | Native/isolation | `Bcore/src/main/cpp/Hook/NativeIOHook.cpp:5348-5477` | High | GOT table has no symlink/link/linkat/mknod/mkfifo/renameat2/canonicalize_file_name/chdir/mkstemp/tmpfile/fopen64/inotify_add_watch/utimensat/chown/scandir/statfs. Guest link() hardlinks other clone file into own scope, later hooked open passes scope verdict and reads content; mkstemp creates real host data file; realpath/inotify leak. | FOUND |
| NAT-04 | Native/isolation | `Bcore/src/main/cpp/Hook/NativeIOHook.cpp:4619-4638` | High | dlopen constructors/JNI_OnLoad run inside real_loader_dlopen before GOT rescan patches new lib; constructor open proc/property/other clone unhooked, real values captured. Non-/data libs never patched, comment admits fail-open real values flow. Not deliberate business exemption. | FOUND |
| NAT-05 | Native/JNI | `Bcore/src/main/cpp/BoxCore.cpp:49-55` | High | ensureEnvCreated AttachCurrentThread never detached, DetachCurrentThread zero occurrences in Bcore cpp, no pthread key destructor; same NativeIOHook/MakoGateHook. Short-lived guest native thread touching property/trace path exits attached, ART aborts process. Long-lived threads mask it. | FOUND |
| NAT-06 | Native/JNI | `Bcore/src/main/cpp/Hook/UnixFileSystemHook.cpp:117,152` | High | getSpace0 wrapper declared jboolean registered (Ljava/io/File;I)J; File.getFreeSpace/getUsableSpace/getTotalSpace return 0/1 not bytes, guests conclude no space. setLastModifiedTime0 declares jobject for jlong time, garbage timestamp on 32-bit. | FIXED-UNVERIFIED |
| NAT-07 | Native/JNI | `Bcore/src/main/cpp/JniHook/JniHook.cpp:208-238` | High | setAccessible dereferences possibly-null ArtMethod/ArtField via AddAccessFlag, SIGSEGV when reflection shape changes; registerNative unchecked FindClass, pending exception not cleared, further JNI illegal/CheckJNI abort. Reachable ReflectCore setup. | FIXED-UNVERIFIED |
| NAT-08 | Native/Pine | `Bcore/pine-core/src/main/cpp/utils/scoped_memory_access_protection.h:21-26` | High | Process-wide SIGSEGV handler with thread_local current, uninitialized sa_mask/sa_restorer; unrelated fault on another thread null-derefs in handler, ART handler never runs; concurrent installers overwrite def; async-signal-unsafe log/mprotect/abort; sa_handler union called unchecked. Upstream Pine vendored. | FOUND |
| NAT-09 | Native/Pine | `Bcore/pine-core/src/main/cpp/trampoline/trampoline_installer.cpp:274-286` | High | NativeHookNoBackup overwrites 16 bytes arm64 no function-size check, no VM suspension, one-page mprotect; torn instruction fetch on hot ART paths, small function corrupts next function permanently, page-straddle fault. | FOUND |
| NAT-10 | Native/Pine | `Bcore/pine-core/src/main/cpp/utils/elf_image.cpp:64-77,230-249` | High | ELF parser trusts e_shoff/e_shstrndx/sh_name/entsize, OOB/div-zero; GetModuleBase unchecked fopen, uninitialized load_addr returned, substring module match; corrupt/OEM libart or fd exhaustion crash or hook written wrong address. | FOUND |
| NAT-11 | Native/JNI | `Bcore/src/main/cpp/BoxCore.cpp:57-75,143-151` | Medium | Hot-path Java callbacks redirectPath/getCallingUid/loadEmptyDex no exception/null checks, attach failure ignored, cached IDs unchecked; IOCore throw returns null pending exception passed into original native, crash/masking NPE. fakeSystemProperty does checks correctly. | FIXED-UNVERIFIED |
| NAT-12 | Native/isolation | `Bcore/src/main/cpp/IO.cpp:858-1040` | Medium | Symlink scope check TOCTOU: realpath verdict then real_open path string, no inode pinning; concurrent swap own link to other clone dir after verdict reads other clone file. Repeatable loop. | FOUND |
| NAT-13 | Native/Pine | `Bcore/pine-core/src/main/cpp/utils/memory.h:22` | Medium | Code page and trampoline pages RWX forever never restored; guest corruption can patch neighboring ART/guest methods, W^X checks see RWX; failure paths leak bump space/Extras. | FOUND |
| NAT-14 | Native/Pine | `Bcore/pine-core/src/main/cpp/trampoline/trampoline_installer.cpp:220-223` | Medium | NOP fill not cache-flushed, protection range 16 while 24 written skip-bytes mode; other core may execute stale instructions then jump wrong state. | FOUND |
| NAT-15 | Native/JNI | `Bcore/src/main/cpp/JniHook/JniHook.cpp:28-47,346` | Medium | MethodUtils class stale local ref stored static no global; GetStringUTFChars results never released, jstring lost, null unchecked. Latent, only consumer overload has no caller today. | FOUND |
| ISO-01 | Isolation/data | `app/src/main/java/com/clonelab/app/data/AppsRepository.kt:489` | High | Clear-data/identity-wipe deleteRecursively with no symlink guard (wipe checks only top entry UserProfileActivity.kt:2524-2530, nested symlink descended); guest-planted link inside shared folder deletes other clone/host files. Engine FileUtils.deleteDir is symlink-safe, app layer bypasses it. | FIXED-UNVERIFIED |
| ISO-02 | Isolation | `Bcore/src/main/java/top/niunaijun/blackbox/fake/hook/Patch126IdentityHook.java:125-133` | High | Runtime body failure fail-open runs real identity method (timezone/Bluetooth/display/input/NFC/accessibility/usage/storage/network/eSIM/carrier/telephony), REAL marker after fact, clone not stopped. NOT-EXEMPTION: generic never-break rationale, no user-approved business exemption in code. Install failure gates, runtime does not. | FOUND |
| ISO-03 | Isolation | `Bcore/src/main/java/top/niunaijun/blackbox/fake/service/IActivityManagerProxy.java:268,294-296` | High | Guest provider acquire no exported/readPermission/writePermission/caller check (exported absent file); same virtual user clone A reads/writes/deletes clone B non-exported or signature-protected provider incl FileProvider roots. Cross-user correctly bound. | FIXED-UNVERIFIED |
| ISO-04 | Isolation | `Bcore/src/main/java/top/niunaijun/blackbox/fake/service/context/providers/ContentProviderStub.java:904-917` | High | Persisted SAF grants host-wide: host persisted list consulted no clone/user record, takePersistableUriPermission unhooked; folder tree persisted by clone A readable/writable/deletable by clone B any user via guessed child doc id. | FOUND |
| ISO-05 | Isolation/data | `Bcore/src/main/java/top/niunaijun/blackbox/core/system/pm/BPackageManagerService.java:1022-1028` | High | Update install no signing certificate or version/downgrade check; differently-signed/modded or older APK replaces shared code, reuses appId/userState, inherits all users logged-in data. Real Android rejects both. | FIXED-UNVERIFIED |
| ISO-06 | Isolation | `Bcore/src/main/java/top/niunaijun/blackbox/app/BActivityThread.java:2973-2986` | High | FirebaseInstallations.getId double failure catch ignored, original runs, real FID served; legacy same. Install SKIPPED rule satisfied, runtime NOT-EXEMPTION. Patch110 FCM/AppSet empty-not-stop lower. | FIXED-UNVERIFIED |
| ISO-07 | Isolation | `Bcore/src/main/java/top/niunaijun/blackbox/fake/hook/Patch124ChromiumPackageHook.java:30-32,141-146` | High | Chromium package hook install failure marker-only, wrapper records OK, gate excludes critical; failure/deep stack Chromium caches real host package, clone runs. NOT-EXEMPTION failure slice; non-Chromium scope EXEMPTION. | FOUND |
| ISO-08 | Data | `Bcore/src/main/java/top/niunaijun/blackbox/core/system/pm/installer/CreatePackageExecutor.java:80` | High | Install deletes shared appDir base.apk/lib/package.conf before copy, only target user stopped; other user clone running under deleted code, copy failure/kill orphans every user data, no staging rollback. | FOUND |
| ISO-09 | Isolation | `Bcore/src/main/java/top/niunaijun/blackbox/fake/hook/Patch110IdentityHook.java:31-33` | Medium | Screen/feature runtime failure real panel/feature list stands silently, NOT-EXEMPTION; System-default preset and non-discriminating features EXEMPTION as coded. Patch136 GPU runtime real renderer NOT-EXEMPTION, GL extensions/version EXEMPTION, native glGetString UNCLEAR. | FOUND |
| ISO-10 | Data | `Bcore/src/main/java/top/niunaijun/blackbox/core/system/user/BUserManagerService.java:221-250` | Medium | AtomicFile write but plain read ignores .bak: user.conf crash window zero users then permanent loss; same fake-location/Xposed/shared-user configs. Correct pattern exists uid/package/accounts. | FIXED-UNVERIFIED |
| ISO-11 | Data | `app/src/main/java/com/clonelab/app/data/AppsRepository.kt:235-236` | Medium | Keep-data backup from live clone torn snapshot marked complete, symlinks silently omitted then restore loses them, stale surviving backup overwrites current data on any later install/update. | FOUND |
| ISO-12 | Isolation | `Bcore/src/main/java/top/niunaijun/blackbox/core/system/accounts/BAccountManagerService.java:736-745` | High | Account token/password/userdata trusts supplied userId, access check effective user mismatch, no effectiveCallerUserIdStrict; direct binder reachability unproven. | SUSPECT |
| ISO-13 | Isolation | `Bcore/src/main/java/top/niunaijun/blackbox/fake/service/IActivityManagerProxy.java:1123-1129` | Medium | grantUriPermission forwards real AMS no Uri validation, checkUriPermission always granted; clone may grant host-accessible media Uri to real host app exfiltration if host permission state allows, device unproven. | SUSPECT |
| ISO-14 | Isolation | `Bcore/src/main/java/top/niunaijun/blackbox/core/system/notification/BNotificationManagerService.java:306-315` | Medium | Notification channel id user not package, apps same user share/delete each other channel settings; tag dropped same-id notifications replace. Cross-user correct. | FOUND |
| ISO-15 | Isolation | `Bcore/src/main/java/top/niunaijun/blackbox/fake/hook/ClassInvocationStub.java:430-560` | Medium | Unknown identity getter empty-not-stop NOT-EXEMPTION functional risk; unknown property keys outside deny prefixes real both paths UNCLEAR, timezone/locale no profile real NOT-EXEMPTION; broadcast duplicate N delivery and system manifest receivers dropped; Xposed remote prefs host-global cross-clone; Firebase getToken/onNewToken unhooked SUSPECT. | SUSPECT |
| UI-01 | UI | `app/src/main/java/com/clonelab/app/view/fake/FollowMyLocationOverlay.kt:59,88,99-102` | High | Map picker existing location loaded via pickLocation sets hasPickedLocation, Back always RESULT_OK commit, no Save/Cancel; opening global picker and Back cancel forces every app GLOBAL_MODE wiping per-app OWN/OFF, per-app Back silently leaves global tracking. | FIXED-UNVERIFIED |
| UI-02 | UI | `app/src/main/java/com/clonelab/app/view/profile/UserProfileActivity.kt:2811-2822` | High | Profile saveOk only marker, success toast RESULT_OK finish unconditional; snapshot/location/clone-stop failure running clone keeps old identity, user told saved. skipAndFinish ignores save result. | FIXED-UNVERIFIED |
| UI-03 | UI/isolation | `Bcore/src/main/java/top/niunaijun/blackbox/core/system/location/BLocationManagerService.java:243-248` | Medium | Global location UI claims per user, server single mGlobalConfig no user dimension; user0 global point immediately changes user1 GLOBAL apps. Empty/stale appList apply zero apps still success toast. Fake-location success unconditional, Real Location label false: CLOSE_MODE profile/empty never real GPS. | FOUND |
| UI-04 | UI | `app/src/main/java/com/clonelab/app/view/list/ListActivity.kt:152-158` | Medium | onStop removes observers nulls apps, setup only onCreate no onStart; background picker return frozen loading/empty/stale, only Back reopen recovers. | FIXED-UNVERIFIED |
| UI-05 | UI | `app/src/main/java/com/clonelab/app/view/gms/GmsManagerActivity.kt:51-65` | Medium | GMS result observer toggles isInstalledGms, LiveData retained replay rotation toggles wrong state/toast/dialog, next tap opposite install/uninstall. Row tap cancel flips switch wrong. | FIXED-UNVERIFIED |
| UI-06 | UI | `app/src/main/java/com/clonelab/app/view/setting/LogsActivity.kt:1365-1368` | Medium | Logs export success toast empty file openOutputStream null, or truncated sections process death pendingExportText field lost; user sends incomplete diagnostics believing complete. | FIXED-UNVERIFIED |
| UI-07 | UI | `app/src/main/java/com/clonelab/app/data/XpRepository.kt:19-29` | Medium | Module versionName null into non-null String NPE swallowed BaseViewModel, Xposed screen spinner forever no error; icon throw same. | FIXED-UNVERIFIED |
| UI-08 | UI | `app/src/main/java/com/clonelab/app/view/apps/AppsFragment.kt:55,68-76` | Medium | Hotfix target package plain field, rotation/process death picker callback pkg null silently drops patch no toast, user believes applied. | FIXED-UNVERIFIED |
| UI-09 | UI | `app/src/main/java/com/clonelab/app/data/AppsRepository.kt:454-457` | Medium | Clear-data success toast ignores deleteSharedAppFolders false; shared token/UUID folder survives can log old account back, no partial warning. | FIXED-UNVERIFIED |
| UI-10 | UI | `app/src/main/java/com/clonelab/app/view/setting/SettingFragment.kt:43-47` | Medium | Xposed toggle set before dialog, server killAllProcesses all clones all users instantly, dialog only CloneLab restart after damage, restart later no undo. | FOUND |
| UI-11 | UI | `app/src/main/java/com/clonelab/app/view/main/MainActivity.kt:137-150` | Medium | FAB double-tap no guard stacks duplicate picker/profile, duplicate install flows; Xp FAB same. | FIXED-UNVERIFIED |
| UI-12 | UI | `app/src/main/java/com/clonelab/app/view/main/MainActivity.kt:138,232` | Low | Pager position used userId/fragment tag, pages actual ids; non-contiguous ids install wrong profile, no in-app gap path found. | SUSPECT |
| UI-13 | UI | `app/src/main/java/com/clonelab/app/view/profile/UserProfileActivity.kt:388,643-686` | Medium | Rotation half-restored programmatic fields, Save identity wipe unintended SUSPECT; Reset clears proxy credentials no confirm/undo, Back discards edits silently. | SUSPECT |
| UI-14 | UI | `app/src/main/java/com/clonelab/app/data/AppSharedPreferenceDelegate.kt:53-65` | Medium | Settings toggles async apply then restart killProcess can revert, dual storage disagree timing SUSPECT; stored spinner values outside lists display System default then Save overwrites null SUSPECT. | SUSPECT |
| UI-15 | UI | `app/src/main/java/com/clonelab/app/view/list/ListActivity.kt:56-58,97` | Low | Stale install list rescan no requery, preview failure empty process lifetime; Xposed toggle optimistic unconditional toast; Logs Clear no confirm delete ignored; search clear filter SUSPECT; no About/version screen. | SUSPECT |

Phase 8 (UI app/) notes, 2027-01-02: no code changed, device
UNVERIFIED. No onSaveInstanceState/configChanges in view/manifest,
rotation recreates screens. Cleared: dead actions none, menu/setting
keys bound, resource refs resolve, validation thorough profile fields,
identity change detection/wipe confirm, diagnostics toggle, manual
clean confirm/result, install result routing guards, keep-data dialog,
logs mode buttons. Coverage: main/list/gms/xp/setting/fake screens
fully, profile sections, LogsActivity wiring/export/clear, resources
sweep; country regeneration/identity generators, BlackBoxLoader,
remaining layouts not line-by-line. Area not clean.

Phase 7 (Isolation/data) notes, 2027-01-02: no code changed, device
UNVERIFIED. Headline classification: install-time identity failure
mostly gate-blocked, runtime failure almost never stops clone; serves
real, empty, or marker-only. Deliberate exemptions code-evidenced:
functional delegates (features base, permission info, network objects,
display ids, notification delegate, rotation/task ids), lifecycle
delegates (vibrate/wakelock/fingerprint/VPN/autofill/widget, real
checkPermission host grant), profile-brand delegate, AppOps overlay
op24, network type, DNS/routes mixed real+profile, GL extensions and
version level, screen System-default, non-discriminating features,
Chromium non-Chromium scope, NFC present, property persist/debug and
build version/type/tags/first_api, host/:black trusted process,
crashpad exec deliberate but unscoped NAT-01, host pass-through package
list user-configured default empty. Not exemptions: generic fail-open
never-break comments Patch110/124/126/136, camera/mic/sensor no-row
REAL/NOT_DONE, public IP/maps cannot-hide limits. Cleared: media
guessed ids blocked, sensitive authorities default-deny, host
FileProvider no paths, keystore alias prefix, WebView data suffix per
user/package/process, broadcast sender bound own user, management
server methods host-only, engine deleteDir symlink-safe, backup
identity validation. Coverage: identity hooks/gate/stub sections,
AppsRepository/profile wipe/installer/user/settings fully or sections,
provider/clipboard/notification/broadcast fully, account/keystore/
WebView sections; SystemProvider copy internals, intent resolution,
native redirect not line-by-line. Area not clean.

Phase 6 (Native) notes, 2027-01-02: no code changed, no NDK/device
verification. Pine findings are upstream vendored code except CMake
c++_static note. More candidates: resolveAtPath truncation/OOM
fail-open, MAC rewrite fail-open until profile pushed and netlink fd
bypasses, writeGotEntry unchecked mprotect, relocation table over
4MiB cached patched fail-open, open64 largefile/vararg UB, serveSelfExe
null buf, freeifaddrs leak rate-bounded, IO replace dead code,
prop_info direct parse bypass, addIORule null string UB latent,
JNI_OnLoad ignores registration failure, Pine extras malloc/delete UB
and spinlock on throw, getArgsArm64 unchecked critical arrays,
SuspendVM silent no-op, x86 latent not shipped. Cleared: netlink
bounds, snprintf bounds, errno preservation, fd leaks in IO area,
recursion via real pointers, mutex discipline spot checks, exec
refuse-by-default apart NAT-01, JNI registration signatures match,
setIOScope exemplary, cache flush on main trampolines, PC-relative
screening, method hooks under suspend. Coverage: IO/property/UnixFS
fully, NativeIOHook most sections, BoxCore/JniHook fully, pine-core
non-external fully; third_party bytehook/shadowhook/xz internals,
MakoGateHook/UnityCompat bodies not line-by-line. Area not clean.

Phase 5 (Android versions API21-34) notes, 2027-01-02: no code changed,
no device verification. Host targetSdk30 exempts target-gated Android
12/13/14 rules today (exported flags present, PendingIntent immutable,
FGS type, receiver flag, exact alarm, notification permission dialog),
but those block target raise (VER-10, VER-11). Device-level rules bite
now: background activity launch, runtime permissions, hidden-API field
drift. Guest runs under host UID/package, system sees host target30,
in-process setTargetSdkVersion guest value noted unproven which checks
use it. Cleared: version gating in HookManager generally sound,
BuildCompat constants, clipboard virtualized, telephony/Android ID
faked, QUERY_ALL_PACKAGES, job namespace API34 handled, guest exec
blocked so W^X moot, libblackbox 16KB page flag present (libpine future
SUSPECT beyond API34). Also candidates: connectivity PendingIntent
variants unhooked dead registration, mAllApplications host Application
callbacks in guest, ContentProviderDelegate truncation, dead
wrong-signature stubs. Coverage: manifests/permissions parsed, Bcore
Java grep-scanned 262 files plus stubs, runtime areas grep-scanned with
hit sections read; merged manifest and OEM behavior not proven. Area
not claimed clean.

Phase 4 (Memory/resources) notes, 2027-01-02: no code changed. Report
gave MEM-01 to MEM-05; MEM-06 to MEM-14 recorded above. Bounded/cleared:
HookAudit dedup capped 1000 and rotation correct, LiveTrace ring/queue
caps and 2MB rotation, marker maps capped 512, OsStub seen capped 1000,
picker grants capped, PendingTargetIntents capped 64+TTL, parcels recycle
in finally (16 sites), streams/cursors mostly closed, AppLogger 2MB and
LogcatTee 4MB rotation, WorkManager unique KEEP, no dynamic receivers in
app/. Minor exception-path fd leaks noted in sub-audits (FileUtils dead
readToString no callers SUSPECT, Md5Utils/writeToFile success-only close).
Coverage: engine area grep-scanned 146 files with relevant sections read,
fake/ grep-scanned 112 files with relevant sections read, app/ 73 files
listed/grep-scanned with most read substantially (LogsActivity and
UserProfileActivity partial). Native memory Phase 6. Area not claimed
clean.

Phase 3 (Threads) notes, 2027-01-02: no code changed. THR-01 verified
CONFIRMED with precondition mPackages non-empty: delete thread holds
mUserLock+mUsers+mPackages and blocks on mInstallLock, install thread
holds mInstallLock and blocks on mUsers/mUserLock/mPackages; same lock
objects (singletons), no release in between. Report gave THR-01 to THR-05;
THR-06 to THR-16 recorded above. Also found below cap, not separately
numbered: unsynchronized ActiveServices maps, ActivityStack launching set
race, ServiceManager broken DCL, BlackBoxCore.mServices plain HashMap,
BAccountManagerService saveAllAccounts parceling other users without
locks, BLocationManagerService listener map unsynchronized and pool-thread
leak per removeUpdates. Cleared: VirtualUserSettings identity fields
volatile, Sensor/Camera/UA WeakHashMaps synchronized, FileProvider cache
synchronized, clipboard ConcurrentHashMap, LiveTrace bounded async queue,
app/ has no runBlocking/GlobalScope/AsyncTask and launchOnUI really uses
Dispatchers.IO. Coverage: core/system+env+BlackBoxCore+proxy mostly read
fully (PMS outside install paths and IntentResolver scanned), fake/+engine
app/ grep-scanned with hit functions read, app/ UI thread-relevant files
read substantially. Native threads not read (Phase 6). Area not claimed
clean.

Phase 2 (Crashes) notes, 2027-01-02: no code changed. Report gave top 5
(CRS-01 to CRS-05); CRS-06 to CRS-14 and THR-01 are recorded above so they
are not lost. Mitigator verified: exceptions inside `MethodHook.hook()` are
caught by `ClassInvocationStub.java:610` and fail-closed or fall back, and
Pine callbacks are almost uniformly `catch (Throwable)`, so main crash
vectors are wrong-shaped return values and code outside those catches.
Fail-open paths observed against Eftia's fail-closed rule, to audit in
Phase 7 (not crash findings): `Patch126IdentityHook.java:122-133` wrapper
lets real method run on body failure; Patch110 screen/feature/queryEvents
fallbacks; `Patch124ChromiumPackageHook` and `Patch136GpuRendererHook`
explicitly fail-open. Whether any is a deliberate business exemption must
be identified from code in Phase 7. Coverage: fake/hook 37 files mostly
read fully (WebView wrappers and ClassInvocationStub partial), engine
core/proxy/entity mostly read fully (BActivityThread and 12 large app/
files scanned), fake/service+frameworks+delegate+provider+utils mostly
read fully (IConnectivityManagerProxy, ContentProviderStub sections,
SystemProviderStub settings internals, FileUtils partial). UI app/ module
and native code not read in Phase 2. Area not claimed clean.

Phase 1 (Build) notes, 2027-01-02: no code changed. This environment has no
javac/kotlinc/Android SDK/NDK, so nothing was compiled; compile/device remain
UNVERIFIED. Static scans found no compile error evidence in the working
`assembleCloneLab64Debug` variant: 580 Java + 70 Kotlin scanned for imports,
duplicate FQCN (0), illegal string escapes (0), brace imbalance (0), and
direct calls to Android APIs newer than each module compileSdk (none direct;
hits were reflection/log strings or guarded). CMake source/include lists,
manifest component class existence (app 15, Bcore 309 declarations),
manifest resource references, duplicate resources (304 scanned, 0 collisions),
and AIDL imports (55 files) were checked as described in the Phase 1 report.
The Gradle/workflow part of Phase 1 is NOT complete in this report, so
Phase 1 as a whole is not claimed clean.

Phase 9/10/11 notes, 2027-01-02: 37 findings FIXED-UNVERIFIED in
40 changed files plus this ledger, no deletions. Phase 10 stranger
re-verification: 30 PASS-STATIC, 7 REPAIRED (NAT-01, NAT-02, ISO-03,
MEM-01, CRS-12, VER-01, THR-06), 0 REJECTED. MEM-11 skipped (shared
binding delegate refactor). Compile/device UNVERIFIED: no Java/Kotlin/
Android SDK/NDK in audit environment. Final proof is green GitHub
Actions build plus phone test, especially NAT-01 crashpad allow marker
and Mako WebView login, VER-02/CRS-04 reflective shapes, ISO-05 legacy
signature update rejection. Protected gluedTail250/loginKeys253 files
byte-identical to original. Remaining FOUND/SUSPECT findings not fixed
in this build are listed above with reasons in phase reports: SUSPECT
unchanged by rule, large-design items, upstream Pine internals,
targetSdk-raise blockers.

Review merge 2027-01-02 (second reviewer, verified against AOSP):
- VER-02 constructor was wrong (int,boolean does not exist); corrected
  to public SyncNotedAppOp(int,String) yielding MODE_IGNORED.
- NAT-02 blanket EPERM replaced: common path syscalls routed to hooked
  wrappers (redirect/scope applies, own-scope works); symlink/link/
  mknod/inotify/fchmodat/utimensat/chdir/fchdir/utime stay blocked.
- ISO-03 grantUriPermissions providers allowed so FileProvider sharing
  works; FileProvider isolation remains open, needs grant tracking.
