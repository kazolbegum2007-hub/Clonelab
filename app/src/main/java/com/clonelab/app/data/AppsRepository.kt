package com.clonelab.app.data

import android.content.pm.ApplicationInfo
import android.net.Uri
import android.util.Log
import android.webkit.URLUtil
import androidx.core.content.edit
import androidx.lifecycle.MutableLiveData
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.BlackBoxCore.getPackageManager
import top.niunaijun.blackbox.core.env.BEnvironment
import top.niunaijun.blackbox.entity.location.BLocation
import top.niunaijun.blackbox.fake.frameworks.BLocationManager
import top.niunaijun.blackbox.hotfix.HotfixManager
import top.niunaijun.blackbox.utils.AbiUtils
import top.niunaijun.blackbox.utils.FileUtils
import com.clonelab.app.R
import com.clonelab.app.app.App
import com.clonelab.app.app.AppManager
import com.clonelab.app.bean.AppInfo
import com.clonelab.app.bean.InstalledAppBean
import com.clonelab.app.util.getString
import com.clonelab.app.util.AppLogger
import java.io.File
import java.io.IOException
import com.clonelab.app.data.profile.VirtualProfileStore


/**
 *
 * @Description:
 * @Author: wukaicheng
 * @CreateDate: 2021/4/29 23:05
 */

class AppsRepository {
    val TAG: String = "AppsRepository"

    // AuditFix MEM-05: generous cap for a dex/apk hotfix patch; the stream
    // copy above it is what prevents the OOM, this bounds disk use.
    private val MAX_HOTFIX_BYTES = 256L * 1024 * 1024
    private var mInstalledList = mutableListOf<AppInfo>()

    fun previewInstallList() {
        synchronized(mInstalledList) {
            val installedApplications: List<ApplicationInfo> =
                getPackageManager().getInstalledApplications(0)
            val installedList = mutableListOf<AppInfo>()

            for (installedApplication in installedApplications) {
                val file = File(installedApplication.sourceDir)

                if ((installedApplication.flags and ApplicationInfo.FLAG_SYSTEM) != 0) continue

                if (!AbiUtils.isSupport(file)) continue

                val isXpModule = BlackBoxCore.get().isXposedModule(file)

                val info = AppInfo(
                    installedApplication.loadLabel(getPackageManager()).toString(),
                    installedApplication.loadIcon(getPackageManager()),
                    installedApplication.packageName,
                    installedApplication.sourceDir,
                    isXpModule
                )
                installedList.add(info)
            }
            this.mInstalledList.clear()
            this.mInstalledList.addAll(installedList)
        }


    }

    fun getInstalledAppList(
        userID: Int,
        loadingLiveData: MutableLiveData<Boolean>,
        appsLiveData: MutableLiveData<List<InstalledAppBean>>
    ) {
        loadingLiveData.postValue(true)
        synchronized(mInstalledList) {
            val blackBoxCore = BlackBoxCore.get()
            Log.d(TAG, mInstalledList.joinToString(","))
            val newInstalledList = mInstalledList.map {
                InstalledAppBean(
                    it.name,
                    it.icon,
                    it.packageName,
                    it.sourceDir,
                    blackBoxCore.isInstalled(it.packageName, userID)
                )
            }
            appsLiveData.postValue(newInstalledList)
            loadingLiveData.postValue(false)


        }

    }

    fun getInstalledModuleList(
        loadingLiveData: MutableLiveData<Boolean>,
        appsLiveData: MutableLiveData<List<InstalledAppBean>>
    ) {

        loadingLiveData.postValue(true)
        synchronized(mInstalledList) {
            val blackBoxCore = BlackBoxCore.get()
            val moduleList = mInstalledList.filter {
                it.isXpModule
            }.map {
                InstalledAppBean(
                    it.name,
                    it.icon,
                    it.packageName,
                    it.sourceDir,
                    blackBoxCore.isInstalledXposedModule(it.packageName)
                )
            }
            appsLiveData.postValue(moduleList)
            loadingLiveData.postValue(false)
        }

    }


    fun getVmInstallList(userId: Int, appsLiveData: MutableLiveData<List<AppInfo>>) {
        val sortListData =
            AppManager.mRemarkSharedPreferences.getString("AppList$userId", "")
        val sortList = sortListData?.split(",")

        val applicationList = BlackBoxCore.get().getInstalledApplications(0, userId)

        val appInfoList = mutableListOf<AppInfo>()
        applicationList.also {
            if (sortList.isNullOrEmpty()) {
                return@also
            }
            it.sortWith(AppsSortComparator(sortList))

        }.forEach {
            val info = AppInfo(
                it.loadLabel(getPackageManager()).toString(),
                it.loadIcon(getPackageManager()),
                it.packageName,
                it.sourceDir,
                isInstalledXpModule(it.packageName)
            )

            appInfoList.add(info)
        }


        appsLiveData.postValue(appInfoList)
    }

    private fun isInstalledXpModule(packageName: String): Boolean {
        return BlackBoxCore.get().installedXPModules.any { packageName == it.packageName }
    }


    fun installApk(source: String, userId: Int, resultLiveData: MutableLiveData<String>) {
        val blackBoxCore = BlackBoxCore.get()
        try {
            val installResult = if (URLUtil.isValidUrl(source)) {
                val uri = Uri.parse(source)
                blackBoxCore.installPackageAsUser(uri, userId)
            } else {
                blackBoxCore.installPackageAsUser(source, userId)
            }

            if (installResult.success) {
                AppLogger.success("INSTALL", "Package install succeeded for ${installResult.packageName} (virtual user $userId)")
                // The app is already installed at this point. A backup-restore problem must not
                // be reported as an install failure (and must not skip the sort-list update);
                // the backup is kept on disk so the restore can be retried.
                var restoreError: Exception? = null
                try {
                    restorePackageBackupIfPresent(installResult.packageName, userId)
                } catch (e: Exception) {
                    restoreError = e
                    AppLogger.failure("RESTORE", "Saved data could not be restored for ${installResult.packageName} (virtual user $userId)", e)
                }
                updateAppSortList(userId, installResult.packageName, true)
                applyUserDefaultLocation(userId, installResult.packageName)
                resultLiveData.postValue(
                    if (restoreError == null) {
                        getString(R.string.install_success)
                    } else {
                        getString(R.string.install_success) + " (" + getString(R.string.restore_data_failed) +
                                ": " + (restoreError.message ?: restoreError.javaClass.simpleName) + ")"
                    }
                )
            } else {
                AppLogger.failure("INSTALL", "Package install failed for source type ${if (URLUtil.isValidUrl(source)) "URL" else "local file"}, virtual user $userId: ${installResult.msg}")
                resultLiveData.postValue(getString(R.string.install_fail, installResult.msg))
            }
        } catch (e: Exception) {
            AppLogger.failure("INSTALL", "Package install threw an exception for virtual user $userId", e)
            resultLiveData.postValue(getString(R.string.install_fail, e.message ?: e.javaClass.simpleName))
        }
        scanUser()
    }

    /**
     * If this virtual user has a default location saved in its profile,
     * give the freshly installed clone that location (OWN mode). Only
     * when the app has no fake-location pattern of its own yet (fresh
     * installs start at CLOSE_MODE), so a per-app choice the user made
     * later is never overwritten. A location failure never fails the
     * install itself.
     */
    private fun applyUserDefaultLocation(userId: Int, packageName: String) {
        try {
            val settings = VirtualProfileStore.getSettings(App.getContext(), userId)
            val latitude = settings.locationLatitude
            val longitude = settings.locationLongitude
            if (latitude == null || longitude == null) return
            val locationManager = BLocationManager.get()
            if (locationManager.getPattern(userId, packageName) != BLocationManager.CLOSE_MODE) return
            locationManager.setLocation(userId, packageName, BLocation(latitude, longitude))
            locationManager.setPattern(userId, packageName, BLocationManager.OWN_MODE)
            AppLogger.success("FAKE_LOCATION", "Applied user $userId default location to $packageName")
        } catch (e: Exception) {
            AppLogger.failure("FAKE_LOCATION", "Could not apply user default location to $packageName (virtual user $userId)", e)
        }
    }

    fun unInstall(
        packageName: String,
        userID: Int,
        keepData: Boolean,
        resultLiveData: MutableLiveData<String>
    ) {
        try {
            val backupDir = getPackageBackupDir(packageName, userID)
            // Preserve an existing backup until uninstall has definitely succeeded.
            // A failed uninstall must not destroy the user's last recoverable copy.
            if (keepData) backupPackageData(packageName, userID, backupDir)
            BlackBoxCore.get().uninstallPackageAsUser(packageName, userID)
            if (BlackBoxCore.get().isInstalled(packageName, userID)) {
                throw IOException("Uninstall did not complete")
            }
            updateAppSortList(userID, packageName, false)
            // Keep the virtual user/profile even when its last app is removed.
            // Patch 86: uninstalling ONE app must never wipe the
            // virtual user's profile identity (Android ID, GAID,
            // Firebase ID, ...). The profile belongs to the USER,
            // not to the uninstalled app — the old code saved a
            // blank Settings here, and the blank-removes rule then
            // deleted every stored value for ALL apps of that user,
            // so a reinstall silently reset the identity
            // (Diagnostics #3/#4: stored GAID/FID never survived a
            // clone reinstall). Only the app's own backup data is
            // deleted; profile_id is still regenerated (fresh
            // backup ownership). A fresh identity comes from the
            // profile screen (Reset + Save), never from an
            // uninstall.
            if (keepData) {
                VirtualProfileStore.getOrCreate(App.getContext(), userID)
            } else {
                deleteRecursively(backupDir)
                VirtualProfileStore.createFresh(App.getContext(), userID)
            }
            AppLogger.success("UNINSTALL", "Uninstall succeeded for $packageName (virtual user $userID; keepData=$keepData)")
            resultLiveData.postValue(getString(R.string.uninstall_success))
        } catch (e: Exception) {
            AppLogger.failure("UNINSTALL", "Uninstall failed for $packageName (virtual user $userID; keepData=$keepData)", e)
            resultLiveData.postValue(getString(R.string.uninstall_fail) + ": " + (e.message ?: e.javaClass.simpleName))
        }
    }

    private fun getPackageBackupDir(packageName: String, userId: Int): File {
        return File(App.getContext().filesDir, "clone_backups/u$userId/$packageName")
    }

    /**
     * Copies only the selected virtual app's private container data into CloneLab's
     * private storage. A completed marker is written last and the temporary folder
     * is renamed into place, so an interrupted backup is never treated as valid.
     */
    private fun backupPackageData(packageName: String, userId: Int, backupDir: File) {
        validateBackupIdentity(packageName, userId)
        val internal = BEnvironment.getDataDir(packageName, userId)
        val deviceEncrypted = BEnvironment.getDeDataDir(packageName, userId)
        val external = BEnvironment.getExternalDataDir(packageName, userId)
        // The app's own folders on shared storage (Patch 17): Android/media,
        // Android/obb and /sdcard/<pkg>. Without them, uninstall-with-keep-data
        // + reinstall silently drops e.g. a token file in /sdcard/<pkg>.
        val externalRoot = BEnvironment.getExternalUserDir(userId)
        val sharedMedia = File(externalRoot, "Android/media/$packageName")
        val sharedObb = File(externalRoot, "Android/obb/$packageName")
        val sharedRoot = File(externalRoot, packageName)
        if (!internal.exists() && !deviceEncrypted.exists() && !external.exists() &&
            !sharedMedia.exists() && !sharedObb.exists() && !sharedRoot.exists()
        ) {
            throw IOException("No app data found to preserve")
        }

        val pending = File(backupDir.parentFile, backupDir.name + ".pending")
        deleteRecursively(pending)
        if (!pending.mkdirs()) throw IOException("Cannot create backup staging directory")
        try {
            if (internal.exists()) copyRecursively(internal, File(pending, "internal"))
            if (deviceEncrypted.exists()) copyRecursively(deviceEncrypted, File(pending, "device_encrypted"))
            if (external.exists()) copyRecursively(external, File(pending, "external"))
            if (sharedMedia.exists()) copyRecursively(sharedMedia, File(pending, "shared_media"))
            if (sharedObb.exists()) copyRecursively(sharedObb, File(pending, "shared_obb"))
            if (sharedRoot.exists()) copyRecursively(sharedRoot, File(pending, "shared_root"))
            // Keep the per-app hot-fix patch too: uninstalling removes it from the virtual environment.
            val hotfixPatch = BEnvironment.getHotfixPatchFile(userId, packageName)
            if (hotfixPatch.isFile) copyRecursively(hotfixPatch, File(pending, "hotfix.dex"))
            val profileId = VirtualProfileStore.getOrCreate(App.getContext(), userId).profileId
            File(pending, "backup_complete").writeText(
                listOf("CloneLab backup v3", userId.toString(), packageName, profileId, System.currentTimeMillis().toString())
                    .joinToString("\n")
            )
            val previous = File(backupDir.parentFile, backupDir.name + ".previous")
            deleteRecursively(previous)
            if (backupDir.exists() && !backupDir.renameTo(previous)) {
                throw IOException("Cannot rotate previous backup")
            }
            if (!pending.renameTo(backupDir)) {
                if (previous.exists()) previous.renameTo(backupDir)
                throw IOException("Cannot finalize app data backup")
            }
            deleteRecursively(previous)
        } catch (e: Exception) {
            deleteRecursively(pending)
            throw e
        }
    }

    private fun restorePackageBackupIfPresent(packageName: String, userId: Int) {
        validateBackupIdentity(packageName, userId)
        val backupDir = getPackageBackupDir(packageName, userId)
        val marker = File(backupDir, "backup_complete")
        if (!marker.isFile) return
        val fields = marker.readLines()
        val profileId = VirtualProfileStore.getOrCreate(App.getContext(), userId).profileId
        val isV3 = fields.size >= 4 && fields[0] == "CloneLab backup v3" &&
            fields[1] == userId.toString() && fields[2] == packageName && fields[3] == profileId
        // Only v3 markers are valid: a v2 backup has no profileId stamp, so
        // restoring it would put a pre-upgrade backup's data into the
        // current profile, defeating the v3 "fresh profile" protection.
        if (!isV3) {
            if (fields.isNotEmpty() && fields[0] == "CloneLab backup v2") {
                throw IOException("Backup was made by an older CloneLab version and cannot be restored")
            }
            throw IOException("Backup does not match this clone profile")
        }

        // Restore each section through a staging directory. Keep the backup until all
        // sections have been restored successfully, allowing a retry after interruption.
        restoreBackupSection(File(backupDir, "internal"), BEnvironment.getDataDir(packageName, userId))
        restoreBackupSection(File(backupDir, "device_encrypted"), BEnvironment.getDeDataDir(packageName, userId))
        restoreBackupSection(File(backupDir, "external"), BEnvironment.getExternalDataDir(packageName, userId))
        // Shared-storage sections (absent from backups made before this
        // fix; restoreBackupSection skips a missing section, so older v3
        // backups still restore fine).
        val externalRoot = BEnvironment.getExternalUserDir(userId)
        restoreBackupSection(File(backupDir, "shared_media"), File(externalRoot, "Android/media/$packageName"))
        restoreBackupSection(File(backupDir, "shared_obb"), File(externalRoot, "Android/obb/$packageName"))
        restoreBackupSection(File(backupDir, "shared_root"), File(externalRoot, packageName))
        restoreHotfixPatch(File(backupDir, "hotfix.dex"), packageName, userId)
        deleteRecursively(backupDir)
    }

    private fun restoreHotfixPatch(savedPatch: File, packageName: String, userId: Int) {
        if (!savedPatch.isFile) return
        val target = BEnvironment.getHotfixPatchFile(userId, packageName)
        target.parentFile?.let { if (!it.exists() && !it.mkdirs()) throw IOException("Cannot create ${it.path}") }
        savedPatch.inputStream().use { input -> target.outputStream().use { output -> input.copyTo(output) } }
        // A restored patch replaces whatever was there: drop the stale odex cache.
        HotfixManager.clearOdexCache(packageName, userId)
    }

    private fun restoreBackupSection(source: File, destination: File) {
        if (!source.exists()) return
        val staging = File(destination.parentFile, destination.name + ".clonelab_restore")
        val previous = File(destination.parentFile, destination.name + ".clonelab_previous")
        deleteRecursively(staging)
        deleteRecursively(previous)
        copyRecursively(source, staging)
        if (destination.exists() && !destination.renameTo(previous)) {
            deleteRecursively(staging)
            throw IOException("Cannot stage existing app data")
        }
        if (!staging.renameTo(destination)) {
            if (previous.exists()) previous.renameTo(destination)
            deleteRecursively(staging)
            throw IOException("Cannot restore app data")
        }
        deleteRecursively(previous)
    }

    private fun validateBackupIdentity(packageName: String, userId: Int) {
        if (userId < 0) throw IOException("Invalid clone user")
        if (!packageName.matches(Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+"))) {
            throw IOException("Invalid package name")
        }
    }

    /**
     * minSdk is 21, so java.nio.file.Files is unavailable. A symlink is detected by comparing
     * the canonical path of the entry with the canonical parent + its name.
     */
    private fun isSymlink(file: File): Boolean {
        return try {
            val parent = file.parentFile ?: return false
            File(parent.canonicalFile, file.name).let { it.canonicalPath != it.absolutePath }
        } catch (e: IOException) {
            true
        }
    }

    private fun copyRecursively(source: File, destination: File) {
        // Guest apps may create symlinks inside their data dir. Following them could loop forever
        // or copy data that is not part of this clone, so they are skipped.
        if (isSymlink(source)) return
        if (source.isDirectory) {
            if (!destination.exists() && !destination.mkdirs()) throw IOException("Cannot create ${destination.path}")
            source.listFiles()?.forEach { child -> copyRecursively(child, File(destination, child.name)) }
        } else {
            destination.parentFile?.let { if (!it.exists() && !it.mkdirs()) throw IOException("Cannot create ${it.path}") }
            source.inputStream().use { input -> destination.outputStream().use { output -> input.copyTo(output) } }
        }
    }

    private fun deleteRecursively(file: File) {
        // Never descend into a symlinked directory: that would delete the link target's contents.
        // AuditFix ISO-01: a dangling symlink reports exists() == false but
        // must still lose the link itself.
        if (file.isDirectory && !isSymlink(file)) file.listFiles()?.forEach { deleteRecursively(it) }
        if ((file.exists() || isSymlink(file)) && !file.delete()) throw IOException("Cannot delete ${file.path}")
    }


    fun launchApk(packageName: String, userId: Int, launchLiveData: MutableLiveData<Boolean>) {
        try {
            // Patch 121: no auto-clean on launch (removed per
            // user instruction); manual clean button only.
            val result = BlackBoxCore.get().launchApk(packageName, userId)
            if (result) AppLogger.success("LAUNCH", "Launch succeeded for $packageName (virtual user $userId)")
            else AppLogger.failure("LAUNCH", "Launch returned false for $packageName (virtual user $userId)")
            launchLiveData.postValue(result)
        } catch (e: Exception) {
            AppLogger.failure("LAUNCH", "Launch threw an exception for $packageName (virtual user $userId)", e)
            launchLiveData.postValue(false)
        }
    }


    fun clearApkData(packageName: String, userID: Int, resultLiveData: MutableLiveData<String>) {
        try {
            // The engine reports a failed delete by throwing: the AIDL
            // clearPackage is void, so BPackageManagerService throws on a
            // non-zero installer result. A throw here must therefore be
            // reported as a failure, never as "Data cleared".
            BlackBoxCore.get().clearPackage(packageName, userID)
            // AuditFix UI-09: shared folders that survive (where a token
            // file can log the old account back in) must not toast success.
            val sharedOk = deleteSharedAppFolders(packageName, userID)
            if (sharedOk) {
                AppLogger.success("CLEAR_DATA", "Data cleared for $packageName (virtual user $userID)")
                resultLiveData.postValue(getString(R.string.clear_success))
            } else {
                AppLogger.failure("CLEAR_DATA", "Shared folders remain after clear for $packageName (virtual user $userID)")
                resultLiveData.postValue(getString(R.string.clear_partial))
            }
        } catch (e: Exception) {
            AppLogger.failure("CLEAR_DATA", "Could not clear data for $packageName (virtual user $userID)", e)
            resultLiveData.postValue(getString(R.string.clear_fail))
        }
    }

    /**
     * Shared-storage files (Patch 17): the engine clear wipes the
     * app's private, device-encrypted and app-specific external
     * dirs, but not the app's own folders on shared storage — a
     * token or UUID file written to /sdcard/<package>/ or
     * Android/media/<package>/ survives clear-data and can log the
     * old account back in. Delete exactly those app-named folders
     * (nothing shared with other apps). Never fails the clear.
     */
    // Patch 136 step 10: public so the profile identity-change
    // wipe deletes the same shared folders per package as the
    // single-app clear above — one implementation, no copy.
    fun deleteSharedAppFolders(packageName: String, userId: Int): Boolean {
        try {
            val externalRoot = BEnvironment.getExternalUserDir(userId)
            for (relative in listOf(
                "Android/media/$packageName",
                "Android/obb/$packageName",
                packageName
            )) {
                val dir = File(externalRoot, relative)
                // Patch136 gap4: a regular FILE at the app
                // folder path counts too -- isDirectory alone
                // left it behind and reported success.
                // AuditFix ISO-01: use the symlink-safe member delete, never
                // the Kotlin stdlib extension, which descends into a
                // guest-planted symlink and deletes the target's contents.
                if (dir.exists() || isSymlink(dir)) {
                    deleteRecursively(dir)
                    if (dir.exists() || isSymlink(dir)) return false
                    AppLogger.info("CLEAR_DATA", "Deleted shared folder $relative for $packageName (virtual user $userId)")
                }
            }
        } catch (e: Exception) {
            AppLogger.failure("CLEAR_DATA", "Could not delete shared folders for $packageName (virtual user $userId)", e)
            return false
        }
        return true
    }

    /**
     * 热修复补丁：宿主把用户选择的 dex 拷进 blackbox 根目录 hotfix/u<userId>/<pkg>.dex，
     * 分身进程每次启动时由 HotfixManager 前插到应用类加载器的 dexElements
     */
    fun getHotfixPatch(userId: Int, packageName: String): File? {
        val patch = BEnvironment.getHotfixPatchFile(userId, packageName)
        return if (patch.isFile) patch else null
    }

    private fun isValidHotfixPatch(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return false
        // .dex files start with the bytes "dex" + 0x0A; .apk/.jar files are ZIP files starting with "PK" + 0x03 0x04.
        val isDex = bytes.size >= 4 && bytes[0] == 0x64.toByte() && bytes[1] == 0x65.toByte() && bytes[2] == 0x78.toByte() && bytes[3] == 0x0A.toByte()
        val isZip = bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() && bytes[2] == 0x03.toByte() && bytes[3] == 0x04.toByte()
        return isDex || isZip
    }

    fun saveHotfixPatch(userId: Int, packageName: String, uri: Uri, resultLiveData: MutableLiveData<String>) {
        try {
            val patch = BEnvironment.getHotfixPatchFile(userId, packageName)
            val parent = patch.parentFile
                ?: throw IOException("Cannot resolve hotfix directory for $packageName")
            FileUtils.mkdirs(parent.absolutePath)
            val inputStream = App.getContext().contentResolver.openInputStream(uri)
                ?: throw IOException(getString(R.string.hotfix_save_fail, "cannot open the picked file"))
            // AuditFix MEM-05: stream to a temp file with a size cap instead
            // of readBytes() on a */* pick (whole-file load OOMs the host UI).
            // The old patch is only replaced after the new one validates.
            val tmp = File(parent, patch.name + ".tmp")
            try {
                val header = ByteArray(4)
                var headerLen = 0
                var total = 0L
                inputStream.use { input ->
                    tmp.outputStream().use { output ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > MAX_HOTFIX_BYTES) {
                                throw IOException(getString(R.string.hotfix_invalid))
                            }
                            if (headerLen < header.size) {
                                val copy = minOf(read, header.size - headerLen)
                                System.arraycopy(buffer, 0, header, headerLen, copy)
                                headerLen += copy
                            }
                            output.write(buffer, 0, read)
                        }
                    }
                }
                if (!isValidHotfixPatch(header.copyOf(headerLen))) {
                    throw IOException(getString(R.string.hotfix_invalid))
                }
                if (!tmp.renameTo(patch)) {
                    // renameTo may refuse to replace on some
                    // filesystems. Move old patch aside first;
                    // restore it if the new one cannot land, so
                    // a failed save never loses both (re-audit).
                    val backup = File(parent, patch.name + ".bak")
                    if (backup.exists()) backup.delete()
                    val movedOld = patch.exists() && patch.renameTo(backup)
                    if (patch.exists() && !movedOld) {
                        throw IOException(getString(R.string.hotfix_save_fail, "cannot replace the old patch"))
                    }
                    if (!tmp.renameTo(patch)) {
                        if (movedOld) backup.renameTo(patch)
                        throw IOException(getString(R.string.hotfix_save_fail, "cannot save the patch"))
                    }
                    if (backup.exists()) backup.delete()
                }
            } finally {
                if (tmp.exists()) tmp.delete()
            }
            // 覆盖旧补丁后清掉旧 odex 缓存，避免新旧内容不一致
            HotfixManager.clearOdexCache(packageName, userId)
            AppLogger.success("HOTFIX_SAVE", "Patch saved for $packageName (virtual user $userId)")
            resultLiveData.postValue(getString(R.string.hotfix_saved))
        } catch (e: Exception) {
            AppLogger.failure("HOTFIX_SAVE", "Patch save failed for $packageName (virtual user $userId)", e)
            resultLiveData.postValue(getString(R.string.hotfix_save_fail, e.message ?: e.javaClass.simpleName))
        }
    }

    fun clearHotfixPatch(userId: Int, packageName: String, resultLiveData: MutableLiveData<String>) {
        try {
            if (!BEnvironment.getHotfixPatchFile(userId, packageName).exists()) {
                resultLiveData.postValue(getString(R.string.hotfix_none))
                return
            }
            HotfixManager.clearPatch(packageName, userId)
            AppLogger.success("HOTFIX_CLEAR", "Patch removed for $packageName (virtual user $userId)")
            resultLiveData.postValue(getString(R.string.hotfix_cleared))
        } catch (e: Exception) {
            AppLogger.failure("HOTFIX_CLEAR", "Patch removal failed for $packageName (virtual user $userId)", e)
            resultLiveData.postValue(getString(R.string.hotfix_clear_fail))
        }
    }

    /**
     * Make sure every virtual user has a stable profileId, so a backup made
     * for that user can still be recognised (and restored) after an app is
     * uninstalled. Without this a restore could not tell whose backup it is.
     */
    private fun scanUser() {
        BlackBoxCore.get().users.forEach { user ->
            VirtualProfileStore.getOrCreate(App.getContext(), user.id)
        }
    }


    /**
     * 更新排序列表
     * @param userID Int
     * @param pkg String
     * @param isAdd Boolean true是添加，false是移除
     */
    private fun updateAppSortList(userID: Int, pkg: String, isAdd: Boolean) {

        val savedSortList =
            AppManager.mRemarkSharedPreferences.getString("AppList$userID", "")

        val sortList = linkedSetOf<String>()
        if (savedSortList != null) {
            sortList.addAll(savedSortList.split(","))
        }

        if (isAdd) {
            sortList.add(pkg)
        } else {
            sortList.remove(pkg)
        }

        AppManager.mRemarkSharedPreferences.edit {
            putString("AppList$userID", sortList.joinToString(","))
        }

    }

    /**
     * 保存排序后的apk顺序
     */
    fun updateApkOrder(userID: Int, dataList: List<AppInfo>) {
        AppManager.mRemarkSharedPreferences.edit {
            putString("AppList$userID",
                dataList.joinToString(",") { it.packageName })
        }

    }

}
