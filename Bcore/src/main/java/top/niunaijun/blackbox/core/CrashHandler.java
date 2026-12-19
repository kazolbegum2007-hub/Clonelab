package top.niunaijun.blackbox.core;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import android.content.Context;
import android.os.Process;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.utils.NativeUtils;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Created by Milk on 4/30/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 *
 * Patch 42 (MMKV torn-.so diagnostic): when a clone dies with an
 * UnsatisfiedLinkError naming a .so under the container lib dir,
 * ALSO log that file's actual size vs the APK entry's stored size
 * and its ELF section-header fields (e_shoff / e_shentsize /
 * e_shnum) — a truncated copy shows up here as "TRUNCATED
 * shdr-end &gt; size", which is exactly what the linker means by
 * "invalid shdr offset/size" (Diagnostics #20: libmmkv.so
 * 587416/1856). The crash itself is NOT caught or retried — the
 * prevention (atomic write + sync extraction + launch gate) is the
 * fix; this only proves whether it worked. Never throws.
 */
public class CrashHandler implements Thread.UncaughtExceptionHandler {
    private Thread.UncaughtExceptionHandler mDefaultHandler;

    // Patch 114 (item 5): install-once. handleBindApplication is
    // synchronized and isInit()-guarded, so create() normally runs
    // once per clone process; this guard keeps a hypothetical
    // second call from chaining a CrashHandler to itself and
    // double-writing every crash record.
    private static volatile boolean sInstalled;

    public static void create() {
        synchronized (CrashHandler.class) {
            if (sInstalled) {
                return;
            }
            sInstalled = true;
        }
        new CrashHandler();
    }

    public CrashHandler() {
        mDefaultHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(this);
    }

    @Override
    public void uncaughtException(Thread t, Throwable e) {
        // Patch 114 (item 5): record first, then ALWAYS chain —
        // try/finally so neither the file write nor the
        // registered exception handler can swallow the crash or
        // suppress the previous (system / App recorder) handler.
        // The old code also dereferenced mDefaultHandler
        // unguarded: a null previous handler would have thrown
        // inside the crash path and replaced the real crash.
        try {
            try {
                logUnsatisfiedLinkError(e);
            } catch (Throwable ignored) {
            }
            try {
                writeCrashToFile(t, e);
            } catch (Throwable ignored) {
            }
            try {
                if (BlackBoxCore.get().getExceptionHandler() != null) {
                    BlackBoxCore.get().getExceptionHandler().uncaughtException(t, e);
                }
            } catch (Throwable ignored) {
                // A throwing exception handler must not stop the
                // chain to the previous handler below.
            }
        } finally {
            if (mDefaultHandler != null) {
                mDefaultHandler.uncaughtException(t, e);
            } else {
                // No previous handler: never swallow. End the
                // process the way the default handler would have.
                try {
                    e.printStackTrace();
                } catch (Throwable ignored) {
                }
                Process.killProcess(Process.myPid());
                System.exit(10);
            }
        }
    }

    /**
     * Patch 114 (item 5): append the crash (time, pid, thread,
     * full stack) to filesDir/diagnostics/crash-recorder.log —
     * the same diagnostics dir AppLogger/LogcatTee use, so the
     * record sits beside the diary. Open/write/close per crash
     * (crashes are rare; the close flushes, so the record
     * survives the process death that immediately follows).
     * Bounded: past 512 KB the file is truncated to this crash
     * only, so a crash loop cannot fill storage. Never throws
     * out (caller also guards); a failed write loses only this
     * record, never the chain.
     */
    private static void writeCrashToFile(Thread t, Throwable e) {
        FileOutputStream out = null;
        try {
            Context context = BlackBoxCore.getContext();
            if (context == null) {
                return;
            }
            File dir = new File(context.getFilesDir(), "diagnostics");
            if (!dir.exists()) {
                dir.mkdirs();
            }
            File file = new File(dir, "crash-recorder.log");
            boolean append = !(file.exists() && file.length() > 512 * 1024L);
            StringWriter stack = new StringWriter();
            e.printStackTrace(new PrintWriter(stack));
            String time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
                    .format(new Date());
            String record = "[" + time + "] [pid=" + Process.myPid() + "] [thread="
                    + (t == null ? "?" : t.getName()) + "] UNCAUGHT\n"
                    + stack.toString() + "\n";
            out = new FileOutputStream(file, append);
            out.write(record.getBytes("UTF-8"));
            out.flush();
        } catch (Throwable ignored) {
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static void logUnsatisfiedLinkError(Throwable e) {
        Throwable linkError = null;
        Throwable current = e;
        while (current != null) {
            if (current instanceof UnsatisfiedLinkError) {
                linkError = current;
                break;
            }
            current = current.getCause();
        }
        if (linkError == null) {
            return;
        }
        String soPath = NativeUtils.extractSoPath(linkError.getMessage());
        if (soPath == null) {
            return;
        }
        File soFile = new File(soPath);
        String libName = soFile.getName();
        StringBuilder detail = new StringBuilder();
        detail.append(soPath).append(" elf=[")
                .append(NativeUtils.describeSoFile(soFile)).append("]");
        // Best-effort expected values: the container path is
        // .../data/app/<pkg>/lib/<name>.so — read the host APK's
        // entry for that package. Any failure just omits the part.
        try {
            String[] parts = soPath.split("/");
            for (int i = 0; i + 2 < parts.length; i++) {
                if ("app".equals(parts[i]) && "lib".equals(parts[i + 2])) {
                    String pkg = parts[i + 1];
                    String sourceDir = BlackBoxCore.getPackageManager()
                            .getApplicationInfo(pkg, 0).sourceDir;
                    if (sourceDir != null) {
                        String expected = NativeUtils.expectedSoInfo(new File(sourceDir), libName);
                        if (expected != null) {
                            detail.append(" apk=").append(sourceDir)
                                    .append(" ").append(expected);
                        }
                    }
                    break;
                }
            }
        } catch (Throwable ignored) {
        }
        Slog.e("CrashHandler", "NativeLib.crash " + detail.toString());
        try {
            HookAudit.recordPine("NativeLib.crash." + libName, "ERROR", detail.toString());
        } catch (Throwable ignored) {
        }
    }
}
