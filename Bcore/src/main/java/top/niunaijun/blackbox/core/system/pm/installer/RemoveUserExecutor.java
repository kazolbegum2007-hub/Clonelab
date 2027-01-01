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
        // Patch225: never delete virtual or legacy WebView
        // data under a still-registered clone process
        // (callers kill first; if a record survives, abort
        // the whole removal rather than delete the virtual
        // tree and keep a legacy tree the next start would
        // merge back as a resurrected login).
        try {
            if (top.niunaijun.blackbox.core.system
                    .BProcessManagerService.get()
                    .isCloneRunning225(packageName, userId)) {
                top.niunaijun.blackbox.app.HookAudit.recordPine(
                        "Patch225.RemovalSkippedRunning",
                        "BY_DESIGN", "processes>0");
                // Patch226: abort must report failure, not
                // success (callers check != 0); returning 0
                // lied "cleared" over undeleted data.
                return -1;
            }
        } catch (Throwable ignored) {
        }
        // delete user dir
        FileUtils.deleteDir(BEnvironment.getDataDir(packageName, userId));
        FileUtils.deleteDir(BEnvironment.getDeDataDir(packageName, userId));
        FileUtils.deleteDir(BEnvironment.getExternalDataDir(packageName, userId));
        // Patch 162/225: legacy host-dir WebView folders for
        // this clone (old Cookies must not resurrect after
        // delete + re-clone). Covers clone delete, user
        // delete (uninstallPackageAsUser per package) and
        // clear-data; callers kill the clone first.
        // Patch225: delete WITHOUT merging (the shared
        // Patch223 entry point migrated the cleared login
        // back into the fresh virtual dir), and only when
        // no process of this clone is still registered.
        try {
            if (top.niunaijun.blackbox.core.system
                    .BProcessManagerService.get()
                    .isCloneRunning225(packageName, userId)) {
                top.niunaijun.blackbox.app.HookAudit.recordPine(
                        "Patch225.LegacyRemovalSkippedRunning",
                        "BY_DESIGN", "processes>0");
            } else {
                File hostDataDir = BlackBoxCore.getContext()
                        .getFilesDir().getParentFile();
                FileUtils
                        .deleteLegacyHostWebViewDirsForRemoval225(
                                hostDataDir, userId, packageName);
            }
        } catch (Throwable ignored) {
        }
        // Patch 163 step 6: shared external folders and
        // prefixed Keystore aliases must not survive
        // delete/clear (previous-profile resurrection).
        try {
            // Only when no other virtual user has this
            // package and the real app is not installed:
            // shared folder is package-scoped, deleting it
            // otherwise destroys real/other-user data.
            boolean sharedSafe = true;
            try {
                for (top.niunaijun.blackbox.core.system.user.BUserInfo u
                        : top.niunaijun.blackbox.core.system.user
                                .BUserManagerService.get()
                                .getUsers()) {
                    if (u.id != userId
                            && top.niunaijun.blackbox.core.system
                                    .pm.BPackageManagerService
                                    .get().isInstalled(
                                            packageName, u.id)) {
                        sharedSafe = false;
                    }
                }
            } catch (Throwable e) {
                sharedSafe = false;
            }
            try {
                BlackBoxCore.getContext().getPackageManager()
                        .getPackageInfo(packageName, 0);
                sharedSafe = false; // real app installed
            } catch (Throwable notInstalled) {
            }
            java.io.File ext = sharedSafe ? android.os.Environment
                    .getExternalStorageDirectory() : null;
            if (ext != null) {
                FileUtils.deleteDir(new java.io.File(ext,
                        "Android/data/" + packageName));
                FileUtils.deleteDir(new java.io.File(ext,
                        "Android/media/" + packageName));
                FileUtils.deleteDir(new java.io.File(ext,
                        "Android/obb/" + packageName));
            }
        } catch (Throwable ignored) {
        }
        try {
            java.security.KeyStore ks =
                    java.security.KeyStore.getInstance(
                            "AndroidKeyStore");
            ks.load(null);
            String prefix = "cl136:u" + userId + ":"
                    + packageName + ":";
            java.util.List<String> doomed =
                    new java.util.ArrayList<String>();
            java.util.Enumeration<String> aliases = ks.aliases();
            while (aliases.hasMoreElements()) {
                String alias = aliases.nextElement();
                if (alias != null && alias.startsWith(prefix)) {
                    doomed.add(alias);
                }
            }
            for (String alias : doomed) {
                try {
                    ks.deleteEntry(alias);
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        HotfixManager.clearPatch(packageName, userId);
        // Patch164 step6: verify deletion, retry once,
        // log loudly if previous data survives.
        try {
            java.io.File[] dirs = {
                    BEnvironment.getDataDir(packageName, userId),
                    BEnvironment.getDeDataDir(packageName, userId),
                    BEnvironment.getExternalDataDir(packageName, userId)};
            for (java.io.File d : dirs) {
                if (d != null && d.exists()) {
                    FileUtils.deleteDir(d);
                }
                if (d != null && d.exists()) {
                    android.util.Log.e("RemoveUserExecutor",
                            "delete verify FAILED " + d);
                }
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }
}
