package top.niunaijun.blackbox.core.system.pm.installer;

import java.io.File;

import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.core.system.pm.BPackageSettings;
import top.niunaijun.blackbox.core.system.pm.PackageManagerCompat;
import top.niunaijun.blackbox.entity.pm.InstallOption;
import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.NativeUtils;

/**
 * Created by Milk on 4/24/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 * 创建包相关的信息
 *
 * Patch 42 (MMKV torn-.so fix — wipe race): the lib dir is SHARED
 * by all users of a package (BEnvironment.getAppLibDir() =
 * blackbox/data/app/&lt;pkg&gt;/lib, not per-user), but this executor
 * used to delete the whole app dir — lib/ + marker — at EVERY
 * install start. Installing user 2 therefore wiped user 1's good
 * libs, and if the async extraction had already run, the marker
 * was gone while the sExtractScheduled key stayed, so the libs
 * were never re-extracted. Now, when the marker's sourceDir is
 * unchanged AND every .so verifies against the APK, the lib dir
 * is set aside and restored instead of wiped; otherwise it is
 * wiped and the pending-extraction keys are dropped so the next
 * query re-schedules.
 */
public class CreatePackageExecutor implements Executor {

    @Override
    public int exec(BPackageSettings ps, InstallOption option, int userId) {
        File appDir = BEnvironment.getAppDir(ps.pkg.packageName);
        File libDir = BEnvironment.getAppLibDir(ps.pkg.packageName);
        File preservedLibDir = null;
        boolean preserveLibs = false;
        try {
            // Preserve only when the marker says this exact APK was
            // already extracted AND every .so verifies (size + CRC).
            // A pre-P42 torn file fails verification, so it is wiped
            // and re-extracted instead of preserved.
            String markedSource = PackageManagerCompat.readExtractedSourceDir(libDir);
            if (markedSource != null && markedSource.equals(ps.pkg.baseCodePath)
                    && libDir.isDirectory()) {
                String bad = NativeUtils.verifyNativeLibs(new File(ps.pkg.baseCodePath), libDir);
                preserveLibs = (bad == null);
            }
        } catch (Throwable ignored) {
            preserveLibs = false;
        }
        if (preserveLibs) {
            // Move the lib dir out of the way (same parent, so the
            // rename is cheap), wipe + recreate the app dir, move it
            // back. The marker moves with it, so no re-extraction.
            preservedLibDir = new File(appDir.getParentFile(),
                    ps.pkg.packageName + ".lib-preserved");
            try {
                if (preservedLibDir.exists()) {
                    FileUtils.deleteDir(preservedLibDir);
                }
                if (!libDir.renameTo(preservedLibDir)) {
                    preservedLibDir = null;
                }
            } catch (Throwable ignored) {
                preservedLibDir = null;
            }
        }
        if (preservedLibDir == null) {
            // Wipe path: drop the pending-extraction keys too, or the
            // wiped libs would never be re-extracted (key stays in
            // sExtractScheduled, marker is gone).
            PackageManagerCompat.dropScheduledExtract(ps.pkg.packageName);
        }

        FileUtils.deleteDir(appDir);

        // create app dir
        FileUtils.mkdirs(appDir);
        FileUtils.mkdirs(libDir);
        if (preservedLibDir != null) {
            // Restore the verified libs; the fresh empty lib dir made
            // above is removed first so the rename lands.
            FileUtils.deleteDir(libDir);
            if (!preservedLibDir.renameTo(libDir)) {
                // Restore failed: wipe the keys so extraction retries
                // instead of trusting a half-restored lib dir.
                PackageManagerCompat.dropScheduledExtract(ps.pkg.packageName);
                FileUtils.mkdirs(libDir);
            }
        }
        return 0;
    }
}
