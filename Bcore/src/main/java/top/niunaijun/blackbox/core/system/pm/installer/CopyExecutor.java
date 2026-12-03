package top.niunaijun.blackbox.core.system.pm.installer;


import java.io.File;
import java.io.IOException;

import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.core.system.pm.BPackageSettings;
import top.niunaijun.blackbox.entity.pm.InstallOption;
import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.NativeUtils;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Created by Milk on 4/24/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 * 拷贝文件相关
 */
public class CopyExecutor implements Executor {

    @Override
    public int exec(BPackageSettings ps, InstallOption option, int userId) {
        try {
            if (!option.isFlag(InstallOption.FLAG_SYSTEM)) {
                NativeUtils.copyNativeLib(new File(ps.pkg.baseCodePath), BEnvironment.getAppLibDir(ps.pkg.packageName));
            } else {
                // Patch 42 (MMKV torn-.so fix): a host-installed app
                // used to skip the copy entirely and rely on the
                // lazy async extraction in PackageManagerCompat —
                // the app could launch 1.2s after install while the
                // copy was still in flight (Diagnostics #20: first
                // launch crashed in MMKV.loadLibrary, relaunch 4s
                // later succeeded). Extract SYNCHRONOUSLY here, while
                // install still runs: ps.pkg.baseCodePath is the host
                // APK path for FLAG_SYSTEM installs (set in
                // BPackageManagerService.installPackageAsUserLocked).
                // Fail-open: a copy failure must NOT fail the install
                // — the async extraction + the launch gate in
                // BActivityThread retry it (no marker is written, so
                // the next query re-schedules).
                try {
                    java.io.File libDir = BEnvironment.getAppLibDir(ps.pkg.packageName);
                    NativeUtils.copyNativeLib(new File(ps.pkg.baseCodePath), libDir);
                    String bad = NativeUtils.verifyNativeLibs(new File(ps.pkg.baseCodePath), libDir);
                    if (bad != null) {
                        throw new java.io.IOException("post-copy verify failed: " + bad);
                    }
                    top.niunaijun.blackbox.core.system.pm.PackageManagerCompat
                            .markNativeLibsExtracted(libDir, ps.pkg.baseCodePath);
                } catch (Exception e) {
                    Slog.e("CopyExecutor", "sync native lib extract failed for "
                            + ps.pkg.packageName + " (async extraction will retry)", e);
                    try {
                        HookAudit.recordPine("NativeLib.extract", "ERROR",
                                ps.pkg.packageName + " sync install copy failed: " + e.getMessage());
                    } catch (Throwable ignored) {
                    }
                    top.niunaijun.blackbox.core.system.pm.PackageManagerCompat
                            .dropScheduledExtract(ps.pkg.packageName);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
            return -1;
        }
        if (option.isFlag(InstallOption.FLAG_STORAGE)) {
            // 外部安装
            File origFile = new File(ps.pkg.baseCodePath);
            File newFile = BEnvironment.getBaseApkDir(ps.pkg.packageName);
            try {
                if (option.isFlag(InstallOption.FLAG_URI_FILE)) {
                    boolean b = FileUtils.renameTo(origFile, newFile);
                    if (!b) {
                        FileUtils.copyFile(origFile, newFile);
                    }
                } else {
                    FileUtils.copyFile(origFile, newFile);
                }
                // update baseCodePath
                ps.pkg.baseCodePath = newFile.getAbsolutePath();
            } catch (IOException e) {
                e.printStackTrace();
                return -1;
            }
        } else if (option.isFlag(InstallOption.FLAG_SYSTEM)) {
            // 系统安装
        }
        return 0;
    }
}
