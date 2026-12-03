package com.clonelab.app.data.profile

import android.content.Context
import java.util.UUID

/**
 * Stores one stable identity per virtual user. The profileId is not a
 * device identifier and is never sent to the engine or to a cloned app.
 * Its one real job is backup ownership: an app-data backup is stamped
 * with the profileId of the virtual user it belongs to, and a restore
 * only accepts a backup whose stamp matches the current profileId.
 * Choosing "Fresh profile next install" regenerates the profileId, so
 * an old backup can no longer be restored into the fresh profile.
 * Older installs stored an extra "test_token" value that nothing used;
 * it is no longer written or read.
 */
object VirtualProfileStore {
    private const val PREFS = "virtual_profile_store"

    data class Profile(
        val userId: Int,
        val profileId: String,
        val createdAt: Long
    )

    /**
     * Settings the user chose for one virtual user: language, timezone,
     * country and a default fake location. Every field is nullable and
     * means "use the phone's system value" when null. [configured] is
     * true once the user has seen the profile screen (saved or skipped),
     * so the new-user prompt is not shown again for this user.
     */
    data class Settings(
        val userId: Int,
        val languageTag: String?,
        val timezoneId: String?,
        val countryCode: String?,
        val locationLatitude: Double?,
        val locationLongitude: Double?,
        val androidId: String?,
        val wifiMac: String?,
        val proxyHost: String?,
        val proxyPort: Int?,
        val imei: String?,
        val meid: String?,
        val imsi: String?,
        val phoneNumber: String?,
        val wifiSsid: String?,
        val widevineId: String?,
        val deviceName: String?,
        val localIp: String?,
        val screenWidth: Int?,
        val screenHeight: Int?,
        val screenDensityDpi: Int?,
        val configured: Boolean,
        // Patch 22: operator name override (null = the name for the
        // selected country from the operator table) and the Wi-Fi
        // scan networks override as one comma-separated string
        // (null/blank = country-coded per-user defaults are derived).
        val operatorName: String? = null,
        val scanSsids: String? = null,
        // Patch 24: device-identity overrides (null = the per-user
        // derived value from VirtualUserSettings' device table).
        // A model has no country of its own, so these are not
        // country-shaped — a country pick only fills them while
        // empty (or re-rolls a value that still holds a table
        // entry), and a hand-typed value is never overwritten.
        val model: String? = null,
        val brand: String? = null,
        val device: String? = null,
        val manufacturer: String? = null,
        val productName: String? = null,
        val buildId: String? = null,
        val fingerprint: String? = null,
        val serial: String? = null,
        // Patch 24 (coordinator): whole-UA override (null = the UA
        // is built from the device fields above, so editing the
        // model changes it; a stored UA wins outright).
        val userAgent: String? = null,
        // Patch 27: Widevine systemId / provisioning / service
        // certificate / security level overrides (null = the
        // per-user derived value from VirtualUserSettings).
        // systemId is a small DECIMAL string (the old 32-hex
        // format was wrong — real devices report a small decimal
        // like 26759); provisioning and the service certificate
        // are 32-hex; securityLevel is "L1" or "L3". A stored
        // value wins when valid, else the derived value applies.
        val systemId: String? = null,
        val provisioningId: String? = null,
        val serviceCertificate: String? = null,
        val securityLevel: String? = null
    )

    /** Read-only: never creates a profile and never writes. Safe to call
     * from a virtual-app process (same UID, same prefs file). */
    @Synchronized
    fun getSettings(context: Context, userId: Int): Settings {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "user_$userId"
        // The two coordinates are returned only together, and only
        // when both parse to finite numbers: a stored NaN, Infinity
        // or one-sided value means "no location", never a half or
        // unusable coordinate (toDoubleOrNull accepts "NaN" and
        // "Infinity", so the finite check is load-bearing here).
        val latitude = prefs.getString("${key}_loc_lat", null)?.toDoubleOrNull()
        val longitude = prefs.getString("${key}_loc_lng", null)?.toDoubleOrNull()
        val hasLocation = latitude != null && longitude != null &&
            !latitude.isNaN() && !latitude.isInfinite() &&
            !longitude.isNaN() && !longitude.isInfinite()
        return Settings(
            userId = userId,
            languageTag = prefs.getString("${key}_language", null)?.takeIf { it.isNotBlank() },
            timezoneId = prefs.getString("${key}_timezone", null)?.takeIf { it.isNotBlank() },
            countryCode = prefs.getString("${key}_country", null)?.takeIf { it.isNotBlank() },
            locationLatitude = if (hasLocation) latitude else null,
            locationLongitude = if (hasLocation) longitude else null,
            androidId = prefs.getString("${key}_android_id", null)?.takeIf { it.isNotBlank() },
            wifiMac = prefs.getString("${key}_wifi_mac", null)?.takeIf { it.isNotBlank() },
            imei = prefs.getString("${key}_imei", null)?.takeIf { it.isNotBlank() },
            meid = prefs.getString("${key}_meid", null)?.takeIf { it.isNotBlank() },
            imsi = prefs.getString("${key}_imsi", null)?.takeIf { it.isNotBlank() },
            phoneNumber = prefs.getString("${key}_phone", null)?.takeIf { it.isNotBlank() },
            wifiSsid = prefs.getString("${key}_wifi_ssid", null)?.takeIf { it.isNotBlank() },
            widevineId = prefs.getString("${key}_widevine_id", null)?.takeIf { it.isNotBlank() },
            deviceName = prefs.getString("${key}_device_name", null)?.takeIf { it.isNotBlank() },
            localIp = prefs.getString("${key}_local_ip", null)?.takeIf { it.isNotBlank() },
            screenWidth = prefs.getInt("${key}_screen_w", -1).takeIf { it > 0 },
            screenHeight = prefs.getInt("${key}_screen_h", -1).takeIf { it > 0 },
            screenDensityDpi = prefs.getInt("${key}_screen_dpi", -1).takeIf { it > 0 },
            proxyHost = prefs.getString("${key}_proxy_host", null)?.takeIf { it.isNotBlank() },
            proxyPort = prefs.getInt("${key}_proxy_port", -1).takeIf { it in 1..65535 },
            configured = prefs.getBoolean("${key}_configured", false),
            operatorName = prefs.getString("${key}_operator_name", null)?.takeIf { it.isNotBlank() },
            scanSsids = prefs.getString("${key}_scan_ssids", null)?.takeIf { it.isNotBlank() },
            model = prefs.getString("${key}_device_model", null)?.takeIf { it.isNotBlank() },
            brand = prefs.getString("${key}_device_brand", null)?.takeIf { it.isNotBlank() },
            device = prefs.getString("${key}_device_codename", null)?.takeIf { it.isNotBlank() },
            manufacturer = prefs.getString("${key}_device_manufacturer", null)?.takeIf { it.isNotBlank() },
            productName = prefs.getString("${key}_device_product", null)?.takeIf { it.isNotBlank() },
            buildId = prefs.getString("${key}_device_build_id", null)?.takeIf { it.isNotBlank() },
            fingerprint = prefs.getString("${key}_device_fingerprint", null)?.takeIf { it.isNotBlank() },
            serial = prefs.getString("${key}_device_serial", null)?.takeIf { it.isNotBlank() },
            userAgent = prefs.getString("${key}_device_user_agent", null)?.takeIf { it.isNotBlank() },
            systemId = prefs.getString("${key}_widevine_system_id", null)?.takeIf { it.isNotBlank() },
            provisioningId = prefs.getString("${key}_widevine_provisioning_id", null)?.takeIf { it.isNotBlank() },
            serviceCertificate = prefs.getString("${key}_widevine_service_cert", null)?.takeIf { it.isNotBlank() },
            securityLevel = prefs.getString("${key}_widevine_security_level", null)?.takeIf { it.isNotBlank() }
        )
    }

    /**
     * Parses a comma-separated scan-networks field into the SSID list
     * the engine takes: split on commas, trim each entry, drop
     * empties and duplicates (keeping first-seen order). A null or
     * blank value parses to an empty list, which means "derive the
     * country-coded per-user defaults" — never an empty scan.
     */
    fun parseScanSsids(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val seen = LinkedHashSet<String>()
        for (part in raw.split(",")) {
            val ssid = part.trim()
            if (ssid.isNotEmpty()) seen.add(ssid)
        }
        return seen.toList()
    }

    @Synchronized
    fun saveSettings(context: Context, settings: Settings): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "user_${settings.userId}"
        val edit = prefs.edit()
            .putBoolean("${key}_configured", settings.configured)
        if (settings.languageTag.isNullOrBlank()) edit.remove("${key}_language")
        else edit.putString("${key}_language", settings.languageTag)
        if (settings.timezoneId.isNullOrBlank()) edit.remove("${key}_timezone")
        else edit.putString("${key}_timezone", settings.timezoneId)
        if (settings.countryCode.isNullOrBlank()) edit.remove("${key}_country")
        else edit.putString("${key}_country", settings.countryCode)
        if (settings.locationLatitude == null || settings.locationLongitude == null) {
            edit.remove("${key}_loc_lat").remove("${key}_loc_lng")
        } else {
            edit.putString("${key}_loc_lat", settings.locationLatitude.toString())
            edit.putString("${key}_loc_lng", settings.locationLongitude.toString())
        }
        if (settings.androidId.isNullOrBlank()) edit.remove("${key}_android_id")
        else edit.putString("${key}_android_id", settings.androidId)
        if (settings.wifiMac.isNullOrBlank()) edit.remove("${key}_wifi_mac")
        else edit.putString("${key}_wifi_mac", settings.wifiMac)
        if (settings.proxyHost.isNullOrBlank()) edit.remove("${key}_proxy_host")
        else edit.putString("${key}_proxy_host", settings.proxyHost)
        // An out-of-range port is dropped, not stored: getSettings
        // would silently drop it on read, so storing it would only
        // pretend a proxy port was saved.
        if (settings.proxyPort == null || settings.proxyPort !in 1..65535) edit.remove("${key}_proxy_port")
        else edit.putInt("${key}_proxy_port", settings.proxyPort)
        if (settings.imei.isNullOrBlank()) edit.remove("${key}_imei")
        else edit.putString("${key}_imei", settings.imei)
        if (settings.meid.isNullOrBlank()) edit.remove("${key}_meid")
        else edit.putString("${key}_meid", settings.meid)
        if (settings.imsi.isNullOrBlank()) edit.remove("${key}_imsi")
        else edit.putString("${key}_imsi", settings.imsi)
        if (settings.phoneNumber.isNullOrBlank()) edit.remove("${key}_phone")
        else edit.putString("${key}_phone", settings.phoneNumber)
        if (settings.wifiSsid.isNullOrBlank()) edit.remove("${key}_wifi_ssid")
        else edit.putString("${key}_wifi_ssid", settings.wifiSsid)
        if (settings.widevineId.isNullOrBlank()) edit.remove("${key}_widevine_id")
        else edit.putString("${key}_widevine_id", settings.widevineId)
        if (settings.deviceName.isNullOrBlank()) edit.remove("${key}_device_name")
        else edit.putString("${key}_device_name", settings.deviceName)
        if (settings.localIp.isNullOrBlank()) edit.remove("${key}_local_ip")
        else edit.putString("${key}_local_ip", settings.localIp)
        if (settings.operatorName.isNullOrBlank()) edit.remove("${key}_operator_name")
        else edit.putString("${key}_operator_name", settings.operatorName)
        if (settings.scanSsids.isNullOrBlank()) edit.remove("${key}_scan_ssids")
        else edit.putString("${key}_scan_ssids", settings.scanSsids)
        // Patch 24: device-identity overrides, same blank-removes rule.
        if (settings.model.isNullOrBlank()) edit.remove("${key}_device_model")
        else edit.putString("${key}_device_model", settings.model)
        if (settings.brand.isNullOrBlank()) edit.remove("${key}_device_brand")
        else edit.putString("${key}_device_brand", settings.brand)
        if (settings.device.isNullOrBlank()) edit.remove("${key}_device_codename")
        else edit.putString("${key}_device_codename", settings.device)
        if (settings.manufacturer.isNullOrBlank()) edit.remove("${key}_device_manufacturer")
        else edit.putString("${key}_device_manufacturer", settings.manufacturer)
        if (settings.productName.isNullOrBlank()) edit.remove("${key}_device_product")
        else edit.putString("${key}_device_product", settings.productName)
        if (settings.buildId.isNullOrBlank()) edit.remove("${key}_device_build_id")
        else edit.putString("${key}_device_build_id", settings.buildId)
        if (settings.fingerprint.isNullOrBlank()) edit.remove("${key}_device_fingerprint")
        else edit.putString("${key}_device_fingerprint", settings.fingerprint)
        if (settings.serial.isNullOrBlank()) edit.remove("${key}_device_serial")
        else edit.putString("${key}_device_serial", settings.serial)
        if (settings.userAgent.isNullOrBlank()) edit.remove("${key}_device_user_agent")
        else edit.putString("${key}_device_user_agent", settings.userAgent)
        // Patch 27: Widevine systemId / provisioning / service
        // certificate / security level, same blank-removes rule.
        if (settings.systemId.isNullOrBlank()) edit.remove("${key}_widevine_system_id")
        else edit.putString("${key}_widevine_system_id", settings.systemId)
        if (settings.provisioningId.isNullOrBlank()) edit.remove("${key}_widevine_provisioning_id")
        else edit.putString("${key}_widevine_provisioning_id", settings.provisioningId)
        if (settings.serviceCertificate.isNullOrBlank()) edit.remove("${key}_widevine_service_cert")
        else edit.putString("${key}_widevine_service_cert", settings.serviceCertificate)
        if (settings.securityLevel.isNullOrBlank()) edit.remove("${key}_widevine_security_level")
        else edit.putString("${key}_widevine_security_level", settings.securityLevel)
        if (settings.screenWidth == null || settings.screenHeight == null || settings.screenDensityDpi == null) {
            edit.remove("${key}_screen_w").remove("${key}_screen_h").remove("${key}_screen_dpi")
        } else {
            edit.putInt("${key}_screen_w", settings.screenWidth)
            edit.putInt("${key}_screen_h", settings.screenHeight)
            edit.putInt("${key}_screen_dpi", settings.screenDensityDpi)
        }
        return edit.commit()
    }

    @Synchronized
    fun getOrCreate(context: Context, userId: Int): Profile {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "user_$userId"
        val profileId = prefs.getString("${key}_profile_id", null) ?: UUID.randomUUID().toString()
        val created = prefs.getLong("${key}_created_at", 0L).let { if (it == 0L) System.currentTimeMillis() else it }
        val saved = prefs.edit()
            .putString("${key}_profile_id", profileId)
            .putLong("${key}_created_at", created)
            .remove("${key}_test_token")
            .commit()
        check(saved) { "Unable to persist virtual profile metadata" }
        return Profile(userId, profileId, created)
    }

    @Synchronized
    fun createFresh(context: Context, userId: Int): Profile {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "user_$userId"
        val now = System.currentTimeMillis()
        val profile = Profile(userId, UUID.randomUUID().toString(), now)
        val saved = prefs.edit()
            .putString("${key}_profile_id", profile.profileId)
            .putLong("${key}_created_at", now)
            .remove("${key}_test_token")
            .commit()
        check(saved) { "Unable to persist fresh virtual profile metadata" }
        return profile
    }
}
