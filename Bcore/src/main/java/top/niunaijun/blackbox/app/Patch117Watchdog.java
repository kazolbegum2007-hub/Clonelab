package top.niunaijun.blackbox.app;

import android.content.Context;
import android.os.Debug;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;

import top.niunaijun.blackbox.BlackBoxCore;

/**
 * Patch 117: ANR watchdog + cold-start stage marks + low-frequency
 * session sampler, for the clone (guest) process.
 *
 * Why: Patch 116 sessions on the vivo Y17s still froze 6.5-7.5 s on
 * the main thread and cold display took 39-52 s, but no log captured
 * WHERE the main thread was stuck. This class answers that next time:
 *
 * - A heartbeat runnable on the main looper stamps a volatile clock
 *   once per second (one trivial postDelayed chain; if the main
 *   thread blocks, exactly one heartbeat stays queued, never a pile).
 * - One daemon thread (below-normal priority) checks the heartbeat
 *   age every 500 ms. At ~2 s and again at ~4 s of stall it dumps
 *   the main thread stack. Same stack twice = blocked (lock / IO /
 *   binder wait); changing stack = CPU-busy. A recovery line records
 *   the total stall length when the heartbeat resumes.
 * - Dumps go DIRECTLY to filesDir/diagnostics/patch117-anr.log
 *   (append, 512 KB rotation to .1) and to logcat at ERROR with the
 *   "Patch117 ANR-WATCHDOG" marker. Direct file write is deliberate:
 *   Patch 117 also pauses the logcat tee during clone foreground
 *   even with Diagnostics ON, so the diary alone would lose the
 *   stack; this file does not depend on the tee. The Diagnostics
 *   export carries it as its own section.
 * - mark(stage) records cold-start stage timestamps (initProcess,
 *   bind, hooks installed, providers, Application.onCreate done,
 *   launch swap, renderer service) with elapsed + delta-from-first,
 *   so the next cold log shows which stage ate the 39-52 s.
 * - Every 60 s the daemon thread samples own-process PSS, Java heap,
 *   thread count and /proc/self/stat CPU ticks into the same file
 *   (file only, never logcat). Own process only; no other process
 *   is inspected.
 *
 * Gating: the app module mirrors the Settings Diagnostics toggle
 * into filesDir/diagnostics/patch117.enabled ("1"/"0") on main
 * process start and on every toggle change; this class re-reads it
 * at most every 10 s on the watchdog thread. Absent file = ON
 * (fail-open capture: a clone launched before the main process ever
 * synced must still record its first freeze; the sync writes "0"
 * explicitly when Diagnostics is OFF, so OFF is honoured from the
 * first main-process start after this patch). Turning Diagnostics
 * ON mid-session arms the watchdog within ~10 s; OFF disarms dumps,
 * marks and sampling (the 1 s heartbeat stamp keeps running so
 * re-arming is instant and stall age stays truthful).
 *
 * Cost: 1 heartbeat/sec on main (a volatile write + repost), 2 age
 * checks/sec on a daemon thread, one small flag-file read per 10 s,
 * one sampler line per 60 s. No polling of other processes, no
 * hooks, no identity values touched. Everything is wrapped in
 * try/catch(Throwable): instrumentation must never break the clone,
 * a call, video, or the Task page.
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
    private static final long SAMPLE_MS = 60_000L;
    private static final long FLAG_POLL_MS = 10_000L;
    private static final int MAX_FRAMES_FILE = 80;
    private static final int MAX_FRAMES_LOG = 40;

    private static final Object sFileLock = new Object();
    private static volatile boolean sStarted = false;
    private static volatile boolean sEnabled = true;
    private static volatile long sFlagReadMs = 0L;
    private static volatile long sLastBeatMs = 0L;
    private static volatile long sFirstMarkMs = 0L;
    private static volatile String sPkg = "?";
    private static volatile String sProcess = "?";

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
                if (sStarted) {
                    return;
                }
                sStarted = true;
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
            t.start();
            mark("watchdog-start");
        } catch (Throwable ignored) {
            // Fail-open: no watchdog is better than a broken clone.
        }
    }

    /**
     * Cold-start stage timestamp. Few calls per launch, each one
     * small append + one logcat line, only while enabled. Never throws.
     */
    public static void mark(String stage) {
        try {
            if (!sEnabled) {
                return;
            }
            long now = SystemClock.elapsedRealtime();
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
            appendLine(line);
        } catch (Throwable ignored) {
            // Never throw out of instrumentation.
        }
    }

    private static void loop() {
        boolean dumped1 = false;
        boolean dumped2 = false;
        long stallStartBeatMs = 0L;
        long lastSampleMs = SystemClock.elapsedRealtime();
        long lastCpuTicks = cpuTicks();
        while (true) {
            try {
                Thread.sleep(CHECK_MS);
                long now = SystemClock.elapsedRealtime();
                if (now - sFlagReadMs >= FLAG_POLL_MS) {
                    sFlagReadMs = now;
                    sEnabled = readFlag();
                }
                long age = now - sLastBeatMs;
                if (age >= DUMP1_MS) {
                    if (stallStartBeatMs == 0L) {
                        stallStartBeatMs = sLastBeatMs;
                    }
                    if (sEnabled && !dumped1) {
                        dumped1 = true;
                        dumpMainStack("2s", age);
                    }
                    if (sEnabled && !dumped2 && age >= DUMP2_MS) {
                        dumped2 = true;
                        dumpMainStack("4s", age);
                    }
                } else {
                    if (stallStartBeatMs != 0L && (dumped1 || dumped2)) {
                        String line = "Patch117 ANR-WATCHDOG recovered"
                                + " pid=" + Process.myPid()
                                + " pkg=" + sPkg + " process=" + sProcess
                                + " stallMs=" + (sLastBeatMs - stallStartBeatMs)
                                + " wallMs=" + System.currentTimeMillis();
                        Log.e(TAG, line);
                        appendLine(line);
                    }
                    dumped1 = false;
                    dumped2 = false;
                    stallStartBeatMs = 0L;
                }
                if (sEnabled && now - lastSampleMs >= SAMPLE_MS) {
                    long ticks = cpuTicks();
                    long tickDelta = (ticks >= 0 && lastCpuTicks >= 0)
                            ? ticks - lastCpuTicks : -1L;
                    lastCpuTicks = ticks;
                    lastSampleMs = now;
                    appendLine(sampleLine("SAMPLE", tickDelta));
                }
            } catch (Throwable ignored) {
                // The watchdog must outlive its own failures; the
                // next 500 ms tick retries. InterruptedException
                // lands here too and simply shortens one sleep.
            }
        }
    }

    private static void dumpMainStack(String stage, long ageMs) {
        try {
            Thread main = Looper.getMainLooper().getThread();
            StackTraceElement[] frames = main.getStackTrace();
            StringBuilder sb = new StringBuilder();
            sb.append("Patch117 ANR-WATCHDOG stage=").append(stage)
                    .append(" stallAgeMs=").append(ageMs)
                    .append(" pid=").append(Process.myPid())
                    .append(" pkg=").append(sPkg)
                    .append(" process=").append(sProcess)
                    .append(" mainState=").append(main.getState())
                    .append(" wallMs=").append(System.currentTimeMillis())
                    .append('\n');
            sb.append(sampleLine("STALL-SAMPLE", -1L)).append('\n');
            int n = Math.min(frames.length, MAX_FRAMES_FILE);
            for (int i = 0; i < n; i++) {
                sb.append("    at ").append(frames[i]).append('\n');
            }
            if (frames.length > n) {
                sb.append("    ... ").append(frames.length - n)
                        .append(" more frames\n");
            }
            String block = sb.toString();
            appendLine(block);
            // Logcat copy (mylog / tee when running), frame-capped
            // so one dump cannot flood logd.
            StringBuilder logSb = new StringBuilder();
            String[] lines = block.split("\n");
            int logN = Math.min(lines.length, MAX_FRAMES_LOG + 2);
            for (int i = 0; i < logN; i++) {
                if (i > 0) {
                    logSb.append('\n');
                }
                logSb.append(lines[i]);
            }
            Log.e(TAG, logSb.toString());
        } catch (Throwable ignored) {
            // Fail-open.
        }
    }

    private static String sampleLine(String kind, long cpuTickDelta) {
        long pssKb = -1L;
        try {
            pssKb = Debug.getPss();
        } catch (Throwable ignored) {
            // Keep -1: unknown, never a guessed number.
        }
        Runtime rt = Runtime.getRuntime();
        long heapUsedKb = (rt.totalMemory() - rt.freeMemory()) / 1024L;
        long heapMaxKb = rt.maxMemory() / 1024L;
        return "Patch117 " + kind
                + " pid=" + Process.myPid()
                + " pkg=" + sPkg + " process=" + sProcess
                + " pssKb=" + pssKb
                + " heapUsedKb=" + heapUsedKb
                + " heapMaxKb=" + heapMaxKb
                + " threads=" + Thread.activeCount()
                + " cpuTicksDelta60s=" + cpuTickDelta
                + " wallMs=" + System.currentTimeMillis();
    }

    /** utime+stime from /proc/self/stat, or -1. Own process only. */
    private static long cpuTicks() {
        BufferedReader br = null;
        try {
            br = new BufferedReader(new FileReader("/proc/self/stat"));
            String line = br.readLine();
            if (line == null) {
                return -1L;
            }
            int close = line.lastIndexOf(')');
            if (close < 0 || close + 2 >= line.length()) {
                return -1L;
            }
            // Fields after comm: state is field 3, so utime (14)
            // and stime (15) are indexes 11 and 12 of the remainder.
            String[] f = line.substring(close + 2).split(" ");
            if (f.length <= 12) {
                return -1L;
            }
            return Long.parseLong(f[11]) + Long.parseLong(f[12]);
        } catch (Throwable ignored) {
            return -1L;
        } finally {
            if (br != null) {
                try {
                    br.close();
                } catch (Throwable ignored) {
                    // Nothing to do.
                }
            }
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

    /** One append per block; rotation at 512 KB. Never throws. */
    private static void appendLine(String text) {
        synchronized (sFileLock) {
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
            }
        }
    }
}
