package top.niunaijun.blackbox.core.system.pm.installer;

import java.io.File;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.core.system.pm.BPackageSettings;
import top.niunaijun.blackbox.entity.pm.InstallOption;
import top.niunaijun.blackbox.hotfix.HotfixManager;
import top.niunaijun.blackbox.utils.FileUtils;

/**
 * Created by Milk on 4/24/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 * 创建用户相关
 */
public class RemoveUserExecutor implements Executor {

    @Override
    public int exec(BPackageSettings ps, InstallOption option, int userId) {
        String packageName = ps.pkg.packageName;
        // delete user dir
        FileUtils.deleteDir(BEnvironment.getDataDir(packageName, userId));
        FileUtils.deleteDir(BEnvironment.getDeDataDir(packageName, userId));
        FileUtils.deleteDir(BEnvironment.getExternalDataDir(packageName, userId));
        // Patch 162: legacy host-dir WebView folders for this
        // clone (old Cookies must not resurrect after delete
        // + re-clone). Covers clone delete, user delete
        // (uninstallPackageAsUser per package) and clear-data.
        try {
            File hostDataDir = BlackBoxCore.getContext()
                    .getFilesDir().getParentFile();
            FileUtils.deleteLegacyHostWebViewDirs(
                    hostDataDir, userId, packageName);
        } catch (Throwable ignored) {
        }
        HotfixManager.clearPatch(packageName, userId);
        return 0;
    }
}
