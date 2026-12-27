# Patch 129 — early cpuinfo/cpufreq redirect + native read capture

Cumulative on Patch 128. Changed/new files only in the zip.

## 1. Early cpuinfo + cpufreq (BActivityThread)

Only the cpuinfo + cpufreq subset moves early:
`installEarlyCpuIdentityFiles()` runs in
`handleBindApplication` immediately after
`IOCore.get().enableRedirect(packageContext)` and before
every other hook install. It installs only when the Patch
127 snapshot seeded the holder
(`VirtualUserSettings.isSnapshotSeeded()`) AND the holder
user equals the bind user; otherwise it installs nothing,
marks `Patch129.EarlyCpu.fallback` REAL, and the late
`fakeProcIdentityFiles()` path runs unchanged (fail-open).

Content generation and getters are the shared existing
methods, values unchanged: `redirectProcCpuinfo(userId,
early)` (same Hardware/Serial/Revision rewrite of the real
file) and `redirectCpuFreqFiles(userId, cpufreqOnly,
skipCpufreq)` (early = the 3 cpufreq files per CPU only;
topology and the global present/possible/kernel_max files
stay late). No WebView, PackageManager or binder touch in
the early install — plain file writes plus
`IOCore.addRedirect`. Patch 109 isInit guard, Patch 124
Chromium, DNS order and native IP are untouched.

Late skip: early-installed flags
(`sEarlyCpuinfoInstalled` / `sEarlyCpuFreqInstalled` +
user id) make the late call skip exactly that subset
(addRedirect is first-wins; a late cpuinfo re-read would
read the fake file back). Late cpufreq after early
installs topology + globals only. Markers say early:
`Patch129.EarlyCpuinfo.served` PROFILE,
`Patch129.EarlyCpufreq.served` PROFILE (files=N),
`Patch129.EarlyCpuinfo.fallback` /
`Patch129.EarlyCpufreq.fallback` REAL,
`Patch129.Cpuinfo.lateSkipped` /
`Patch129.Cpufreq.lateSkipped` BY_DESIGN, and the existing
HookAudit addRedirect lines gain `early=true` /
`cpufreqOnly=true` / `cpufreqSkipped=true`.

## 2. Native read capture (NativeIOHook + Patch129Marker)

Java cannot see a native read, so this is native, reusing
the Patch 49 up-call pattern (cached class/method,
thread_local recursion guard, errno preserved) but not the
live-trace flag gate — the marker lands in Diagnostics
like Patch 127/128. The open-family wrappers tag the fd
when the path is `/proc/cpuinfo` or
`/sys/devices/system/cpu/cpuN/cpufreq/*` (PROFILE when a
redirect rewrote it, REAL when not; the fake file opened
directly counts PROFILE). New GOT entries: `read`,
`pread`, `pread64`, `fread`, `fgets` (observe only —
result and errno pass through untouched) plus `close`,
`fclose`, `dup`, `dup2`, `dup3` so fd reuse cannot
mislabel a later file; a successful `socket` or
`opendir` also clears the fd tag (`patch129ClearFd`),
since its brand-new fd could otherwise inherit a stale
cpuinfo/cpufreq tag from a file closed outside the
wrappers. Coverage line gains
`readcapture=N` (read-family slots).

Rate limit is native, per kind+source: first captured
read, then counts 10/50/100/500/every 1000. Marker:
`Patch129.NativeRead.cpuinfo.c<count>` /
`Patch129.NativeRead.cpufreq.c<count>`, source PROFILE or
REAL, detail `api=… file=… bytes=… count=… fd=…
firstLine=…`. First line is capped at 64 printable chars;
a REAL first line (cpuinfo or cpufreq — real device
data) is redacted to `<redacted-real>`; only a PROFILE
one shows the fake value. Fail-open: no marker class,
no env, untracked or out-of-range fd captures nothing
and never breaks the
read. `Patch129Marker.nativeRead` records directly (the
native side already rate-limited; the count in the event
name also defeats HookAudit dedup folding).

## Untouched

app/ tree byte-identical (Manual Clean/Stop/tile),
keystore and build.gradle unchanged and not in the zip.

## NOT_DONE

- Full compile not proven in VM (no Android SDK/Gradle
  build run); GitHub Actions green is the compile proof,
  phone run is the behaviour proof. Partial checks done:
  Patch129Marker javac against a HookAudit stub, and
  NativeIOHook.cpp clang -fsyntax-only for arm64 and
  arm32 (NDK r26b, API 28) both clean.
- Capture covers PLT read/pread/pread64/fread/fgets on
  tracked fds only: fortified `__read_chk`/`__fread_chk`,
  `getline`/`fscanf`, mmap, raw syscall, libc-internal and
  Java/libcore reads are not captured; absence of a
  NativeRead line does not prove no read happened.
- fds above 4095 are not tracked; an fd duplicated via
  fcntl F_DUPFD, or closed outside the wrappers and
  reused by a creator other than open/socket/opendir
  (e.g. accept, pipe), can lose or (rarely) mislabel
  capture.
- Early cpufreq partial install (some files failed,
  files>0) sets the early flag, so the late call does not
  retry the failed cpufreq files; topology/globals still
  install late. Full early failure falls back to late.
- Snapshot values are what early serves; a profile change
  after the host snapshot write is only picked up at the
  next launch snapshot, same as Patch 127 early values.

## Phone test

1. Install over Patch 128 without uninstall; cold launch
   Mako. Diagnostics: `Patch129.EarlyCpuinfo.served` and
   `Patch129.EarlyCpufreq.served` PROFILE early=true,
   `Patch129.Cpuinfo.lateSkipped` /
   `Patch129.Cpufreq.lateSkipped` BY_DESIGN, late summary
   `cpufreqSkipped=true`; cpuinfo Hardware and cpufreq
   values still profile (ProfileFakeCheck unchanged).
2. `Patch129.NativeRead.cpuinfo.c1` PROFILE with bytes and
   first line if a native lib reads cpuinfo; any
   `source=REAL` NativeRead line names a real leak path.
   Coverage `readcapture=` greater than 0.
3. Snapshot missing/corrupt launch: `EarlyCpu.fallback`
   REAL and the late install lines as before, no crash.
4. Task H5 load/login, Claude login + Play/GMS gate,
   call + immediate re-call (camera smooth, video starts
   at once, remote recording proof), Manual Clean/Stop/
   tile unchanged, full Diagnostics export.
