package com.clonelab.app.view.main

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.util.Log
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.app.BActivityThread
import top.niunaijun.blackbox.app.VirtualUserSettings
import top.niunaijun.blackbox.app.configuration.AppLifecycleCallback
import top.niunaijun.blackbox.app.configuration.ClientConfiguration
import top.niunaijun.blackbox.core.IOCore
import top.niunaijun.blackbox.core.env.BEnvironment
import com.clonelab.app.app.App
import com.clonelab.app.app.rocker.RockerManager
import com.clonelab.app.biz.cache.AppSharedPreferenceDelegate
import com.clonelab.app.data.profile.VirtualProfileStore
import com.clonelab.app.util.AppLogger
import java.io.File
import java.util.Locale
import java.util.TimeZone

/**
 *
 * @Description:
 * @Author: wukaicheng
 * @CreateDate: 2021/5/6 23:38
 */
class BlackBoxLoader {


    private var mHideRoot by AppSharedPreferenceDelegate(App.getContext(), false)
    private var mHideXposed by AppSharedPreferenceDelegate(App.getContext(), false)
    private var mDaemonEnable by AppSharedPreferenceDelegate(App.getContext(), false)
    private var mShowShortcutPermissionDialog by AppSharedPreferenceDelegate(App.getContext(), true)


    fun hideRoot(): Boolean {
        return mHideRoot
    }

    fun invalidHideRoot(hideRoot: Boolean) {
        this.mHideRoot = hideRoot
    }

    fun hideXposed(): Boolean {
        return mHideXposed
    }

    fun invalidHideXposed(hideXposed: Boolean) {
        this.mHideXposed = hideXposed
    }

    fun daemonEnable(): Boolean {
        return mDaemonEnable
    }

    fun invalidDaemonEnable(enable: Boolean) {
        this.mDaemonEnable = enable
    }

    fun showShortcutPermissionDialog(): Boolean {
        return mShowShortcutPermissionDialog
    }

    fun invalidShortcutPermissionDialog(show: Boolean) {
        this.mShowShortcutPermissionDialog = show
    }

    fun getBlackBoxCore(): BlackBoxCore {
        return BlackBoxCore.get()
    }

    fun addLifecycleCallback() {
        BlackBoxCore.get().addAppLifecycleCallback(object : AppLifecycleCallback() {
            override fun beforeCreateApplication(
                packageName: String?,
                processName: String?,
                context: Context?,
                userId: Int
            ) {
                Log.d(
                    TAG,
                    "beforeCreateApplication: pkg $packageName, processName $processName,userID:${BActivityThread.getUserId()}"
                )
                // Logged before the clone's Application is even created: if
                // this line appears but no "initialized" line follows, the
                // clone died during startup, and the System logcat view
                // shows why.
                AppLogger.info("VIRTUAL_APP_LIFECYCLE", "Virtual app process starting: package=$packageName, process=$processName, user=$userId")
                // This runs in the virtual-app process, before the clone's
                // Application exists. Apply this virtual user's profile
                // (language / timezone / country) here so the clone reads
                // them from the start. Prefs are read through the host
                // context: the `context` argument belongs to the cloned
                // package, whose prefs would be the wrong file.
                applyUserProfile(userId)
            }


            override fun beforeApplicationOnCreate(
                packageName: String?,
                processName: String?,
                application: Application?,
                userId: Int
            ) {
                Log.d(TAG, "beforeApplicationOnCreate: pkg $packageName, processName $processName")
                AppLogger.info("VIRTUAL_APP_LIFECYCLE", "Virtual app create started: package=$packageName, process=$processName, user=$userId")
                applyLocaleToResources(application, userId)
            }

            override fun afterApplicationOnCreate(
                packageName: String?,
                processName: String?,
                application: Application?,
                userId: Int
            ) {
                Log.d(TAG, "afterApplicationOnCreate: pkg $packageName, processName $processName")
                AppLogger.success("VIRTUAL_APP_LIFECYCLE", "Virtual app initialized: package=$packageName, process=$processName, user=$userId")
                RockerManager.init(application, userId)
            }
        })
    }

    /**
     * Applies the virtual user's profile inside the clone's own process.
     * Runs before the clone's Application is created, so Locale/TimeZone
     * defaults are already in place when app code first reads them.
     * Best effort: Java-level reads (Locale.getDefault,
     * TimeZone.getDefault) see the values; native code that reads the
     * system timezone directly does not. Never throws into the engine.
     */
    private fun applyUserProfile(userId: Int) {
        try {
            val hostContext = BlackBoxCore.getContext() ?: return
            val settings = VirtualProfileStore.getSettings(hostContext, userId)
            settings.languageTag?.let { tag ->
                Locale.setDefault(Locale.forLanguageTag(tag))
                VirtualUserSettings.setLocaleTag(tag)
            } ?: VirtualUserSettings.setLocaleTag(null)
            settings.timezoneId?.let { zoneId ->
                TimeZone.setDefault(TimeZone.getTimeZone(zoneId))
            }
            settings.countryCode?.let { code ->
                VirtualUserSettings.setCountryCode(code)
            } ?: VirtualUserSettings.setCountryCode(null)
            settings.androidId?.let { id ->
                VirtualUserSettings.setAndroidId(id)
            } ?: VirtualUserSettings.setAndroidId(null)
            settings.wifiMac?.let { mac ->
                VirtualUserSettings.setMacAddress(mac)
            } ?: VirtualUserSettings.setMacAddress(null)
            settings.imei?.let { imei ->
                VirtualUserSettings.setImei(imei)
            } ?: VirtualUserSettings.setImei(null)
            settings.meid?.let { meid ->
                VirtualUserSettings.setMeid(meid)
            } ?: VirtualUserSettings.setMeid(null)
            settings.imsi?.let { imsi ->
                VirtualUserSettings.setImsi(imsi)
            } ?: VirtualUserSettings.setImsi(null)
            settings.phoneNumber?.let { number ->
                VirtualUserSettings.setPhoneNumber(number)
            } ?: VirtualUserSettings.setPhoneNumber(null)
            settings.wifiSsid?.let { ssid ->
                VirtualUserSettings.setSsid(ssid)
            } ?: VirtualUserSettings.setSsid(null)
            settings.widevineId?.let { id ->
                VirtualUserSettings.setWidevineId(id)
            } ?: VirtualUserSettings.setWidevineId(null)
            settings.deviceName?.let { name ->
                VirtualUserSettings.setDeviceName(name)
            } ?: VirtualUserSettings.setDeviceName(null)
            settings.localIp?.let { ip ->
                VirtualUserSettings.setLocalIp(ip)
            } ?: VirtualUserSettings.setLocalIp(null)
            VirtualUserSettings.setScreenWidth(settings.screenWidth)
            VirtualUserSettings.setScreenHeight(settings.screenHeight)
            VirtualUserSettings.setScreenDensityDpi(settings.screenDensityDpi)
            // /sys MAC (Patch 17): point the sysfs file at a fake one
            // holding this user's MAC, so a direct file read gets the
            // profile MAC, not the phone's real wlan0 address.
            redirectSysWlanMac(userId, settings)
            // Optional HTTP(S) proxy for this user. Only stacks that
            // honour the JVM proxy properties use it (HttpURLConnection,
            // OkHttp); WebView and raw sockets ignore it, and it needs a
            // proxy server of the user's own — nothing is proxied to a
            // built-in server.
            settings.proxyHost?.takeIf { it.isNotBlank() }?.let { host ->
                val port = settings.proxyPort ?: 8080
                System.setProperty("http.proxyHost", host)
                System.setProperty("http.proxyPort", port.toString())
                System.setProperty("https.proxyHost", host)
                System.setProperty("https.proxyPort", port.toString())
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Failed to apply user profile for user $userId", e)
        }
    }

    /**
     * Redirects /sys/class/net/wlan0/address at a fake file holding
     * this user's MAC (Patch 17). Pine Java hooks cannot intercept a
     * file read, but BlackBox's IO redirect can: the rule maps the
     * sysfs path to the fake file, and both the native open() hook
     * and the Java libcore hook consult the same rule list.
     * The fake file lives under the virtual root (…/blackbox/…),
     * which IOCore never redirects (any path containing "/blackbox/"
     * passes through unchanged), so the read reaches the fake file
     * instead of being redirected again. Best effort: if anything
     * here fails, the Pine NetworkInterface hook still fakes the MAC
     * for Java callers, and only a direct sysfs read would see the
     * real one.
     */
    private fun redirectSysWlanMac(userId: Int, settings: VirtualProfileStore.Settings) {
        try {
            val mac = settings.wifiMac?.takeIf { it.isNotBlank() }
                ?: VirtualUserSettings.DEFAULT_FAKE_MAC
            val fakeFile = File(BEnvironment.getUserDir(userId), "fake_sys_wlan0_address")
            fakeFile.parentFile?.mkdirs()
            fakeFile.writeText(mac.toLowerCase(Locale.US) + "\n")
            IOCore.get().addRedirect("/sys/class/net/wlan0/address", fakeFile.absolutePath)
        } catch (e: Throwable) {
            Log.w(TAG, "Failed to redirect /sys wlan MAC for user $userId", e)
        }
    }

    /**
     * Applies the user's language to the clone Application's resources
     * (so getString() returns that language), right after the
     * Application is created and before its onCreate runs. Best effort:
     * activities created later normally inherit this configuration, but
     * apps that re-read the system configuration can still fall back.
     */
    private fun applyLocaleToResources(application: Application?, userId: Int) {
        if (application == null) return
        try {
            val hostContext = BlackBoxCore.getContext() ?: return
            val tag = VirtualProfileStore.getSettings(hostContext, userId).languageTag
            if (tag.isNullOrBlank()) return
            val locale = Locale.forLanguageTag(tag)
            val config = Configuration(application.resources.configuration)
            config.setLocale(locale)
            @Suppress("DEPRECATION")
            application.resources.updateConfiguration(config, application.resources.displayMetrics)
        } catch (e: Throwable) {
            Log.w(TAG, "Failed to apply locale to app resources", e)
        }
    }

    fun attachBaseContext(context: Context) {
        BlackBoxCore.get().doAttachBaseContext(context, object : ClientConfiguration() {
            override fun getHostPackageName(): String {
                return context.packageName
            }

            override fun isHideRoot(): Boolean {
                return mHideRoot
            }

            override fun isHideXposed(): Boolean {
                return mHideXposed
            }

            override fun isEnableDaemonService(): Boolean {
                return mDaemonEnable
            }

            override fun requestInstallPackage(file: File?, userId: Int): Boolean {
                // Deliberately refused: installs requested from inside a clone are
                // not handled by CloneLab. Returning false tells the engine the
                // host did not handle the request, instead of silently pretending
                // the package was installed. See NOT_DONE.md.
                if (file == null || !file.isFile) {
                    return false
                }
                return false
            }
        })
    }

    fun doOnCreate(context: Context) {
        BlackBoxCore.get().doCreate()

    }


    companion object {

        val TAG: String = BlackBoxLoader::class.java.simpleName

    }

}