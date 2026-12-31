package top.niunaijun.blackbox.app;

import android.content.Context;
import android.os.Build;
import android.os.Debug;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import top.niunaijun.blackbox.fake.hook.Patch134Marker;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.locks.ReentrantLock;

import top.niunaijun.blackbox.BlackBoxCore;

/**
 * Patch 117 ANR watchdog, upgraded in Patch 118 to all-thread stall
 * dumps. Class name, flag file (patch117.enabled) and log file
 * (filesDir/diagnostics/patch117-anr.log) are deliberately KEPT from
 * Patch 117 so the Diagnostics toggle sync, the export section and
 * old exports stay readable; new lines carry a Patch118 prefix and
 * the old Patch117 markers are retained where they already existed.
 *
 * Why Patch 118: the Patch 117 watchdog proved the guest main thread
 * parks inside Mako's background_downloader Flutter plugin
 * (BDPlugin MethodChannel handler) for most of a 40 s+ cold open and
 * during ANR stalls, but a main-thread stack alone cannot say WHAT
 * it waits for: the lock/future/DB owner is another thread. So at
 * ~2 s and again at ~4 s of heartbeat stall this now dumps ALL Java
 * threads (Thread.getAllStackTraces, Java only, no native frames),
 * main first, then candidate threads (BLOCKED, or carrying
 * background_downloader / MethodChannel / Flutter / WorkManager /
 * Room / SQLite frames), then the rest, each with name/id/state/
 * priority/daemon and a capped stack. A header classifies the main
 * thread wait kind from its top frames (park / wait / join / latch /
 * future-get / binder / sqlite / io / monitor / cpu) and lists
 * candidate threads with their top frame. That classification is a
 * heuristic label, NOT proof of the lock owner: Android has no
 * ThreadMXBean lock-owner API, so ownership must be read from the
 * candidate stacks themselves (2 s vs 4 s comparison included via
 * mainTopSameAsFirstDump).
 *
 * MethodChannel method/channel name is NOT captured: the method name
 * is message data, not stack data, and capturing it would need a
 * Pine hook on guest-dex Flutter classes (no class-load hook exists
 * in CloneLab; forcing the guest class load or decoding the channel
 * ByteBuffer on the main thread adds hot-path own code and risks
 * altering plugin behaviour). The dump instead records channelHint:
 * the MethodChannel / BDPlugin / background_downloader frame classes
 * present in the main stack.
 *
 * Cost bounds so the dump cannot worsen the freeze it measures:
 * - Runs only on the below-normal-priority watchdog daemon thread,
 *   never on main; the 1 s heartbeat is still one volatile write.
 * - At most 2 dumps per stall episode (2 s + 4 s), full all-thread
 *   episodes rate-limited to one per 60 s and 20 per process;
 *   episodes inside the window fall back to the Patch 117 main-only
 *   dump and say so (rateLimited=1). Cold-open first stall is
 *   always a full episode.
 * - Per dump caps: 140 threads, 80 main frames, 28 frames for other
 *   threads, ~200 KB block, 512 KB file rotation (unchanged).
 *   Truncation drops least-interesting threads first and records
 *   the omitted count; main + candidates are written first.
 * - Logcat copy is header + candidates + main top frames only, so
 *   logd is not flooded during a freeze; the full dump is file-only.
 * - The dump string is built WITHOUT holding the file lock; the
 *   lock is held only for one append write. mark() (called on main)
 *   uses tryLock and drops its file line if a dump write is in
 *   progress (its logcat line already went out), so main can never
 *   block behind watchdog file IO (priority-inversion guard).
 * - Diagnostics-gated exactly as Patch 117 (flag file re-read every
 *   10 s, absent = ON fail-open, explicit "0" = OFF).
 *
 * Privacy: stacks are class/method/file:line only, no arguments, no
 * message data; thread names are included (they can contain a
 * package or feature name). Local diagnostics file + user-exported
 * Diagnostics section only, same as Patch 117.
 *
 * Everything is wrapped in try/catch(Throwable): instrumentation
 * must never break the clone, a call, video, or the Task page.
 * Identity values are not touched; no hooks are installed.
 */
public final class Patch117Watchdog {

    private static final String TAG = "Patch117";
    public static final String FILE_NAME = "patch117-anr.log";
    public static final String FLAG_NAME = "patch117.enabled";
    private static final long MAX_BYTES = 512 * 1024L;
    private static final long HEARTBEAT_MS = 1000L;
    private static final long CHECK_MS = 500L;
    private static final long DUMP1_MS = 2000L;
    private static final long DUMP2_MS = 4000L;
    // Patch 138 stage-progress watchdog: dump when no NEW cold
    // stage arrives for this long, heartbeat or not. 3 s is past
    // normal bind/hook-install stage gaps on the test phone yet
    // far before the ~30 s startup ANR kill; 8 s second dump
    // shows whether the same thread is still stuck. At most 2
    // dumps per stage episode; a new stage resets the episode.
    private static final long STAGE_DUMP1_MS = 3000L;
    private static final long STAGE_DUMP2_MS = 8000L;
    private static final String TERMINAL_STAGE = "app-onCreate-done";
    private static final int MAX_LOGCAT_THREADS = 80;
    private static final int MAX_LOGCAT_FRAMES = 8;
    private static final long SAMPLE_MS = 60_000L;
    private static final long FLAG_POLL_MS = 10_000L;
    private static final int MAX_FRAMES_FILE = 80;
    private static final int MAX_FRAMES_OTHER = 28;
    private static final int MAX_THREADS = 140;
    private static final int MAX_CANDIDATES_LISTED = 12;
    private static final int MAX_BLOCK_CHARS = 200_000;
    private static final long FULL_EPISODE_MIN_GAP_MS = 60_000L;
    private static final int MAX_FULL_EPISODES = 20;

    private static final ReentrantLock sFileLock = new ReentrantLock();
    // Patch 139 (step 1): every file operation the watchdog
    // thread used to do itself (cpuTicks /proc read, flag poll,
    // dump/sample/recovered append) goes through the OsStub
    // scope decision, which takes BActivityThread.mConfigLock.
    // The Patch 138 phone test stall holds exactly that lock on
    // the initProcess binder thread, so the watchdog parked
    // inside cpuTicks() before its first stage check and no
    // dump ever fired. Now: cpu time is a native call (no file
    // IO), and all watchdog file IO runs on this bounded IO
    // thread. If that thread parks on the suspect lock, the
    // queue fills and later file copies drop (logcat stays
    // primary); the watchdog loop itself never touches a file.
    private static final ArrayBlockingQueue<Runnable> sIoQueue =
            new ArrayBlockingQueue<Runnable>(16);
    private static volatile boolean sStarted = false;
    private static volatile boolean sStartClaimed = false;
    private static volatile boolean sEnabled = true;
    private static volatile long sFlagReadMs = 0L;
    private static volatile long sLastBeatMs = 0L;
    private static volatile long sFirstMarkMs = 0L;
    private static volatile String sPkg = "?";
    private static volatile String sProcess = "?";
    // Patch 138: last cold stage + when it arrived. Updated at
    // the very start of mark(), before its log/file work, so a
    // stall INSIDE mark() itself (Patch 137 phone test: log had
    // watchdog-start but never the next mark) still ages from
    // that stage. Terminal stage disarms the stage watch.
    private static volatile String sLastStage = null;
    private static volatile long sLastStageMs = 0L;
    private static volatile boolean sStageTerminal = false;
    // Top main frame of this episode's first dump, for the 2s/4s
    // same-stack comparison. Watchdog thread only.
    private static String sEpisodeMainTop = null;

    private Patch117Watchdog() {
    }

    /** Start once per clone process. Safe from any thread. Never throws. */
    public static void start(String pkg, String process) {
        try {
            if (pkg != null) {
                sPkg = pkg;
            }
            if (process != null) {
                sProcess = process;
            }
            if (sStarted) {
                return;
            }
            synchronized (Patch117Watchdog.class) {
                if (sStarted || sStartClaimed) {
                    return;
                }
                // Claim only: sStarted is set after the thread
                // really starts (Patch 139), so a failed start
                // can be retried by the next start() call
                // instead of silently never arming.
                sStartClaimed = true;
            }
            sEnabled = readFlag();
            sFlagReadMs = SystemClock.elapsedRealtime();
            sLastBeatMs = SystemClock.elapsedRealtime();
            final Handler main = new Handler(Looper.getMainLooper());
            final Runnable beat = new Runnable() {
                @Override
                public void run() {
                    sLastBeatMs = SystemClock.elapsedRealtime();
                    try {
                        main.postDelayed(this, HEARTBEAT_MS);
                    } catch (Throwable ignored) {
                        // Looper gone: watchdog ages out, dumps stop
                        // mattering because the process is dying.
                    }
                }
            };
            main.post(beat);
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    loop();
                }
            }, "Patch117Watchdog");
            t.setDaemon(true);
            t.setPriority(Math.max(Thread.MIN_PRIORITY, Thread.NORM_PRIORITY - 2));
            startIoThread();
            t.start();
            sStarted = true;
            mark("watchdog-start");
        } catch (Throwable e) {
            // Fail-open: no watchdog is better than a broken
            // clone. Patch 139: say so in logcat and release
            // the claim so a later start() can retry.
            sStartClaimed = false;
            try {
                Log.e(TAG, "Patch139 watchdog start failed"
                        + " pid=" + Process.myPid()
                        + " pkg=" + sPkg + " process=" + sProcess
                        + " error=" + e.getClass().getSimpleName());
            } catch (Throwable ignored) {
            }
        }
    }

    /** Patch 139: bounded IO thread; see sIoQueue comment. */
    private static void startIoThread() {
        Thread io = new Thread(new Runnable() {
            @Override
            public void run() {
                while (true) {
                    try {
                        sIoQueue.take().run();
                    } catch (Throwable ignored) {
                        // One failed/parked-then-failed IO task
                        // must not kill the IO thread.
                    }
                }
            }
        }, "Patch117WatchdogIO");
        io.setDaemon(true);
        io.setPriority(Math.max(Thread.MIN_PRIORITY,
                Thread.NORM_PRIORITY - 2));
        io.start();
    }

    /**
     * Patch 139: queue a file append for the IO thread. The
     * watchdog thread never appends directly, so a file write
     * parked on the suspect mConfigLock cannot stop stage or
     * heartbeat dumps. Queue full = file copy dropped, said
     * once per dropped dump block in logcat.
     */
    private static void appendLineAsync(final String text) {
        boolean queued = sIoQueue.offer(new Runnable() {
            @Override
            public void run() {
                appendLine(text, false);
            }
        });
        if (!queued && text != null
                && (text.startsWith("Patch138")
                    || text.startsWith("Patch118"))) {
            try {
                Log.e(TAG, "Patch139 watchdog file copy dropped"
                        + " (IO queue full) pid=" + Process.myPid());
            } catch (Throwable ignored) {
            }
        }
    }

    /** Patch 139: flag poll on the IO thread, never the loop. */
    private static void pollFlagAsync() {
        sIoQueue.offer(new Runnable() {
            @Override
            public void run() {
                sEnabled = readFlag();
            }
        });
    }

    /**
     * Cold-start stage timestamp. Few calls per launch, each one
     * small append + one logcat line, only while enabled. Never
     * throws, and never blocks main behind a dump write (tryLock).
     */
    public static void mark(String stage) {
        try {
            // Patch 137 step 2: stage marks ALWAYS reach
            // logcat (few per launch, no flood), even with
            // Diagnostics off -- the Patch 136 ANR had no
            // stage evidence because marks were flag-gated
            // and the file write was sunk. The file append
            // below stays Diagnostics-gated.
            long now = SystemClock.elapsedRealtime();
            // Patch 138: record stage progress FIRST, before
            // any log/file work that could itself stall. Marks
            // after the terminal stage (launch-swap etc.) do
            // not revive the stage watch.
            if (!sStageTerminal && stage != null) {
                sLastStage = stage;
                sLastStageMs = now;
                if (TERMINAL_STAGE.equals(stage)) {
                    sStageTerminal = true;
                }
            }
            if (sFirstMarkMs == 0L) {
                sFirstMarkMs = now;
            }
            String line = "Patch117 COLD stage=" + stage
                    + " pid=" + Process.myPid()
                    + " pkg=" + sPkg + " process=" + sProcess
                    + " tMs=" + now
                    + " deltaFromFirstMs=" + (now - sFirstMarkMs)
                    + " wallMs=" + System.currentTimeMillis();
            Log.i(TAG, line);
            if (sEnabled) {
                appendLine(line, false);
            }
        } catch (Throwable ignored) {
            // Never throw out of instrumentation.
        }
    }

    private static volatile long sLastIdentityCheckMs = 0L;
    private static int sIdentityMismatchStreak = 0;

    private static void identityReverify() {
        try {
            if (!VirtualUserSettings.isProfileLoaded()) {
                return;
            }
            String bad = null;
            if (VirtualUserSettings.getIdentitySalt() == null
                    || VirtualUserSettings.getIdentitySalt().isEmpty()) {
                bad = "identity-salt-missing";
            } else if (!eq(Build.MODEL,
                    VirtualUserSettings.effectiveModel())) {
                bad = "Build.MODEL";
            } else if (!eq(Build.BRAND,
                    VirtualUserSettings.effectiveBrand())) {
                bad = "Build.BRAND";
            } else if (!eq(Build.FINGERPRINT,
                    VirtualUserSettings.effectiveFingerprint())) {
                bad = "Build.FINGERPRINT";
            }
            if (bad == null) {
                // Patch 150 audit: profile changed under a
                // running clone (salt/androidId in prefs no
                // longer match the holder) = stale profile
                // serving; stop instead of mixing personas.
                try {
                    android.content.Context ctx =
                            top.niunaijun.blackbox.BlackBoxCore
                                    .getContext();
                    if (ctx != null) {
                        android.content.SharedPreferences prefs =
                                top.niunaijun.blackbox.utils
                                        .GuestSafePrefs.get(ctx,
                                                "virtual_profile_store");
                        String prefix = "user_"
                                + VirtualUserSettings.getCurrentUserId()
                                + "_";
                        String storedSalt = prefs.getString(
                                prefix + "identity_salt", null);
                        if (storedSalt != null
                                && !storedSalt.equals(
                                        VirtualUserSettings
                                                .getIdentitySalt())) {
                            bad = "profile-changed-salt";
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
            if (bad == null) {
                sIdentityMismatchStreak = 0;
                return;
            }
            sIdentityMismatchStreak++;
            Log.e(TAG, "Patch150 identity reverify mismatch "
                    + bad + " streak=" + sIdentityMismatchStreak
                    + " pid=" + Process.myPid() + " pkg=" + sPkg);
            if (sIdentityMismatchStreak >= 2) {
                Patch134Marker.mark("IdentityReverify.blocked",
                        "ERROR", bad + " pkg=" + sPkg
                                + " process=" + sProcess);
                // Stop before further real values can be read.
                Process.killProcess(Process.myPid());
                System.exit(0);
            }
        } catch (Throwable ignored) {
            // Reverify must never crash the watchdog loop.
        }
    }

    private static boolean eq(String actual, String expected) {
        return expected == null || expected.isEmpty()
                || expected.equals(actual);
    }

    private static void loop() {
        boolean dumped1 = false;
        boolean dumped2 = false;
        boolean episodeFull = false;
        long stallStartBeatMs = 0L;
        long stallCpuTicksStart = -1L;
        long lastFullEpisodeMs = 0L;
        int fullEpisodes = 0;
        long lastSampleMs = SystemClock.elapsedRealtime();
        long lastCpuTicks = cpuTicks();
        // Patch 138 stage-episode state (watchdog thread only).
        boolean stageDumped1 = false;
        boolean stageDumped2 = false;
        long stageEpisodeMs = 0L;
        long stageCpuTicksStart = -1L;
        // Patch 139: dump attempts per episode; a failed dump
        // retries on later ticks (bounded), it no longer eats
        // the episode silently.
        int stageAttempts1 = 0;
        int stageAttempts2 = 0;
        int heartbeatAttempts1 = 0;
        int heartbeatAttempts2 = 0;
        while (true) {
            try {
                Thread.sleep(CHECK_MS);
                long now = SystemClock.elapsedRealtime();
                if (now - sFlagReadMs >= FLAG_POLL_MS) {
                    sFlagReadMs = now;
                    // Patch 139: never read the flag file on
                    // the watchdog thread (OsStub scope ->
                    // mConfigLock); poll on the IO thread.
                    pollFlagAsync();
                }
                long age = now - sLastBeatMs;
                // Patch 150: runtime identity re-verification.
                // A hook that dies or a profile that changes
                // days into a run must not silently start
                // serving real/previous values: re-check core
                // identity against the profile every 60s, and
                // stop this guest process on two consecutive
                // mismatches (one transient read cannot kill).
                if (now - sLastIdentityCheckMs >= 60_000L) {
                    sLastIdentityCheckMs = now;
                    identityReverify();
                }
                // Patch 138 stage-progress watch: independent
                // of the heartbeat. The Patch 137 ANR had a
                // live main looper (heartbeat beating) while
                // the binder/bind thread never advanced a
                // stage, so the heartbeat dump never fired.
                if (sStageTerminal || sLastStageMs == 0L) {
                    stageDumped1 = false;
                    stageDumped2 = false;
                    stageAttempts1 = 0;
                    stageAttempts2 = 0;
                    stageEpisodeMs = 0L;
                    stageCpuTicksStart = -1L;
                } else {
                    if (sLastStageMs != stageEpisodeMs) {
                        if ((stageDumped1 || stageDumped2)
                                && stageEpisodeMs != 0L) {
                            Log.e(TAG, "Patch138 STAGE-WATCHDOG"
                                    + " recovered stage=" + sLastStage
                                    + " pid=" + Process.myPid()
                                    + " pkg=" + sPkg
                                    + " process=" + sProcess
                                    + " wallMs="
                                    + System.currentTimeMillis());
                        }
                        stageEpisodeMs = sLastStageMs;
                        sEpisodeMainTop = null;
                        stageCpuTicksStart = cpuTicks();
                        stageDumped1 = false;
                        stageDumped2 = false;
                        stageAttempts1 = 0;
                        stageAttempts2 = 0;
                    }
                    long stageAge = now - sLastStageMs;
                    // Patch 139: flag set AFTER the dump, and
                    // only on success (or 3 attempts), so a
                    // dump that fails mid-build is retried
                    // instead of eating the episode.
                    if (!stageDumped1 && stageAge >= STAGE_DUMP1_MS) {
                        stageAttempts1++;
                        if (dumpStall("stage-3s", stageAge, true,
                                stageCpuTicksStart, "stage",
                                sLastStage, stageAge, age)
                                || stageAttempts1 >= 3) {
                            stageDumped1 = true;
                        }
                    }
                    if (!stageDumped2 && stageAge >= STAGE_DUMP2_MS) {
                        stageAttempts2++;
                        if (dumpStall("stage-8s", stageAge, true,
                                stageCpuTicksStart, "stage",
                                sLastStage, stageAge, age)
                                || stageAttempts2 >= 3) {
                            stageDumped2 = true;
                        }
                    }
                }
                if (age >= DUMP1_MS) {
                    if (stallStartBeatMs == 0L) {
                        stallStartBeatMs = sLastBeatMs;
                        stallCpuTicksStart = cpuTicks();
                        sEpisodeMainTop = null;
                        // Rate limit decided once per episode, so
                        // the 2 s and 4 s dumps are the same kind.
                        episodeFull = sEnabled
                                && fullEpisodes < MAX_FULL_EPISODES
                                && (lastFullEpisodeMs == 0L
                                    || now - lastFullEpisodeMs >= FULL_EPISODE_MIN_GAP_MS);
                        if (episodeFull) {
                            fullEpisodes++;
                            lastFullEpisodeMs = now;
                        }
                    }
                    // Patch 137 step 2: main-thread stall dump
                    // reaches logcat even with Diagnostics off
                    // (main-only then; full all-thread dump
                    // stays Diagnostics-gated via episodeFull).
                    if (!dumped1) {
                        heartbeatAttempts1++;
                        if (dumpStall("2s", age, episodeFull,
                                stallCpuTicksStart)
                                || heartbeatAttempts1 >= 3) {
                            dumped1 = true;
                        }
                    }
                    if (!dumped2 && age >= DUMP2_MS) {
                        heartbeatAttempts2++;
                        if (dumpStall("4s", age, episodeFull,
                                stallCpuTicksStart)
                                || heartbeatAttempts2 >= 3) {
                            dumped2 = true;
                        }
                    }
                } else {
                    if (stallStartBeatMs != 0L && (dumped1 || dumped2)) {
                        String line = "Patch117 ANR-WATCHDOG recovered"
                                + " pid=" + Process.myPid()
                                + " pkg=" + sPkg + " process=" + sProcess
                                + " stallMs=" + (sLastBeatMs - stallStartBeatMs)
                                + " wallMs=" + System.currentTimeMillis()
                                + " Patch118 fullDump=" + (episodeFull ? "1" : "0");
                        Log.e(TAG, line);
                        appendLineAsync(line); // Patch139: IO thread, never park watchdog
                    }
                    dumped1 = false;
                    dumped2 = false;
                    heartbeatAttempts1 = 0;
                    heartbeatAttempts2 = 0;
                    episodeFull = false;
                    stallStartBeatMs = 0L;
                    stallCpuTicksStart = -1L;
                    sEpisodeMainTop = null;
                }
                if (sEnabled && now - lastSampleMs >= SAMPLE_MS) {
                    long ticks = cpuTicks();
                    long tickDelta = (ticks >= 0 && lastCpuTicks >= 0)
                            ? ticks - lastCpuTicks : -1L;
                    lastCpuTicks = ticks;
                    lastSampleMs = now;
                    appendLineAsync(sampleLine("SAMPLE", tickDelta, ticks, -1)); // Patch139
                }
            } catch (Throwable ignored) {
                // The watchdog must outlive its own failures; the
                // next 500 ms tick retries. InterruptedException
                // lands here too and simply shortens one sleep.
            }
        }
    }

    /**
     * One stall dump. full=true: all Java threads; full=false
     * (rate-limited episode): Patch 117 main-only behaviour, labelled.
     * Built lock-free on the watchdog thread; one append at the end.
     */
    private static boolean dumpStall(String stage, long ageMs, boolean full,
                                  long stallCpuTicksStart) {
        return dumpStall(stage, ageMs, full, stallCpuTicksStart,
                "heartbeat", sLastStage,
                sLastStageMs == 0L ? -1L
                        : SystemClock.elapsedRealtime() - sLastStageMs,
                ageMs);
    }

    private static boolean dumpStall(String stage, long ageMs, boolean full,
                                  long stallCpuTicksStart, String kind,
                                  String lastStage, long stageAgeMs,
                                  long heartbeatAgeMs) {
        // Patch 139: header to logcat FIRST, before building
        // the block. If getAllStackTraces/block-building stalls
        // or throws, this line still proves the dump began,
        // with the stage it was measuring.
        try {
            Log.e(TAG, ("stage".equals(kind)
                            ? "Patch139 STAGE-WATCHDOG dump-begin stage="
                            : "Patch139 ANR-WATCHDOG dump-begin stage=")
                    + stage
                    + " kind=" + kind
                    + " lastStage=" + lastStage
                    + " stageAgeMs=" + stageAgeMs
                    + " heartbeatAgeMs=" + heartbeatAgeMs
                    + " pid=" + Process.myPid()
                    + " pkg=" + sPkg + " process=" + sProcess
                    + " wallMs=" + System.currentTimeMillis());
        } catch (Throwable ignored) {
        }
        try {
            Thread main = Looper.getMainLooper().getThread();
            long ticksNow = cpuTicks();
            long cpuDeltaStall = (ticksNow >= 0 && stallCpuTicksStart >= 0)
                    ? ticksNow - stallCpuTicksStart : -1L;
            Map<Thread, StackTraceElement[]> all = null;
            if (full) {
                try {
                    all = Thread.getAllStackTraces();
                } catch (Throwable ignored) {
                    all = null; // fall back to main-only below
                }
            }
            StackTraceElement[] mainFrames;
            if (all != null && all.get(main) != null) {
                mainFrames = all.get(main);
            } else {
                mainFrames = main.getStackTrace();
            }
            String mainTop = mainFrames.length > 0
                    ? mainFrames[0].toString() : "(no frames)";
            String sameAsFirst;
            if (sEpisodeMainTop == null) {
                sEpisodeMainTop = mainTop;
                sameAsFirst = "first";
            } else {
                sameAsFirst = sEpisodeMainTop.equals(mainTop) ? "1" : "0";
            }
            int threadCount = all != null ? all.size() : -1;

            StringBuilder sb = new StringBuilder();
            sb.append("stage".equals(kind)
                            ? "Patch138 STAGE-WATCHDOG stage="
                            : "Patch118 ANR-WATCHDOG stage=")
                    .append(stage)
                    .append(" kind=").append(kind)
                    .append(" lastStage=").append(lastStage)
                    .append(" stageAgeMs=").append(stageAgeMs)
                    .append(" heartbeatAgeMs=").append(heartbeatAgeMs)
                    .append(" stallAgeMs=").append(ageMs)
                    .append(" pid=").append(Process.myPid())
                    .append(" pkg=").append(sPkg)
                    .append(" process=").append(sProcess)
                    .append(" mainState=").append(main.getState())
                    .append(" fullDump=").append(all != null ? "1" : "0")
                    .append(" rateLimited=").append(full ? "0" : "1")
                    .append(" threads=").append(threadCount)
                    .append(" mainTopSameAsFirstDump=").append(sameAsFirst)
                    .append(" waitKind=").append(classifyWait(main, mainFrames))
                    .append(" channelHint=").append(channelHint(mainFrames))
                    .append(" methodName=not-captured")
                    .append(" elapsedMs=").append(SystemClock.elapsedRealtime())
                    .append(" wallMs=").append(System.currentTimeMillis())
                    .append('\n');
            sb.append(sampleLine("STALL-SAMPLE", cpuDeltaStall, ticksNow, threadCount))
                    .append('\n');
            List<Thread> ordered = null;
            if (all != null) {
                ordered = orderedThreads(main, all);
                sb.append(stateCounts(all)).append('\n');
                appendCandidates(sb, main, all, ordered);
            }
            appendThread(sb, main, mainFrames, true, true);
            int omitted = 0;
            if (all != null) {
                int written = 0;
                for (int i = 0; i < ordered.size(); i++) {
                    Thread t = ordered.get(i);
                    if (t == main) {
                        continue;
                    }
                    if (written >= MAX_THREADS || sb.length() > MAX_BLOCK_CHARS) {
                        omitted++;
                        continue;
                    }
                    written++;
                    appendThread(sb, t, all.get(t), false, isCandidate(t, all.get(t)));
                }
                if (omitted > 0) {
                    sb.append("Patch118 omittedThreads=").append(omitted)
                            .append(" (caps: ").append(MAX_THREADS)
                            .append(" threads / ").append(MAX_BLOCK_CHARS)
                            .append(" chars; main+candidates written first)\n");
                }
            }
            sb.append("Patch118 END stage=").append(stage)
                    .append(" wallMs=").append(System.currentTimeMillis())
                    .append('\n');
            // Patch 138: logcat FIRST, file append after. If
            // the stuck thread holds the file lock inside
            // mark()/appendLine, a file-first dump would block
            // the watchdog and the evidence would never reach
            // logcat -- exactly the failure being measured.
            if ("stage".equals(kind) && all != null) {
                logcatAllThreads(sb.toString(), main, all, ordered);
            } else {
                // Heartbeat dump logcat copy: header + sample +
                // candidates + main top frames only.
                Log.e(TAG, logcatSummary(sb.toString(), mainFrames));
            }
            appendLineAsync(sb.toString()); // Patch139: logcat primary, file copy on IO thread
            return true;
        } catch (Throwable e) {
            // Patch 139: a failed dump says so in logcat; the
            // caller retries (bounded) instead of the episode
            // being silently eaten.
            try {
                Log.e(TAG, "Patch139 watchdog dump failed stage="
                        + stage + " kind=" + kind
                        + " pid=" + Process.myPid()
                        + " error=" + e.getClass().getSimpleName());
            } catch (Throwable ignored) {
            }
            return false;
        }
    }

    /** First lines of the block plus main top frames, frame-capped. */
    private static String logcatSummary(String block, StackTraceElement[] mainFrames) {
        StringBuilder logSb = new StringBuilder();
        String[] lines = block.split("\n");
        int head = Math.min(lines.length, 2 + MAX_CANDIDATES_LISTED + 1);
        for (int i = 0; i < head; i++) {
            // Stop the head at the main thread block; its frames
            // are added capped below instead of in full.
            if (lines[i].startsWith("-- thread") && i >= 2) {
                break;
            }
            if (logSb.length() > 0) {
                logSb.append('\n');
            }
            logSb.append(lines[i]);
        }
        int n = Math.min(mainFrames.length, 12);
        for (int i = 0; i < n; i++) {
            logSb.append("\n    at ").append(mainFrames[i]);
        }
        logSb.append("\nPatch118 full all-thread dump in patch117-anr.log");
        return logSb.toString();
    }

    /**
     * Patch 138: all-thread dump to logcat, chunked one thread
     * per Log.e call (a single huge message is truncated by
     * logd). Bounded: MAX_LOGCAT_THREADS threads, main first
     * then candidates, MAX_LOGCAT_FRAMES frames each (main 12).
     * The full dump still goes to the file afterwards.
     */
    private static void logcatAllThreads(String block, Thread main,
                                         Map<Thread, StackTraceElement[]> all,
                                         List<Thread> ordered) {
        String[] lines = block.split("\n");
        StringBuilder head = new StringBuilder();
        int headLines = Math.min(lines.length,
                2 + MAX_CANDIDATES_LISTED + 1);
        for (int i = 0; i < headLines; i++) {
            if (lines[i].startsWith("-- thread") && i >= 2) {
                break;
            }
            if (head.length() > 0) {
                head.append('\n');
            }
            head.append(lines[i]);
        }
        Log.e(TAG, head.toString());
        int written = 0;
        for (int i = 0; i < ordered.size(); i++) {
            Thread t = ordered.get(i);
            if (written >= MAX_LOGCAT_THREADS) {
                Log.e(TAG, "Patch138 logcat threads truncated,"
                        + " omitted=" + (ordered.size() - written)
                        + " (full dump in patch117-anr.log)");
                break;
            }
            written++;
            StackTraceElement[] frames = all.get(t);
            StringBuilder tb = new StringBuilder();
            tb.append("Patch138 thread name=\"")
                    .append(safeName(t.getName())).append('"')
                    .append(" id=").append(t.getId())
                    .append(" state=").append(t.getState())
                    .append(t == main ? " MAIN" : "")
                    .append(" frames=")
                    .append(frames != null ? frames.length : 0);
            if (t == Thread.currentThread()) {
                tb.append("\n    (watchdog self, frames omitted)");
            } else if (frames != null) {
                int cap = t == main ? 12 : MAX_LOGCAT_FRAMES;
                int n = Math.min(frames.length, cap);
                for (int f = 0; f < n; f++) {
                    tb.append("\n    at ").append(frames[f]);
                }
                if (frames.length > n) {
                    tb.append("\n    ... ").append(frames.length - n)
                            .append(" more frames");
                }
            }
            Log.e(TAG, tb.toString());
        }
        Log.e(TAG, "Patch138 STAGE-WATCHDOG logcat dump end"
                + " threadsWritten=" + written);
    }

    private static void appendThread(StringBuilder sb, Thread t,
                                     StackTraceElement[] frames,
                                     boolean isMain, boolean candidate) {
        sb.append("-- thread name=\"").append(safeName(t.getName())).append('"')
                .append(" id=").append(t.getId())
                .append(" state=").append(t.getState())
                .append(" prio=").append(t.getPriority())
                .append(" daemon=").append(t.isDaemon() ? "1" : "0")
                .append(isMain ? " MAIN" : "")
                .append(candidate && !isMain ? " CANDIDATE" : "")
                .append(" frames=").append(frames != null ? frames.length : 0)
                .append('\n');
        if (t == Thread.currentThread()) {
            sb.append("    (watchdog self, frames omitted)\n");
            return;
        }
        if (frames == null) {
            sb.append("    (no stack)\n");
            return;
        }
        int cap = isMain ? MAX_FRAMES_FILE : MAX_FRAMES_OTHER;
        int n = Math.min(frames.length, cap);
        for (int i = 0; i < n; i++) {
            sb.append("    at ").append(frames[i]).append('\n');
        }
        if (frames.length > n) {
            sb.append("    ... ").append(frames.length - n)
                    .append(" more frames\n");
        }
    }

    /** Candidate summary: BLOCKED or interesting-frame threads. */
    private static void appendCandidates(StringBuilder sb, Thread main,
                                         Map<Thread, StackTraceElement[]> all,
                                         List<Thread> ordered) {
        int listed = 0;
        int total = 0;
        for (int k = 0; k < ordered.size(); k++) {
            Thread t = ordered.get(k);
            if (t == main || t == Thread.currentThread()) {
                continue;
            }
            String why = candidateWhy(t, all.get(t));
            if (why == null) {
                continue;
            }
            total++;
            if (listed < MAX_CANDIDATES_LISTED) {
                listed++;
                StackTraceElement[] f = all.get(t);
                sb.append("Patch118 CANDIDATE name=\"")
                        .append(safeName(t.getName())).append('"')
                        .append(" id=").append(t.getId())
                        .append(" state=").append(t.getState())
                        .append(" why=").append(why)
                        .append(" top=")
                        .append(f != null && f.length > 0 ? f[0].toString() : "(no frames)")
                        .append('\n');
            }
        }
        sb.append("Patch118 candidatesTotal=").append(total)
                .append(" listed=").append(listed)
                .append(" (heuristic only, not proof of lock owner)\n");
    }

    private static boolean isCandidate(Thread t, StackTraceElement[] frames) {
        return candidateWhy(t, frames) != null;
    }

    /** Why this thread may hold what main waits for, or null. */
    private static String candidateWhy(Thread t, StackTraceElement[] frames) {
        if (t.getState() == Thread.State.BLOCKED) {
            return "blocked-on-monitor";
        }
        if (frames == null) {
            return null;
        }
        int n = Math.min(frames.length, 40);
        for (int i = 0; i < n; i++) {
            String s = (frames[i].getClassName() + "." + frames[i].getMethodName())
                    .toLowerCase(Locale.US);
            if (s.contains("background_downloader") || s.contains("bdplugin")) {
                return "background_downloader-frame";
            }
            if (s.contains("methodchannel") || s.contains("io.flutter")) {
                return "flutter-channel-frame";
            }
            if (s.contains("androidx.work") || s.contains("workmanager")) {
                return "workmanager-frame";
            }
            if (s.contains("androidx.room") || s.contains("sqlite")) {
                return "room-sqlite-frame";
            }
            // Patch 138: the suspected stall is a binder/bind
            // thread inside CloneLab host code, so those frames
            // make a thread a listed candidate too.
            if (s.contains("top.niunaijun.blackbox")
                    || s.contains("com.clonelab")) {
                return "blackbox-frame";
            }
            if (s.contains("binder") || s.contains("transact")) {
                return "binder-frame";
            }
        }
        return null;
    }

    /** Main first, then candidates, then BLOCKED, then the rest. */
    private static List<Thread> orderedThreads(Thread main,
                                               Map<Thread, StackTraceElement[]> all) {
        // Ranks precomputed once per thread: candidateWhy scans
        // frames and allocates, so it must not run inside the sort
        // comparator (that would be thousands of allocations during
        // the freeze being measured).
        final IdentityHashMap<Thread, Integer> ranks =
                new IdentityHashMap<Thread, Integer>();
        List<Thread> list = new ArrayList<Thread>(all.keySet());
        for (int i = 0; i < list.size(); i++) {
            Thread t = list.get(i);
            int rank;
            if (t == main) {
                rank = 0;
            } else if (isCandidate(t, all.get(t))) {
                rank = 1;
            } else if (t.getState() == Thread.State.BLOCKED) {
                rank = 2;
            } else if (t.getState() == Thread.State.RUNNABLE) {
                rank = 3;
            } else {
                rank = 4;
            }
            ranks.put(t, Integer.valueOf(rank));
        }
        Collections.sort(list, new Comparator<Thread>() {
            @Override
            public int compare(Thread a, Thread b) {
                int ra = ranks.get(a).intValue();
                int rb = ranks.get(b).intValue();
                if (ra != rb) {
                    return ra - rb;
                }
                String na = a.getName() != null ? a.getName() : "";
                String nb = b.getName() != null ? b.getName() : "";
                return na.compareTo(nb);
            }
        });
        return list;
    }

    private static String stateCounts(Map<Thread, StackTraceElement[]> all) {
        int runnable = 0;
        int blocked = 0;
        int waiting = 0;
        int timed = 0;
        int other = 0;
        for (Thread t : all.keySet()) {
            Thread.State s = t.getState();
            if (s == Thread.State.RUNNABLE) {
                runnable++;
            } else if (s == Thread.State.BLOCKED) {
                blocked++;
            } else if (s == Thread.State.WAITING) {
                waiting++;
            } else if (s == Thread.State.TIMED_WAITING) {
                timed++;
            } else {
                other++;
            }
        }
        return "Patch118 threadStates runnable=" + runnable
                + " blocked=" + blocked
                + " waiting=" + waiting
                + " timedWaiting=" + timed
                + " other=" + other;
    }

    /**
     * Heuristic wait classification from the main thread top frames.
     * A label for reading the dump, never a proven root cause.
     */
    private static String classifyWait(Thread main, StackTraceElement[] frames) {
        if (main.getState() == Thread.State.BLOCKED) {
            return "monitor-blocked";
        }
        int n = Math.min(frames.length, 14);
        for (int i = 0; i < n; i++) {
            String s = (frames[i].getClassName() + "." + frames[i].getMethodName())
                    .toLowerCase(Locale.US);
            if (s.contains("locksupport.park") || s.contains("unsafe.park")) {
                // Park sub-kind from the frames below the park.
                for (int j = i; j < Math.min(frames.length, 24); j++) {
                    String d = (frames[j].getClassName() + "." + frames[j].getMethodName())
                            .toLowerCase(Locale.US);
                    if (d.contains("countdownlatch")) {
                        return "park-latch";
                    }
                    if (d.contains("futuretask") || d.contains("completablefuture")) {
                        return "park-future-get";
                    }
                    if (d.contains("reentrantlock") || d.contains("abstractqueuedsynchronizer")) {
                        return "park-lock";
                    }
                    if (d.contains("semaphore")) {
                        return "park-semaphore";
                    }
                    if (d.contains("runblocking") || d.contains("blockingeventloop")) {
                        return "park-runblocking";
                    }
                }
                return "park-unknown";
            }
            if (s.equals("java.lang.object.wait")) {
                return "object-wait";
            }
            if (s.equals("java.lang.thread.join")) {
                return "thread-join";
            }
            if (s.contains("binderproxy.transact") || s.contains("transactnative")) {
                return "binder-transact";
            }
            if (s.contains("sqlite")) {
                return "sqlite";
            }
            if (s.contains("socketinputstream") || s.contains("fileinputstream.read")
                    || s.contains("randomaccessfile")) {
                return "io-read";
            }
            if (s.equals("java.lang.thread.sleep")) {
                return "sleep";
            }
        }
        if (main.getState() == Thread.State.RUNNABLE) {
            return "runnable-cpu-or-native";
        }
        return "unknown";
    }

    /**
     * MethodChannel / plugin frame classes in the main stack, if any.
     * The channel method name itself is message data and is not
     * captured (see class comment).
     */
    private static String channelHint(StackTraceElement[] frames) {
        StringBuilder hint = new StringBuilder();
        int found = 0;
        for (int i = 0; i < frames.length && found < 4; i++) {
            String cls = frames[i].getClassName();
            String lower = cls.toLowerCase(Locale.US);
            if (lower.contains("methodchannel") || lower.contains("bdplugin")
                    || lower.contains("background_downloader")) {
                if (hint.indexOf(cls) < 0) {
                    if (found > 0) {
                        hint.append(',');
                    }
                    hint.append(cls);
                    found++;
                }
            }
        }
        return found > 0 ? hint.toString() : "none-in-stack";
    }

    private static String safeName(String name) {
        if (name == null) {
            return "?";
        }
        String s = name.replace('\n', ' ').replace('\r', ' ').replace('"', '\'');
        return s.length() > 80 ? s.substring(0, 80) : s;
    }

    private static String sampleLine(String kind, long cpuTickDelta,
                                     long cpuTicksAbs, int threadCount) {
        long pssKb = -1L;
        try {
            pssKb = Debug.getPss();
        } catch (Throwable ignored) {
            // Keep -1: unknown, never a guessed number.
        }
        Runtime rt = Runtime.getRuntime();
        long heapUsedKb = (rt.totalMemory() - rt.freeMemory()) / 1024L;
        long heapMaxKb = rt.maxMemory() / 1024L;
        int threads = threadCount >= 0 ? threadCount : Thread.activeCount();
        return "Patch117 " + kind
                + " pid=" + Process.myPid()
                + " pkg=" + sPkg + " process=" + sProcess
                + " pssKb=" + pssKb
                + " heapUsedKb=" + heapUsedKb
                + " heapMaxKb=" + heapMaxKb
                + " threads=" + threads
                + ("SAMPLE".equals(kind) ? " cpuTicksDelta60s=" : " cpuTicksDeltaSinceStallDetected=") + cpuTickDelta
                + " wallMs=" + System.currentTimeMillis()
                + " Patch118 cpuTicksAbs=" + cpuTicksAbs;
    }

    /**
     * Process CPU time in ms, or -1. Patch 139: native
     * Process.getElapsedCpuTime (API 24+, clock_gettime
     * CLOCK_PROCESS_CPUTIME_ID) instead of reading
     * /proc/self/stat -- that FileReader went through the
     * OsStub scope decision into mConfigLock, the exact lock
     * the Patch 138 stall holds, and parked the watchdog
     * before its first stage check. No file IO here, ever.
     * Values are CPU ms since Patch 139 (were /proc ticks);
     * the sampleLine labels are kept for export compatibility.
     */
    private static long cpuTicks() {
        try {
            if (Build.VERSION.SDK_INT < 24) {
                return -1L;
            }
            long ms = Process.getElapsedCpuTime();
            return ms >= 0L ? ms : -1L;
        } catch (Throwable ignored) {
            return -1L;
        }
    }

    /** Flag file: absent = ON (fail-open), "0" = OFF, else ON. */
    private static boolean readFlag() {
        try {
            Context ctx = BlackBoxCore.getContext();
            if (ctx == null) {
                return true;
            }
            File flag = new File(new File(ctx.getFilesDir(), "diagnostics"), FLAG_NAME);
            if (!flag.exists()) {
                return true;
            }
            FileInputStream in = new FileInputStream(flag);
            try {
                int b = in.read();
                return b != '0';
            } finally {
                in.close();
            }
        } catch (Throwable ignored) {
            return true;
        }
    }

    /**
     * One append per block; rotation at 512 KB. Never throws.
     * waitForLock=false (mark, on main): tryLock only, drop the file
     * line rather than block main behind a dump write.
     */
    private static void appendLine(String text, boolean waitForLock) {
        boolean locked;
        if (waitForLock) {
            sFileLock.lock();
            locked = true;
        } else {
            locked = sFileLock.tryLock();
        }
        if (!locked) {
            // Patch 139: a dropped dump file copy is said in
            // logcat (COLD marks stay silent, they are few and
            // their logcat line already went out).
            if (text != null && (text.startsWith("Patch138")
                    || text.startsWith("Patch118"))) {
                try {
                    Log.e(TAG, "Patch139 watchdog file copy dropped"
                            + " (file lock held) pid="
                            + Process.myPid());
                } catch (Throwable ignored) {
                }
            }
            return;
        }
        try {
            Context ctx = BlackBoxCore.getContext();
            if (ctx == null) {
                return;
            }
            File dir = new File(ctx.getFilesDir(), "diagnostics");
            if (!dir.exists()) {
                dir.mkdirs();
            }
            File file = new File(dir, FILE_NAME);
            if (file.exists() && file.length() > MAX_BYTES) {
                File old = new File(dir, FILE_NAME + ".1");
                if (old.exists()) {
                    old.delete();
                }
                file.renameTo(old);
            }
            FileOutputStream out = new FileOutputStream(file, true);
            try {
                out.write(text.getBytes("UTF-8"));
                if (!text.endsWith("\n")) {
                    out.write('\n');
                }
                out.flush();
            } finally {
                out.close();
            }
        } catch (Throwable ignored) {
            // The logcat copy already went out; a failed file
            // append must never disturb the clone.
        } finally {
            sFileLock.unlock();
        }
    }
}
