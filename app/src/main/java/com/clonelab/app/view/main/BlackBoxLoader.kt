package com.clonelab.app.view.main

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.util.Log
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.app.BActivityThread
import top.niunaijun.blackbox.app.HookHealth
import top.niunaijun.blackbox.app.LiveTrace
import top.niunaijun.blackbox.app.VirtualUserSettings
import top.niunaijun.blackbox.app.configuration.AppLifecycleCallback
import top.niunaijun.blackbox.fake.hook.ProxyHook
import top.niunaijun.blackbox.fake.frameworks.BLocationManager
import top.niunaijun.blackbox.entity.location.BLocation
import top.niunaijun.blackbox.app.configuration.ClientConfiguration
import top.niunaijun.blackbox.core.IOCore
import top.niunaijun.blackbox.core.NativeCore
import top.niunaijun.blackbox.core.env.BEnvironment
import top.niunaijun.blackbox.utils.GuestSafePrefs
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
    private var mDaemonEnable by AppSharedPreferenceDelegate(App.getContext(), true)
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
            // S1-D8: start from a clean holder — a recycled process
            // must never carry the previous user's settings — then
            // record which user this process is, and whether that
            // user has a profile at all, before loading any value.
            VirtualUserSettings.clear()
            VirtualUserSettings.setCurrentUserId(userId)
            val hostContext = BlackBoxCore.getContext() ?: return
            // Patch 146: identity salt first, before any
            // derived value can be read in this process.
            VirtualUserSettings.setIdentitySalt(
                VirtualProfileStore.identitySalt(hostContext, userId))
            val settings = VirtualProfileStore.getSettings(hostContext, userId)
            VirtualUserSettings.setHasProfile(settings.configured)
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
            // Patch 32: per-user fake-location coordinates into the
            // holder (null = the profile has no point — the
            // effective location then falls back to the profile
            // country's capital, or null when there is no country).
            // Without these, the clone-start seed below and the GPS
            // consistency helpers would never see the profile point.
            VirtualUserSettings.setLocationLatitude(settings.locationLatitude)
            VirtualUserSettings.setLocationLongitude(settings.locationLongitude)
            settings.androidId?.let { id ->
                VirtualUserSettings.setAndroidId(id)
            } ?: VirtualUserSettings.setAndroidId(null)
            // Patch 73: stored Firebase Installation ID (null =
            // the P72 derivation from the effective Android ID at
            // hook time). The holder validates it when the hook
            // reads it, so a bad stored value falls back instead
            // of being served.
            settings.firebaseId?.let { id ->
                VirtualUserSettings.setFirebaseId(id)
            } ?: VirtualUserSettings.setFirebaseId(null)
            // Patch 85: stored GAID (null = the P71 derivation
            // from the effective Android ID at hook time). The
            // holder validates it when the hook reads it, so a bad
            // stored value falls back instead of being served.
            settings.gaid?.let { id ->
                VirtualUserSettings.setGaid(id)
            } ?: VirtualUserSettings.setGaid(null)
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
            // Patch 22: operator-name override (null = the name for
            // the selected country from the operator table) and the
            // Wi-Fi scan networks override. A blank scan list means
            // "derive the country-coded per-user defaults", so the
            // parsed list is pushed as-is — empty included.
            settings.operatorName?.let { name ->
                VirtualUserSettings.setOperatorName(name)
            } ?: VirtualUserSettings.setOperatorName(null)
            VirtualUserSettings.setScanSsids(
                VirtualProfileStore.parseScanSsids(settings.scanSsids))
            // Patch 73: common-packages list into the holder
            // (stored list, or the built-in default when nothing
            // is stored) — IPackageManagerProxy fakes exactly
            // these packages as installed. One HookHealth row (OK
            // + count) and one LiveTrace line per clone start
            // prove the list was populated; both calls are safe
            // before HookHealth.begin (record buffers) and when
            // tracing is off (record is a no-op).
            val commonPackages = VirtualProfileStore.parseCommonPackages(settings.commonPackages)
            VirtualUserSettings.setCommonPackages(commonPackages)
            HookHealth.recordOk("fake.CommonPackages",
                "${commonPackages.size} common packages for user $userId")
            LiveTrace.record("Patch73.CommonPackages", "PROFILE",
                "${commonPackages.size} packages", true, "ok")
            // Patch 24: device-identity overrides (null = the
            // per-user derived value from the device table).
            // Same pattern as the operator name above — without
            // these, a hand-typed override would never reach the
            // clone process (the derived value would still apply).
            settings.model?.let { VirtualUserSettings.setModel(it) }
                ?: VirtualUserSettings.setModel(null)
            settings.brand?.let { VirtualUserSettings.setBrand(it) }
                ?: VirtualUserSettings.setBrand(null)
            settings.device?.let { VirtualUserSettings.setDevice(it) }
                ?: VirtualUserSettings.setDevice(null)
            settings.manufacturer?.let { VirtualUserSettings.setManufacturer(it) }
                ?: VirtualUserSettings.setManufacturer(null)
            settings.productName?.let { VirtualUserSettings.setProductName(it) }
                ?: VirtualUserSettings.setProductName(null)
            settings.buildId?.let { VirtualUserSettings.setBuildId(it) }
                ?: VirtualUserSettings.setBuildId(null)
            settings.fingerprint?.let { VirtualUserSettings.setFingerprint(it) }
                ?: VirtualUserSettings.setFingerprint(null)
            settings.serial?.let { VirtualUserSettings.setSerial(it) }
                ?: VirtualUserSettings.setSerial(null)
            settings.userAgent?.let { VirtualUserSettings.setUserAgent(it) }
                ?: VirtualUserSettings.setUserAgent(null)
            settings.widevineId?.let { id ->
                VirtualUserSettings.setWidevineId(id)
            } ?: VirtualUserSettings.setWidevineId(null)
            // Patch 27: the rest of the Widevine identity — same
            // pattern as the device id above (null = the per-user
            // derived value). Without these, a hand-typed override
            // would never reach the clone process.
            settings.systemId?.let { id ->
                VirtualUserSettings.setSystemId(id)
            } ?: VirtualUserSettings.setSystemId(null)
            settings.provisioningId?.let { id ->
                VirtualUserSettings.setProvisioningId(id)
            } ?: VirtualUserSettings.setProvisioningId(null)
            settings.serviceCertificate?.let { cert ->
                VirtualUserSettings.setServiceCertificate(cert)
            } ?: VirtualUserSettings.setServiceCertificate(null)
            settings.securityLevel?.let { level ->
                VirtualUserSettings.setSecurityLevel(level)
            } ?: VirtualUserSettings.setSecurityLevel(null)
            // Patch 30: C Lab camera/mic settings (null = the
            // documented defaults in VirtualUserSettings). The
            // fork's settings adapter reads these inside the clone
            // process — without these lines a saved camera choice
            // would never reach the clone.
            VirtualUserSettings.setCameraEnabled(settings.cameraEnabled)
            settings.cameraSourceType?.let { VirtualUserSettings.setCameraSourceType(it) }
                ?: VirtualUserSettings.setCameraSourceType(null)
            settings.cameraMediaPath?.let { VirtualUserSettings.setCameraMediaPath(it) }
                ?: VirtualUserSettings.setCameraMediaPath(null)
            VirtualUserSettings.setCameraRotation(settings.cameraRotation)
            VirtualUserSettings.setCameraMirror(settings.cameraMirror)
            settings.micSource?.let { VirtualUserSettings.setMicSource(it) }
                ?: VirtualUserSettings.setMicSource(null)
            settings.micAudioPath?.let { VirtualUserSettings.setMicAudioPath(it) }
                ?: VirtualUserSettings.setMicAudioPath(null)
            VirtualUserSettings.setMicLoop(settings.micLoop)
            settings.deviceName?.let { name ->
                VirtualUserSettings.setDeviceName(name)
            } ?: VirtualUserSettings.setDeviceName(null)
            settings.localIp?.let { ip ->
                VirtualUserSettings.setLocalIp(ip)
            } ?: VirtualUserSettings.setLocalIp(null)
            VirtualUserSettings.setScreenWidth(settings.screenWidth)
            VirtualUserSettings.setScreenHeight(settings.screenHeight)
            VirtualUserSettings.setScreenDensityDpi(settings.screenDensityDpi)
            // Patch 111 item 1: push the profile MAC bytes to the
            // native rewrite (ioctl/getifaddrs/netlink), the same
            // effectiveMacAddressBytesForInterface values the Java
            // hook and /sys redirects serve. Fail-open: a JNI
            // failure leaves native MAC reads real, nothing else
            // changes. IP addresses are never rewritten.
            try {
                NativeCore.setNativeMacProfile(
                    VirtualUserSettings.effectiveMacAddressBytesForInterface("wlan0"),
                    VirtualUserSettings.effectiveMacAddressBytesForInterface("p2p0"),
                    VirtualUserSettings.effectiveMacAddressBytesForInterface("eth0"))
            } catch (t: Throwable) {
                Log.w("BlackBoxLoader",
                    "setNativeMacProfile failed; native MAC stays real", t)
            }
            // /sys MAC (Patch 17/21) + /proc/net tables (Patch 21):
            // point the sysfs address files and the ARP/route tables
            // at fake files holding this user's values, so a direct
            // file read agrees with the Java APIs instead of showing
            // the phone's real addresses.
            redirectSysNetMacs(userId)
            redirectProcNetTables(userId, settings)
            // Patch 31: per-user proxy (host/port/user/pass/type/
            // country) into the holder FIRST — ProxyHook.install()
            // below reads it from there. Same pattern as the
            // device fields above: without these, a saved proxy
            // would never reach the clone process. The password is
            // passed only in memory, to the holder and the
            // authenticator — it is never logged anywhere.
            settings.proxyHost?.let { VirtualUserSettings.setProxyHost(it) }
                ?: VirtualUserSettings.setProxyHost(null)
            VirtualUserSettings.setProxyPort(settings.proxyPort)
            settings.proxyUser?.let { VirtualUserSettings.setProxyUser(it) }
                ?: VirtualUserSettings.setProxyUser(null)
            settings.proxyPass?.let { VirtualUserSettings.setProxyPass(it) }
                ?: VirtualUserSettings.setProxyPass(null)
            settings.proxyType?.let { VirtualUserSettings.setProxyType(it) }
                ?: VirtualUserSettings.setProxyType(null)
            settings.proxyCountry?.let { VirtualUserSettings.setProxyCountry(it) }
                ?: VirtualUserSettings.setProxyCountry(null)
            // Patch 31: per-process ProxySelector + Authenticator
            // (ProxyHook) — routes this clone's HttpURLConnection
            // and default-OkHttp traffic through the user's proxy,
            // with credentials for proxy challenges. Installs in
            // the clone process only (this runs in
            // beforeCreateApplication); a no-proxy user gets a
            // DIRECT selector, never the previous user's proxy.
            ProxyHook.install()
            // Optional HTTP(S)/SOCKS proxy for this user. The JVM
            // proxy system properties are belt-and-braces for
            // stacks that read them directly instead of asking the
            // ProxySelector (the selector above is the real
            // mechanism for HttpURLConnection/OkHttp; WebView has
            // its own override in WebViewUserAgentHook). HTTP type
            // sets http/https props, SOCKS type sets socks props —
            // never both at once. The else branch matters: a
            // recycled process must never keep the previous user's
            // proxy (Patch 24 — without the clear, a no-proxy user
            // could inherit the last user's proxy server).
            if (settings.proxyHost?.isNotBlank() == true) {
                val host = settings.proxyHost!!
                val port = settings.proxyPort ?: 8080
                if (VirtualUserSettings.proxyTypeIsSocks()) {
                    System.clearProperty("http.proxyHost")
                    System.clearProperty("http.proxyPort")
                    System.clearProperty("https.proxyHost")
                    System.clearProperty("https.proxyPort")
                    System.setProperty("socksProxyHost", host)
                    System.setProperty("socksProxyPort", port.toString())
                } else {
                    System.clearProperty("socksProxyHost")
                    System.clearProperty("socksProxyPort")
                    System.setProperty("http.proxyHost", host)
                    System.setProperty("http.proxyPort", port.toString())
                    System.setProperty("https.proxyHost", host)
                    System.setProperty("https.proxyPort", port.toString())
                }
            } else {
                System.clearProperty("http.proxyHost")
                System.clearProperty("http.proxyPort")
                System.clearProperty("https.proxyHost")
                System.clearProperty("https.proxyPort")
                System.clearProperty("socksProxyHost")
                System.clearProperty("socksProxyPort")
            }
            // Patch 32: seed the profile location into the fake
            // location service at clone start (see
            // seedProfileLocation below).
            seedProfileLocation(userId)
            // Patch 114 item 2: the holder is fully seeded only now.
            // Until this line, IConnectivityManagerProxy nulls the
            // transport WifiInfo instead of deriving an XX SSID
            // from the empty/half-seeded holder. Deliberately last
            // and inside the try: if any seeding above threw, the
            // flag stays false (clear() reset it) and transport info
            // stays nulled rather than half-profile. A user with no
            // profile record still reaches here — loaded, just
            // unconfigured — so derived fakes serve as before.
            VirtualUserSettings.setProfileLoaded(true)
        } catch (e: Throwable) {
            Log.w(TAG, "Failed to apply user profile for user $userId", e)
        }
    }

    /**
     * Patch 32 — GPS consistency: seed the profile location at
     * clone start.
     *
     * Gap it closes: the profile location (capital of the profile
     * country, or a map-picked point) was only applied at INSTALL
     * time (AppsRepository.applyUserDefaultLocation). An app
     * installed BEFORE the profile got a location, or a profile
     * whose country changed later, kept reporting the REAL GPS
     * from the ILocationManagerProxy (its pattern stayed
     * CLOSE_MODE with no stored location). Now every clone start
     * applies the effective profile location — stored point, else
     * the profile country's capital — through the SAME fake
     * location service the proxy already reads, so getLastKnown /
     * getCurrent / requestLocationUpdates all return it without
     * any change to the proxy itself.
     *
     * Guards (all load-bearing):
     * - No effective location (no country, no stored point) ->
     *   nothing to seed; the clone keeps real GPS unless the user
     *   set a per-app fake location (unchanged behaviour).
     * - Pattern is not CLOSE_MODE -> the user already chose
     *   (OWN/GLOBAL fake, or a per-app setting): never overwrite.
     * - A stored location already exists (getStoredLocation,
     *   ignoring the pattern) -> never re-enable. This is how a
     *   user's explicit OFF survives: disabling fake location
     *   sets CLOSE_MODE but LEAVES the stored point, so the next
     *   launch sees a stored location and does not re-seed.
     * Runs in the clone process (applyUserProfile); a recycled
     * process re-runs it, but the guards make it idempotent.
     * Best effort: any failure is logged, never thrown — a
     * seeding failure must never break clone startup.
     */
    private fun seedProfileLocation(userId: Int) {
        try {
            val latitude = VirtualUserSettings.effectiveLocationLatitude() ?: return
            val longitude = VirtualUserSettings.effectiveLocationLongitude() ?: return
            val pkg = BActivityThread.getAppPackageName() ?: return
            val locationManager = BLocationManager.get()
            if (locationManager.getPattern(userId, pkg) != BLocationManager.CLOSE_MODE) return
            if (locationManager.getStoredLocation(userId, pkg) != null) return
            locationManager.setLocation(userId, pkg, BLocation(latitude, longitude))
            locationManager.setPattern(userId, pkg, BLocationManager.OWN_MODE)
            AppLogger.success("FAKE_LOCATION", "Applied user $userId profile location to $pkg at clone start")
        } catch (e: Exception) {
            Log.w(TAG, "Could not seed profile location for user $userId", e)
        }
    }

    /**
     * Redirects /sys/class/net/<iface>/address for wlan0, wlan1,
     * p2p0 and eth0 at fake files holding the SAME per-interface MAC
     * the Pine NetworkInterface hook returns for that interface
     * (S1-D10). One shared derivation — VirtualUserSettings
     * .effectiveMacAddressBytesForInterface — is called here and in
     * the hook, so the file and the API can never disagree. An
     * interface the helper returns null for is left alone (it has
     * no hardware address to fake). The fake files live under the
     * virtual root (…/blackbox/…), which IOCore never redirects (any
     * path containing "/blackbox/" passes through unchanged), so the
     * read reaches the fake file instead of being redirected again.
     * Best effort: if anything here fails, the Pine hook still fakes
     * the MAC for Java callers, and only a direct sysfs read would
     * see the real one.
     */
    private fun redirectSysNetMacs(userId: Int) {
        for (iface in arrayOf("wlan0", "wlan1", "p2p0", "eth0")) {
            try {
                val macBytes = VirtualUserSettings.effectiveMacAddressBytesForInterface(iface)
                    ?: continue
                val fakeFile = File(BEnvironment.getUserDir(userId), "fake_sys_${iface}_address")
                fakeFile.parentFile?.mkdirs()
                fakeFile.writeText(macBytesToString(macBytes) + "\n")
                IOCore.get().addRedirect("/sys/class/net/$iface/address", fakeFile.absolutePath)
            } catch (e: Throwable) {
                Log.w(TAG, "Failed to redirect /sys $iface MAC for user $userId", e)
            }
        }
    }

    /** "aa:bb:cc:dd:ee:ff" for 6 MAC bytes (lower-case, like sysfs). */
    private fun macBytesToString(bytes: ByteArray): String {
        val sb = StringBuilder()
        for (i in bytes.indices) {
            if (i > 0) sb.append(':')
            sb.append(String.format(Locale.US, "%02x", bytes[i].toInt() and 0xff))
        }
        return sb.toString()
    }

    /**
     * Redirects /proc/net/arp and /proc/net/route at fake files
     * (S1-D10), so a direct read agrees with the faked WifiInfo:
     * the gateway is the profile local IP with its last octet
     * replaced by 1, and the gateway MAC is the profile/derived
     * wlan MAC — the same values the Pine hook and the /sys redirect
     * report. Minimal plausible content: the ARP table lists the
     * gateway on wlan0; the route table has the default route via
     * the gateway plus the local-subnet route.
     */
    private fun redirectProcNetTables(userId: Int, settings: VirtualProfileStore.Settings) {
        try {
            val localIp = VirtualUserSettings.effectiveLocalIp(settings.localIp)
            val gatewayIp = gatewayIpFor(localIp)
            val gatewayMac = macBytesToString(
                VirtualUserSettings.effectiveMacAddressBytesForInterface("wlan0")
                    ?: VirtualUserSettings.effectiveMacAddressBytes(VirtualUserSettings.getMacAddress()))
            val arpFile = File(BEnvironment.getUserDir(userId), "fake_proc_net_arp")
            arpFile.parentFile?.mkdirs()
            arpFile.writeText(
                "IP address       HW type     Flags       HW address            Mask     Device\n" +
                gatewayIp + "      0x1         0x2         " + gatewayMac + "     *        wlan0\n")
            IOCore.get().addRedirect("/proc/net/arp", arpFile.absolutePath)
            val routeFile = File(BEnvironment.getUserDir(userId), "fake_proc_net_route")
            routeFile.parentFile?.mkdirs()
            routeFile.writeText(
                "Iface\tDestination\tGateway \tFlags\tRefCnt\tUse\tMetric\tMask\t\tMTU\tWindow\tIRTT\n" +
                "wlan0\t00000000\t" + ipv4ToProcHex(gatewayIp) + "\t0003\t0\t0\t0\t00000000\t0\t0\t0\n" +
                "wlan0\t" + ipv4ToProcHex(subnetFor(localIp)) + "\t00000000\t0001\t0\t0\t0\t00FFFFFF\t0\t0\t0\n")
            IOCore.get().addRedirect("/proc/net/route", routeFile.absolutePath)
        } catch (e: Throwable) {
            Log.w(TAG, "Failed to redirect /proc/net tables for user $userId", e)
        }
    }

    /** Profile local IP with its last octet replaced by 1. */
    private fun gatewayIpFor(localIp: String): String {
        val parts = localIp.split(".")
        if (parts.size != 4) return "192.168.1.1"
        return parts[0] + "." + parts[1] + "." + parts[2] + ".1"
    }

    /** Profile local IP with its last octet replaced by 0 (the subnet). */
    private fun subnetFor(localIp: String): String {
        val parts = localIp.split(".")
        if (parts.size != 4) return "192.168.1.0"
        return parts[0] + "." + parts[1] + "." + parts[2] + ".0"
    }

    /**
     * An IPv4 address as /proc/net/route stores it: little-endian
     * hex, e.g. 192.168.1.1 -> "0101A8C0".
     */
    private fun ipv4ToProcHex(ip: String): String {
        val parts = ip.split(".")
        if (parts.size != 4) return "00000000"
        val octets = IntArray(4)
        for (i in 0..3) {
            octets[i] = parts[i].toIntOrNull() ?: return "00000000"
        }
        return String.format(Locale.US, "%02X%02X%02X%02X",
            octets[3], octets[2], octets[1], octets[0])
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
        // Patch 142: migrate settings + profile prefs to
        // device-protected storage while this process can still
        // read the credential-encrypted copies (host). Guest
        // processes cannot read credential prefs at all
        // (Diagnostics #17 crash), so migration must happen here,
        // before any guest starts. No-op once migrated; in a
        // guest process the locked read is caught inside.
        try {
            GuestSafePrefs.get(context, "AppSharedPreferenceDelegate")
            GuestSafePrefs.get(context, "virtual_profile_store")
        } catch (e: Throwable) {
            Log.w(TAG, "GuestSafePrefs warm-up failed", e)
        }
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