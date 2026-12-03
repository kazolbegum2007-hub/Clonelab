package com.clonelab.app.data.profile

import android.content.Context
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.app.HookAudit
import top.niunaijun.blackbox.core.env.BEnvironment
import top.niunaijun.blackbox.fake.frameworks.BXposedManager
import com.clonelab.app.util.AppLogger

/**
 * Patch 39: installs the bundled C Lab (xCam v1.2) Xposed module
 * from the APK assets and enables it, so the user never has to
 * find and import the module APK by hand.
 *
 * What is bundled: `app/src/main/assets/clab/xCam-v1.2.apk` —
 * the upstream xCam v1.2 release APK, byte-for-byte
 * (SHA-256 22cd5a0cbe043d625e663d40b3d993a09f415e932e0a52117cf11783b8a07ec2,
 * 4,373,651 bytes). xCam is GPL-3.0; its licence copy ships next
 * to the APK as `clab/LICENSE-xCam-GPL-3.0.txt`. xCam CANNOT be
 * built inside CloneLab (it needs Kotlin 1.5+ / Gradle 9.5 / AGP
 * 9.3.1 / JDK 17; CloneLab is Kotlin 1.4.31 / AGP 4.0.1 / JDK 11)
 * — that is why it is bundled as a prebuilt APK, not vendored
 * source. The bundled APK runs with xCam's own defaults; per-user
 * media/settings via the fork adapter is separate follow-up work
 * (NOT_DONE.md, Patch 39).
 *
 * How install works (read from Bcore, not guessed):
 * - A module is installed ONCE, globally, under the pseudo-user
 *   BUserHandle.USER_XPOSED (-4) via BlackBoxCore.installXPModule
 *   (File) — installPackageAsUser(path, installByStorage()
 *   .makeXposed(), USER_XPOSED). It is NOT installed per virtual
 *   user: BPackageManagerService refuses FLAG_XPOSED for any other
 *   userId ("Please install the XP module in XP module
 *   management"), and a module installed as a normal clone app
 *   would never appear in getInstalledModules().
 * - getInstalledModules() needs NO separate registration: it
 *   re-scans the apps installed under USER_XPOSED on every call
 *   and parses each one with XposedParserCompat (xCam v1.2 has
 *   META-INF/xposed/java_init.list, so it parses as a module).
 *   Per-user / per-clone control is scope, not install:
 *   XposedConfig.scopeState + moduleState, checked in
 *   BActivityThread.loadXposed before the module class loads.
 * - setModuleEnable kills ALL clone processes; setModuleScope
 *   kills only that clone's process (BXposedManagerService) —
 *   a running clone never re-runs loadXposed, so the kill IS the
 *   restart that makes the new state take effect.
 *
 * Fail-open throughout: every public function catches Throwable
 * and reports (false, message) through the callback — a missing
 * asset or a failed install never throws into the UI, never
 * crashes. Callbacks run on a background thread; callers must
 * post to the UI thread (runOnUiThread) before touching views.
 *
 * Patch 40: DUAL INSTALL. The module alone is not openable — the
 * user taps "Open" and lands on an empty Xposed module screen.
 * The bundled APK does have a launcher activity
 * (com.hazbu.xcam.ui.MainActivity, MAIN/LAUNCHER, read from the
 * APK manifest), so when C Lab is enabled it is now installed
 * BOTH ways: (a) as the module under USER_XPOSED (the P39 path,
 * unchanged — the hooks), AND (b) as a regular launchable app in
 * the virtual user via BlackBoxCore.installPackageAsUser(File,
 * userId), the same path ordinary cloned apps use, so it appears
 * in that user's app list and opens to pick video/photo.
 * ORDER IS THE DESIGN (read from Bcore, not guessed):
 * BPackageManagerService keeps ONE BPackageSettings per package
 * name (mPackages, keyed by packageName), and
 * Settings.getPackageLPw builds fresh settings with the NEW
 * install's InstallOption on every install, reusing only the
 * appId and the per-user state map; installPackageAsUserLocked
 * then saves it and scanPackage reloads it — so the LAST install
 * wins the single global installOption. App install FIRST,
 * module install LAST: the persisted installOption ends up
 * FLAG_XPOSED, which the module role needs
 * (BPackageSettings.readUserState's module-visibility branch,
 * uninstallPackage's FLAG_XPOSED branch), while the app role
 * only needs its userState[userId].installed entry, which
 * survives in the shared map either way. The reversed order
 * would persist a plain installOption and silently strip the
 * module flag. Known side effects of module-last (NOT_DONE.md):
 * with FLAG_XPOSED + module enabled, readUserState reports the
 * app installed for EVERY user, so xCam shows in all users'
 * app lists; and uninstallPackageAsUser refuses a normal-user
 * uninstall of a FLAG_XPOSED package, so removing the xCam app
 * from one clone needs a global module uninstall.
 * LOGGING: install/load events use the existing paths only —
 * AppLogger ("CLAB" diary lines, exported in Diagnostics) and
 * HookAudit.recordPine ("CLab.install.module" /
 * "CLab.install.app"). Module LOAD per clone was already logged
 * by BActivityThread.loadXposed (HookHealth.recordModule), so it
 * is not duplicated here. What CANNOT be logged: media
 * selection / faking events inside xCam's own UI happen inside
 * the xCam app process — CloneLab cannot see them without the
 * per-user media/settings fork adapter (refreshSettings, NOT in
 * P39; CLabSettingsWriter's remote-prefs path is not read by
 * this APK), so no such lines are faked here.
 */
object CLabInstaller {

    /** Must match XposedConfig.CLAB_PACKAGE. */
    const val CLAB_PACKAGE = "com.hazbu.xcam"

    /** Asset path of the bundled module APK (AGP packs app/src/main/assets). */
    const val ASSET_PATH = "clab/xCam-v1.2.apk"

    /** Upstream xCam release this bundle was verified against. */
    const val XCAM_VERSION = "v1.2"
    const val XCAM_COMMIT = "c0a8b1d"
    const val EXPECTED_SIZE = 4373651L
    const val EXPECTED_SHA256 = "22cd5a0cbe043d625e663d40b3d993a09f415e932e0a52117cf11783b8a07ec2"

    /** True when C Lab is already installed under USER_XPOSED. Fail-open: false on any error. */
    fun isInstalled(): Boolean {
        return try {
            BlackBoxCore.get().isInstalledXposedModule(CLAB_PACKAGE)
        } catch (e: Throwable) {
            false
        }
    }

    /** True when the module is enabled (moduleState). Fail-open: false on any error. */
    fun isEnabled(): Boolean {
        return try {
            BXposedManager.get().isModuleEnable(CLAB_PACKAGE)
        } catch (e: Throwable) {
            false
        }
    }

    /**
     * Makes sure C Lab is installed (from the bundled asset when
     * missing) and enabled. Runs on a background thread; [callback]
     * runs on that same background thread with (true, null) on
     * success or (false, human-readable reason) on failure.
     * Already-installed is a cheap no-op (only enables when needed).
     */
    fun ensureInstalled(context: Context, callback: (Boolean, String?) -> Unit) {
        Thread {
            try {
                val result = ensureInstalledSync(context.applicationContext)
                callback(result.first, result.second)
            } catch (e: Throwable) {
                callback(false, e.message ?: e.javaClass.simpleName)
            }
        }.start()
    }

    /**
     * ensureInstalled + scope C Lab to one clone of one user
     * (setModuleScope kills only that clone's process, so the
     * module loads in it on the next launch). Same threading and
     * fail-open contract as ensureInstalled.
     */
    fun ensureInstalledAndScoped(
        context: Context,
        userId: Int,
        clonePkg: String,
        callback: (Boolean, String?) -> Unit
    ) {
        Thread {
            try {
                val result = ensureInstalledSync(context.applicationContext)
                if (!result.first) {
                    callback(false, result.second)
                    return@Thread
                }
                try {
                    BXposedManager.get().setModuleScope(CLAB_PACKAGE, userId, clonePkg, true)
                } catch (e: Throwable) {
                    callback(false, e.message ?: e.javaClass.simpleName)
                    return@Thread
                }
                callback(true, null)
            } catch (e: Throwable) {
                callback(false, e.message ?: e.javaClass.simpleName)
            }
        }.start()
    }

    /**
     * Patch 40: true when the xCam APP is installed in one virtual
     * user — i.e. its per-user data dir exists
     * (BEnvironment.getDataDir, created by CreateUserExecutor on
     * installPackageAsUser). This is deliberately NOT
     * BlackBoxCore.isInstalled(CLAB_PACKAGE, userId): once the
     * module is enabled, BPackageSettings.readUserState returns
     * installed=true for EVERY user (FLAG_XPOSED branch), so
     * isInstalled cannot tell a real per-user app install from
     * the module's phantom visibility. Fail-open: false on any error.
     */
    fun isAppInstalled(userId: Int): Boolean {
        return try {
            BEnvironment.getDataDir(CLAB_PACKAGE, userId).isDirectory
        } catch (e: Throwable) {
            false
        }
    }

    /** Patch 40: users the profile screen already auto-attempted a dual install for in this process. */
    private val profileAutoAttemptUsers = mutableSetOf<Int>()

    /**
     * Patch 40: records that the profile screen auto-attempted the
     * dual install for [userId] in this process. Returns true only
     * on the first call per user — the profile screen auto-installs
     * once per process, and the Install button always retries.
     */
    fun markProfileAutoAttempt(userId: Int): Boolean {
        synchronized(profileAutoAttemptUsers) {
            return profileAutoAttemptUsers.add(userId)
        }
    }

    /**
     * Patch 40: dual install for one virtual user — the bundled
     * xCam APK as BOTH the Xposed module (USER_XPOSED, hooks) AND
     * a regular launchable app in [userId] (so it appears in that
     * user's app list and opens to pick video/photo). Same
     * threading and fail-open contract as ensureInstalled.
     * [callback] gets (true, null) only when BOTH parts are done;
     * (true, note) when the module is installed but the app part
     * failed (the caller should still rebuild — the module gate
     * is now open — and show the note); (false, reason) when the
     * module part failed.
     */
    fun ensureDualInstalled(context: Context, userId: Int, callback: (Boolean, String?) -> Unit) {
        Thread {
            try {
                val result = ensureDualInstalledSync(context.applicationContext, listOf(userId))
                callback(result.first, result.second)
            } catch (e: Throwable) {
                callback(false, e.message ?: e.javaClass.simpleName)
            }
        }.start()
    }

    /**
     * Patch 40: XpActivity backup — dual install for every
     * existing virtual user (the Xposed page has no single user).
     * Same contract as ensureDualInstalled; the app part is
     * attempted per user and one user's failure never blocks the
     * others or the module.
     */
    fun ensureDualInstalledForAllUsers(context: Context, callback: (Boolean, String?) -> Unit) {
        Thread {
            try {
                val userIds = try {
                    BlackBoxCore.get().users.map { it.id }
                } catch (e: Throwable) {
                    emptyList<Int>()
                }
                val result = ensureDualInstalledSync(context.applicationContext, userIds)
                callback(result.first, result.second)
            } catch (e: Throwable) {
                callback(false, e.message ?: e.javaClass.simpleName)
            }
        }.start()
    }

    /**
     * Patch 40: the dual-install core. App install FIRST, module
     * install LAST — see the class header for why the order is
     * the design (last install wins the single global
     * installOption; the module role needs FLAG_XPOSED to survive).
     * A failed app install never blocks the module install, and a
     * failed module install is reported even if the app part
     * succeeded.
     */
    private fun ensureDualInstalledSync(context: Context, userIds: List<Int>): Pair<Boolean, String?> {
        var appError: String? = null
        val needApp = userIds.filter { !isAppInstalled(it) }
        if (needApp.isNotEmpty()) {
            val apkFile = try {
                copyAssetToCache(context)
            } catch (e: Throwable) {
                null
            }
            if (apkFile == null) {
                appError = "Bundled C Lab APK is missing or unreadable."
                AppLogger.failure("CLAB", "C Lab app install failed: $appError")
                try { HookAudit.recordPine("CLab.install.app", "ERROR", appError) } catch (ignored: Throwable) { }
            } else {
                for (userId in needApp) {
                    val appResult = installAppForUser(apkFile, userId)
                    if (!appResult.first && appError == null) {
                        appError = "app install failed for user $userId: " + (appResult.second ?: "unknown install error")
                    }
                }
            }
        }
        val moduleResult = ensureInstalledSync(context)
        if (!moduleResult.first) {
            val reason = moduleResult.second ?: "unknown install error"
            return Pair(false, "C Lab module install failed: $reason" + if (appError != null) " ($appError)" else "")
        }
        if (appError != null) {
            return Pair(true, "C Lab module installed, but the app part failed — $appError. Open the profile screen to retry the app install.")
        }
        return Pair(true, null)
    }

    /**
     * Patch 40: installs the already-verified APK file as a normal
     * virtual app in [userId] (BlackBoxCore.installPackageAsUser,
     * the same path ordinary cloned apps use). Returns
     * (true, null) on success. Already-installed (per
     * isAppInstalled) is the caller's check, not this function's.
     * Logs to the app diary + HookAudit either way — the
     * Diagnostics export carries both.
     */
    private fun installAppForUser(apkFile: File, userId: Int): Pair<Boolean, String?> {
        val result = try {
            BlackBoxCore.get().installPackageAsUser(apkFile, userId)
        } catch (e: Throwable) {
            AppLogger.failure("CLAB", "C Lab app install threw for user $userId: " + (e.message ?: e.javaClass.simpleName))
            try { HookAudit.recordPine("CLab.install.app", "ERROR", "user=$userId throw") } catch (ignored: Throwable) { }
            return Pair(false, e.message ?: e.javaClass.simpleName)
        }
        if (result == null || !result.success) {
            val reason = result?.msg ?: "unknown install error"
            AppLogger.failure("CLAB", "C Lab app install failed for user $userId: $reason")
            try { HookAudit.recordPine("CLab.install.app", "ERROR", "user=$userId $reason") } catch (ignored: Throwable) { }
            return Pair(false, reason)
        }
        AppLogger.success("CLAB", "C Lab app installed in virtual user $userId (com.hazbu.xcam)")
        try { HookAudit.recordPine("CLab.install.app", "PROFILE", "user=$userId installed") } catch (ignored: Throwable) { }
        return Pair(true, null)
    }

    /**
     * Set once the Xposed page has auto-attempted the install in
     * this process, so a failed auto-install does not nag the user
     * with a toast on every onStart. The explicit "Install C Lab"
     * button ignores this flag and always tries.
     */
    @Volatile
    var autoAttemptDone = false

    private fun ensureInstalledSync(context: Context): Pair<Boolean, String?> {
        if (isInstalled()) {
            if (!isEnabled()) {
                try {
                    BXposedManager.get().setModuleEnable(CLAB_PACKAGE, true)
                } catch (e: Throwable) {
                    return Pair(false, e.message ?: e.javaClass.simpleName)
                }
            }
            return Pair(true, null)
        }
        val apkFile = try {
            copyAssetToCache(context)
        } catch (e: Throwable) {
            return Pair(false, "Bundled C Lab APK is missing or unreadable: " + (e.message ?: e.javaClass.simpleName))
        }
        if (apkFile == null) {
            return Pair(false, "Bundled C Lab APK is missing from the app (assets/clab/xCam-v1.2.apk).")
        }
        val installResult = try {
            BlackBoxCore.get().installXPModule(apkFile)
        } catch (e: Throwable) {
            return Pair(false, e.message ?: e.javaClass.simpleName)
        }
        if (installResult == null || !installResult.success) {
            val reason = installResult?.msg ?: "unknown install error"
            AppLogger.failure("CLAB", "C Lab module install failed: $reason")
            try { HookAudit.recordPine("CLab.install.module", "ERROR", reason) } catch (ignored: Throwable) { }
            return Pair(false, "C Lab install failed: $reason")
        }
        try {
            BXposedManager.get().setModuleEnable(CLAB_PACKAGE, true)
        } catch (e: Throwable) {
            AppLogger.failure("CLAB", "C Lab module enable failed: " + (e.message ?: e.javaClass.simpleName))
            try { HookAudit.recordPine("CLab.install.module", "ERROR", "enable failed") } catch (ignored: Throwable) { }
            return Pair(false, e.message ?: e.javaClass.simpleName)
        }
        AppLogger.success("CLAB", "C Lab module installed and enabled (com.hazbu.xcam, xCam v1.2)")
        try { HookAudit.recordPine("CLab.install.module", "PROFILE", "module installed") } catch (ignored: Throwable) { }
        return Pair(true, null)
    }

    /**
     * Copies the bundled APK to the host cache dir (the installer
     * reads a plain file path) and verifies size + SHA-256 against
     * the release values. Returns null when the asset is missing.
     * Throws on copy/hash failure.
     */
    private fun copyAssetToCache(context: Context): File? {
        val target = File(context.cacheDir, "clab-xcam-v1.2.apk")
        try {
            context.assets.open(ASSET_PATH).use { input ->
                FileOutputStream(target).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var read: Int
                    while (input.read(buffer).also { read = it } >= 0) {
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }
        } catch (e: java.io.FileNotFoundException) {
            return null
        }
        if (!target.isFile || target.length() != EXPECTED_SIZE) {
            try { target.delete() } catch (ignored: Throwable) { }
            throw java.io.IOException("Bundled C Lab APK has the wrong size (expected $EXPECTED_SIZE bytes).")
        }
        val actualSha = sha256Hex(target)
        if (actualSha != EXPECTED_SHA256) {
            try { target.delete() } catch (ignored: Throwable) { }
            throw java.io.IOException("Bundled C Lab APK failed its SHA-256 check.")
        }
        return target
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            var read: Int
            while (input.read(buffer).also { read = it } >= 0) {
                digest.update(buffer, 0, read)
            }
        }
        val bytes = digest.digest()
        val hex = "0123456789abcdef"
        val out = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            out.append(hex[v ushr 4])
            out.append(hex[v and 0x0F])
        }
        return out.toString()
    }
}
