package com.clonelab.app.data

import android.content.pm.ApplicationInfo
import android.util.Log
import androidx.lifecycle.MutableLiveData
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.entity.location.BLocation
import top.niunaijun.blackbox.fake.frameworks.BLocationManager
import com.clonelab.app.bean.FakeLocationBean

/**
 * getInstalledApplications and query fake location of each of them.
 * mode and location configuration are respectively concept.
 * Location config just store the location but mode decides whether turns on it
 * each application has three pattern.Global: use global fake location,
 * self: use own config, close: use real config
 * @Description:
 * @Author: BlackBoxing
 * @CreateDate: 2022/3/12 21:14
 */
class FakeLocationRepository {
    val TAG: String = "FakeLocationRepository"

    fun setPattern(userId: Int, pkg: String, pattern: Int) {
        BLocationManager.get().setPattern(userId, pkg, pattern)
    }

    private fun getPattern(userId: Int, pkg: String): Int {
        return BLocationManager.get().getPattern(userId, pkg)
    }

    private fun getLocation(userId: Int, pkg: String): BLocation? {
        return BLocationManager.get().getLocation(userId, pkg)
    }

    fun setLocation(userId: Int, pkg: String, location: BLocation) {
        BLocationManager.get().setLocation(userId, pkg, location)
    }

    fun setGlobalLocation(location: BLocation) {
        BLocationManager.get().setGlobalLocation(location)
    }

    fun applyGlobalPattern(userId: Int, packageNames: List<String>) {
        for (pkg in packageNames) {
            BLocationManager.get().setPattern(userId, pkg, BLocationManager.GLOBAL_MODE)
        }
    }

    /**
     * When the profile's default location is set or changes, make
     * every app in this user report it — including apps installed
     * before the profile existed. Apps still on the OLD default move
     * to the new one, and apps whose fake location is still OFF
     * (CLOSE_MODE, the install default) are switched ON with the new
     * location. That last part is the point: an app installed before
     * Patch 5 never got the install-time apply, so its pattern is
     * still CLOSE_MODE and it reports the phone's real GPS and cell
     * info until a profile save turns it on. Apps the user gave
     * their own location (different coordinates, OWN_MODE) and apps
     * on GLOBAL_MODE are left alone. Called from the profile screen
     * after saving. Saving a profile with a default location turns
     * fake location on for every app in that user that does not
     * already have its own location — to keep one app on the real
     * location, set it to CLOSE in its own Fake Location menu
     * after saving the profile.
     *
     * Two re-save cases still apply even when the coordinates did
     * not change, or when there was no previous default: a re-save
     * with unchanged coordinates still flips any app that is still
     * CLOSE (e.g. installed since the last save) to the default,
     * and when there was no previous default, an OWN app holding no
     * location at all — nothing user-chosen — is given the new
     * default. An OWN app holding a location when there was no
     * previous default must have been given it per-app by the user,
     * so it is left alone.
     *
     * Patch 131: returns true when the re-apply pass ran
     * (including nothing-to-do: no new default, or unchanged
     * with nothing still CLOSE), false when it threw, so the
     * profile-save marker never claims a location re-apply
     * that did not happen.
     */
    fun applyDefaultLocationToUser(
        userId: Int,
        oldLatitude: Double?,
        oldLongitude: Double?,
        newLatitude: Double?,
        newLongitude: Double?
    ): Boolean {
        if (newLatitude == null || newLongitude == null) return true
        val unchanged = oldLatitude != null && oldLongitude != null
            && oldLatitude == newLatitude && oldLongitude == newLongitude
        try {
            val installed = BlackBoxCore.get().getInstalledApplications(0, userId)
            // S3-D10: an unchanged re-save still has work to do when
            // an app installed since the last save is still CLOSE —
            // it reports real GPS until this flips it to the default.
            // Skip the pass only when nothing is still CLOSE.
            if (unchanged && installed.none { app ->
                BLocationManager.get().getPattern(userId, app.packageName) == BLocationManager.CLOSE_MODE
            }) return true
            for (app in installed) {
                val pkg = app.packageName
                val pattern = BLocationManager.get().getPattern(userId, pkg)
                if (pattern == BLocationManager.CLOSE_MODE) {
                    BLocationManager.get().setPattern(userId, pkg, BLocationManager.OWN_MODE)
                    BLocationManager.get().setLocation(userId, pkg, BLocation(newLatitude, newLongitude))
                    continue
                }
                if (pattern != BLocationManager.OWN_MODE) continue
                val current = BLocationManager.get().getLocation(userId, pkg)
                if (oldLatitude == null || oldLongitude == null) {
                    // S3-D10: no previous default existed, so an OWN
                    // app holding a location must have been given it
                    // per-app by the user — leave it. An OWN app
                    // holding no location at all has nothing
                    // user-chosen; give it the new default.
                    if (current == null) {
                        BLocationManager.get().setLocation(userId, pkg, BLocation(newLatitude, newLongitude))
                    }
                    continue
                }
                if (current == null) continue
                if (current.latitude == oldLatitude && current.longitude == oldLongitude) {
                    BLocationManager.get().setLocation(userId, pkg, BLocation(newLatitude, newLongitude))
                }
            }
            return true
        } catch (e: Exception) {
            Log.w(TAG, "Could not re-apply default location for user $userId", e)
            return false
        }
    }

    fun getInstalledAppList(
        userID: Int,
        appsFakeLiveData: MutableLiveData<List<FakeLocationBean>>
    ) {
        val installedList = mutableListOf<FakeLocationBean>()
        val installedApplications: List<ApplicationInfo> =
            BlackBoxCore.get().getInstalledApplications(0, userID)
        // List<ApplicationInfo> -> List<FakeLocationBean>. No system-app or
        // ABI filter here on purpose: this list only ever contains apps the
        // user installed into the virtual environment, so every entry is a
        // real clone that can use a fake location.
        for (installedApplication in installedApplications) {
            val info = FakeLocationBean(
                userID,
                installedApplication.loadLabel(BlackBoxCore.getPackageManager()).toString(),
                installedApplication.loadIcon(BlackBoxCore.getPackageManager()),
                installedApplication.packageName,
                getPattern(userID, installedApplication.packageName),
                getLocation(userID, installedApplication.packageName)
            )
            installedList.add(info)
        }

        Log.d(TAG, installedList.joinToString(","))
        appsFakeLiveData.postValue(installedList)
    }
}