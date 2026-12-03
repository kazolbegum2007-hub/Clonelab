package top.niunaijun.blackbox.core;

import java.io.File;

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

    public static void create() {
        new CrashHandler();
    }

    public CrashHandler() {
        mDefaultHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(this);
    }

    @Override
    public void uncaughtException(Thread t, Throwable e) {
        try {
            logUnsatisfiedLinkError(e);
        } catch (Throwable ignored) {
        }
        if (BlackBoxCore.get().getExceptionHandler() != null) {
            BlackBoxCore.get().getExceptionHandler().uncaughtException(t, e);
        }
        mDefaultHandler.uncaughtException(t, e);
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
