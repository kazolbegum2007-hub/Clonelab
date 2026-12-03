package top.niunaijun.blackbox.app;

import android.content.Context;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

import top.niunaijun.blackbox.BlackBoxCore;

/**
 * Live Trace for CloneLab Patch 46 — the continuous, no-dedup
 * diagnostic the user asked for after Diagnostics #21 ruled the
 * host-Meto channel out: with tracing ON, EVERY intercepted call
 * is recorded — repeats included (camera opened twice = two lines)
 * — with its time, user, package, API name, value preview, source
 * (PROFILE / FAKE / REAL / EMPTY / BY_DESIGN / ERROR) and whether
 * the call succeeded or failed.
 *
 * Cross-process design: the host Diagnostics process and the clone
 * processes are separate processes, so a static flag cannot
 * propagate. The ON/OFF state is a flag file,
 * filesDir/diagnostics/live-trace.enabled — the host creates /
 * deletes it, every clone process polls it (cached, at most once
 * per second, so the hot path costs two volatile reads). A clone
 * started BEFORE tracing began picks it up within ~1 s, with no
 * restart; stopping works the same way, mid-run.
 *
 * Recording path: HookAudit.record / recordPine / recordFailedStat
 * forward every event here. The HookAudit first-only dedup is
 * untouched — the audit log keeps its small first-seen form, and
 * the trace file is the complete one. Worker 2's OsStub shared-path
 * lines (OsStub.open-shared.*) arrive via recordPine, so they are
 * traced too — except OsStub's own per-(method, path) first-sight
 * gate, which lives in OsStub.java and still drops repeats of the
 * SAME path before they reach here (see NOT_DONE.md).
 *
 * Volume control: high-frequency APIs are sampled 1/sec per key —
 * sensor APIs (per api string), OsStub.stat (one aggregate key) and
 * OsStub.open-shared (one aggregate key). A sampled call inside the
 * window only bumps a counter; the next written line carries
 * "x&lt;N&gt; calls" for the calls folded into it, with the LAST value.
 * Everything else is recorded on every call.
 *
 * Memory is bounded: the in-memory ring holds the last 2000 lines
 * only; the file rotates at 2 MB like hook-audit.log. Values are
 * previews only (48 chars, newlines stripped) — never tokens, never
 * email content, never file contents, only paths / names / short
 * previews, exactly the policy HookAudit already applies. Error
 * reasons carry only the exception's simple class name, never its
 * message. Fail-open: every entry point catches Throwable and
 * returns silently — trace code can never fail a real hook call.
 */
public final class LiveTrace {

    public static final String FILE_NAME = "live-trace.log";
    public static final String FLAG_NAME = "live-trace.enabled";

    private static final String ROTATED_NAME = FILE_NAME + ".1";
    private static final long MAX_BYTES = 2 * 1024 * 1024L;
    private static final int PREVIEW_MAX = 48;

    /** Last 2000 trace lines, oldest first. */
    private static final int MAX_RING_LINES = 2000;

    /** High-frequency sample window: at most one line per key per second. */
    private static final long SAMPLE_WINDOW_MS = 1000L;

    /** Flag-file poll interval for clone processes (cached isEnabled). */
    private static final long FLAG_POLL_MS = 1000L;

    private static final String HEADER =
            "# LiveTrace — every intercepted call while tracing is ON (no dedup).\n"
            + "# Columns: HH:MM:SS.mmm | user=<id> | pkg=<package> | api=<proxy>.<method> | source=<SOURCE> | ok=OK/FAIL | reason=<short> | value=<preview>\n"
            + "# Sources: PROFILE = profile fake, FAKE = fixed/empty fake, REAL = real phone value, EMPTY = null, BY_DESIGN = passes through, ERROR = hook threw.\n"
            + "# High-frequency APIs (sensors, stat) are sampled 1/sec — \"x<N> calls\" counts the calls folded into that line.";

    private static final ArrayDeque<String> sRing = new ArrayDeque<String>();

    /** Per sample key: last written time + calls suppressed since. */
    private static final class SampleState {
        long lastWriteMs;
        int suppressed;
    }

    private static final ConcurrentHashMap<String, SampleState> sSamples =
            new ConcurrentHashMap<String, SampleState>();

    private static volatile boolean sFlagCached = false;
    private static volatile long sFlagCacheMs = 0L;

    private LiveTrace() {
    }

    // ------------------------------------------------------------------
    // ON/OFF state (flag file — the cross-process channel)
    // ------------------------------------------------------------------

    /** Flag file: filesDir/diagnostics/live-trace.enabled. */
    public static File flagFile(Context ctx) {
        return new File(new File(ctx.getFilesDir(), "diagnostics"), FLAG_NAME);
    }

    /** Trace file: filesDir/diagnostics/live-trace.log. */
    public static File traceFile(Context ctx) {
        return new File(new File(ctx.getFilesDir(), "diagnostics"), FILE_NAME);
    }

    /** Host-side check: read the flag file directly (Diagnostics calls rarely). */
    public static boolean isEnabled(Context ctx) {
        try {
            if (ctx == null) {
                return false;
            }
            return flagFile(ctx).exists();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Clone-side check: cached, re-reads the flag file at most once
     * per second. Called from HookAudit on every watched call, so it
     * must stay cheap when tracing is off (two volatile reads).
     */
    public static boolean isEnabled() {
        try {
            long now = System.currentTimeMillis();
            if (now - sFlagCacheMs < FLAG_POLL_MS) {
                return sFlagCached;
            }
            sFlagCacheMs = now;
            Context ctx = null;
            try {
                ctx = BlackBoxCore.getContext();
            } catch (Throwable ignored) {
                // Fall through to false.
            }
            sFlagCached = ctx != null && flagFile(ctx).exists();
            return sFlagCached;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Host-side toggle, called from Diagnostics. Enabling deletes the
     * previous trace file FIRST and only then creates the flag, so a
     * new session starts clean and a clone can never write a line
     * before the flag exists. Disabling deletes the flag only — the
     * file stays for export. Updates the in-process cache at once.
     * Never throws.
     */
    public static void setEnabled(Context ctx, boolean enabled) {
        try {
            if (ctx == null) {
                return;
            }
            File flag = flagFile(ctx);
            if (enabled) {
                File log = traceFile(ctx);
                if (log.exists()) {
                    log.delete();
                }
                File dir = flag.getParentFile();
                if (dir != null && !dir.exists()) {
                    dir.mkdirs();
                }
                if (!flag.exists()) {
                    FileOutputStream out = new FileOutputStream(flag);
                    try {
                        out.close();
                    } catch (Throwable ignored) {
                        // Flag creation already succeeded.
                    }
                }
                sFlagCached = true;
                sFlagCacheMs = System.currentTimeMillis();
                synchronized (sRing) {
                    sRing.clear();
                }
            } else {
                if (flag.exists()) {
                    flag.delete();
                }
                sFlagCached = false;
                sFlagCacheMs = System.currentTimeMillis();
            }
        } catch (Throwable ignored) {
            // Never throw out of the toggle path.
        }
    }

    // ------------------------------------------------------------------
    // Recording (called from HookAudit only)
    // ------------------------------------------------------------------

    /**
     * Record one intercepted call. No-op when tracing is off. Sampled
     * APIs (sensors, stat) write at most one line per second per key
     * and fold the rest into a counter. Never throws, never blocks
     * the hook call — the hook already returned by the time this runs.
     *
     * @param api    full api id, e.g. "ITelephonyManagerProxy.getImeiForSlot"
     * @param source one of PROFILE / FAKE / REAL / EMPTY / BY_DESIGN / ERROR
     * @param value  short preview of the returned value (may be null)
     * @param ok     false iff the hook call failed
     * @param reason short reason, e.g. "ok" or an exception simple class name
     */
    public static void record(String api, String source, String value, boolean ok, String reason) {
        try {
            if (api == null || source == null) {
                return;
            }
            if (!isEnabled()) {
                return;
            }
            int folded = 0;
            String key = sampleKey(api);
            if (key != null) {
                folded = sampleFold(key);
                if (folded < 0) {
                    return;
                }
            }
            String line = formatLine(api, source, value, ok, reason, folded);
            synchronized (sRing) {
                sRing.addLast(line);
                while (sRing.size() > MAX_RING_LINES) {
                    sRing.pollFirst();
                }
            }
            appendToFile(line);
        } catch (Throwable ignored) {
            // Never throw out of the trace path.
        }
    }

    /** Copy of the ring buffer (oldest first), for in-process readers. */
    public static List<String> snapshot() {
        try {
            synchronized (sRing) {
                return new ArrayList<String>(sRing);
            }
        } catch (Throwable ignored) {
            return new ArrayList<String>();
        }
    }

    // ------------------------------------------------------------------
    // Sampling
    // ------------------------------------------------------------------

    /**
     * Sample key, or null when the api is recorded on every call.
     * Sensor APIs fire at Hz rates (values, listeners); OsStub.stat
     * and OsStub.open-shared can flood with many distinct paths, so
     * they share one aggregate key each — the written line carries
     * the LAST value and the folded count.
     */
    private static String sampleKey(String api) {
        if (api.indexOf("OsStub.stat") >= 0) {
            return "OsStub.stat";
        }
        if (api.indexOf("OsStub.open-shared") >= 0) {
            return "OsStub.open-shared";
        }
        if (api.indexOf("Sensor") >= 0) {
            return api;
        }
        return null;
    }

    /**
     * Returns the number of calls folded into this write (0 = first
     * in the window), or -1 when the call is suppressed (inside the
     * 1/sec window — only the counter moves).
     */
    private static int sampleFold(String key) {
        SampleState state = sSamples.get(key);
        if (state == null) {
            SampleState fresh = new SampleState();
            SampleState existing = sSamples.putIfAbsent(key, fresh);
            state = existing == null ? fresh : existing;
        }
        synchronized (state) {
            long now = System.currentTimeMillis();
            if (now - state.lastWriteMs < SAMPLE_WINDOW_MS) {
                state.suppressed++;
                return -1;
            }
            int folded = state.suppressed;
            state.suppressed = 0;
            state.lastWriteMs = now;
            return folded;
        }
    }

    // ------------------------------------------------------------------
    // Formatting + file write
    // ------------------------------------------------------------------

    private static String formatLine(String api, String source, String value,
                                     boolean ok, String reason, int folded) {
        String userId;
        try {
            userId = String.valueOf(BActivityThread.getUserId());
        } catch (Throwable ignored) {
            userId = "-";
        }
        String pkg;
        try {
            String p = BActivityThread.getAppPackageName();
            pkg = p == null ? "-" : p;
        } catch (Throwable ignored) {
            pkg = "-";
        }
        String time = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date());
        String line = time + " | user=" + userId + " | pkg=" + pkg
                + " | api=" + oneLine(api)
                + " | source=" + oneLine(source)
                + " | ok=" + (ok ? "OK" : "FAIL")
                + " | reason=" + oneLine(reason == null ? "?" : reason)
                + " | value=" + preview(value);
        if (folded > 0) {
            line += " | x" + (folded + 1) + " calls";
        }
        return line;
    }

    /** Truncate to 48 chars, strip newlines so one call is one line. */
    private static String preview(String value) {
        try {
            if (value == null) {
                return "null";
            }
            String s = oneLine(value);
            if (s.length() > PREVIEW_MAX) {
                return s.substring(0, PREVIEW_MAX);
            }
            return s;
        } catch (Throwable ignored) {
            return "?";
        }
    }

    private static String oneLine(String s) {
        if (s == null) {
            return "?";
        }
        return s.replace('\n', ' ').replace('\r', ' ');
    }

    private static void appendToFile(String line) {
        Context ctx = null;
        try {
            ctx = BlackBoxCore.getContext();
        } catch (Throwable ignored) {
            return;
        }
        if (ctx == null) {
            return;
        }
        try {
            File dir = new File(ctx.getFilesDir(), "diagnostics");
            if (!dir.exists()) {
                dir.mkdirs();
            }
            File file = traceFile(ctx);
            boolean isNew = !file.exists();
            if (file.exists() && file.length() > MAX_BYTES) {
                File old = new File(dir, ROTATED_NAME);
                if (old.exists()) {
                    old.delete();
                }
                file.renameTo(old);
                isNew = true;
            }
            BufferedWriter writer = null;
            try {
                writer = new BufferedWriter(new FileWriter(file, true));
                if (isNew) {
                    writer.write(HEADER);
                    writer.newLine();
                }
                writer.write(line);
                writer.newLine();
            } finally {
                if (writer != null) {
                    try {
                        writer.close();
                    } catch (Throwable ignored) {
                        // Skip silently.
                    }
                }
            }
        } catch (Throwable ignored) {
            // Any file failure → skip silently.
        }
    }
}
