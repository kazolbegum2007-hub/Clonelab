package top.niunaijun.blackbox.core.system;

import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.env.AppSystemEnv;
import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.core.system.accounts.BAccountManagerService;
import top.niunaijun.blackbox.core.system.am.BActivityManagerService;
import top.niunaijun.blackbox.core.system.am.BJobManagerService;
import top.niunaijun.blackbox.core.system.location.BLocationManagerService;
import top.niunaijun.blackbox.core.system.notification.BNotificationManagerService;
import top.niunaijun.blackbox.core.system.os.BStorageManagerService;
import top.niunaijun.blackbox.core.system.pm.BPackageInstallerService;
import top.niunaijun.blackbox.core.system.pm.BPackageManagerService;
import top.niunaijun.blackbox.core.system.pm.BXposedManagerService;
import top.niunaijun.blackbox.core.system.user.BUserInfo;
import top.niunaijun.blackbox.core.system.user.BUserManagerService;
import top.niunaijun.blackbox.entity.pm.InstallOption;
import top.niunaijun.blackbox.entity.pm.InstallResult;
import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.Slog;

import static top.niunaijun.blackbox.core.env.BEnvironment.EMPTY_JAR;
import static top.niunaijun.blackbox.core.env.BEnvironment.JUNIT_JAR;

/**
 * Created by Milk on 4/22/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class BlackBoxSystem {
    private static BlackBoxSystem sBlackBoxSystem;
    private final List<ISystemService> mServices = new ArrayList<>();
    private final static AtomicBoolean isStartup = new AtomicBoolean(false);

    public static BlackBoxSystem getSystem() {
        if (sBlackBoxSystem == null) {
            synchronized (BlackBoxSystem.class) {
                if (sBlackBoxSystem == null) {
                    sBlackBoxSystem = new BlackBoxSystem();
                }
            }
        }
        return sBlackBoxSystem;
    }

    public void startup() {
        if (isStartup.getAndSet(true))
            return;
        BEnvironment.load();

        mServices.add(BPackageManagerService.get());
        mServices.add(BUserManagerService.get());
        mServices.add(BActivityManagerService.get());
        mServices.add(BJobManagerService.get());
        mServices.add(BStorageManagerService.get());
        mServices.add(BPackageInstallerService.get());
        mServices.add(BXposedManagerService.get());
        mServices.add(BProcessManagerService.get());
        mServices.add(BAccountManagerService.get());
        mServices.add(BLocationManagerService.get());
        mServices.add(BNotificationManagerService.get());

        for (ISystemService service : mServices) {
            service.systemReady();
        }

        // Patch 90: install the pre-install packages (WebView +
        // Trichrome) for every REAL virtual user — getUsers() already
        // filters id >= 0, so the phantom user -1 is never a target.
        // Patch 89 passed BUserHandle.USER_ALL (-1) here: the install
        // then stored installed=true only under the phantom user -1,
        // Mako (user 0) never saw the package, and the USER_ALL lie in
        // BPackageSettings.readUserState made the guard report
        // "installed" forever, so the install was never retried
        // (Diagnostics #25 — getPackageInfo still returned the P53
        // fake). A fresh install with no user yet installs nothing
        // here; that user gets the packages when it is created
        // (BUserManagerService.createUser calls the helper below).
        for (BUserInfo user : BUserManagerService.get().getUsers()) {
            installPreInstallPackagesForUser(user.id);
        }
        // Patch 102: the WebView renderer check in systemReady()
        // ran BEFORE this install — a record that did not exist yet
        // (or was just deleted for a forced re-parse) could not be
        // repaired there. Re-check now that the pre-install
        // packages are in: a fresh parse that still lacks renderer
        // services (parser-level gap) gets synthetic registration
        // in this same startup, and the post-repair state is logged
        // + written to diagnostics/webview-renderer-state.txt.
        // Idempotent and unconditional (not marker-gated).
        BPackageManagerService.get().ensureWebViewRendererServices();
        initJarEnv();
    }

    /**
     * Patch 90: install every pre-install package (WebView + Trichrome,
     * see AppSystemEnv.getPreInstallPackages()) for ONE real virtual
     * user. Shared by startup() above and by
     * BUserManagerService.createUser(), so a user created after startup
     * gets the packages too. Per-package try/catch + Slog on both
     * paths: this path had ZERO logging before, so a silent install
     * failure was indistinguishable from "not installed on host"
     * (Patch 89's failure mode). Names absent from the host are
     * skipped (NameNotFoundException); an already-installed package
     * is skipped via the per-real-user isInstalled guard.
     */
    public static void installPreInstallPackagesForUser(int userId) {
        for (String preInstallPackage : AppSystemEnv.getPreInstallPackages()) {
            try {
                if (BPackageManagerService.get().isInstalled(preInstallPackage, userId)) {
                    continue;
                }
                PackageInfo packageInfo = BlackBoxCore.getPackageManager().getPackageInfo(preInstallPackage, 0);
                InstallResult result = BPackageManagerService.get().installPackageAsUser(
                        packageInfo.applicationInfo.sourceDir, InstallOption.installBySystem(), userId);
                if (result != null && result.success) {
                    Slog.d("BlackBoxSystem", "P90 pre-install ok: " + preInstallPackage + " (user " + userId + ")");
                } else {
                    Slog.e("BlackBoxSystem", "P90 pre-install FAILED: " + preInstallPackage
                            + " (user " + userId + "): " + (result == null ? "null result" : result.msg));
                }
            } catch (PackageManager.NameNotFoundException e) {
                Slog.d("BlackBoxSystem", "P90 pre-install skip (absent on host): " + preInstallPackage);
            } catch (Throwable t) {
                Slog.e("BlackBoxSystem", "P90 pre-install error: " + preInstallPackage + " (user " + userId + ")", t);
            }
        }
    }

    private void initJarEnv() {
        try {
            InputStream junit = BlackBoxCore.getContext().getAssets().open("junit.jar");
            FileUtils.copyFile(junit, JUNIT_JAR);

            InputStream empty = BlackBoxCore.getContext().getAssets().open("empty.jar");
            FileUtils.copyFile(empty, EMPTY_JAR);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}
