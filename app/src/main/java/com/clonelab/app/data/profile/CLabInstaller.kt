package com.clonelab.app.data.profile

import android.content.Context
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.fake.frameworks.BXposedManager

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
            return Pair(false, "C Lab install failed: $reason")
        }
        try {
            BXposedManager.get().setModuleEnable(CLAB_PACKAGE, true)
        } catch (e: Throwable) {
            return Pair(false, e.message ?: e.javaClass.simpleName)
        }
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
