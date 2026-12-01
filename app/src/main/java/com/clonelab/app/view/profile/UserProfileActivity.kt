package com.clonelab.app.view.profile

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.ArrayAdapter
import androidx.activity.result.contract.ActivityResultContracts
import top.niunaijun.blackbox.entity.location.BLocation
import com.clonelab.app.R
import com.clonelab.app.data.FakeLocationRepository
import com.clonelab.app.data.profile.VirtualProfileStore
import com.clonelab.app.databinding.ActivityUserProfileBinding
import com.clonelab.app.util.inflate
import com.clonelab.app.util.toast
import com.clonelab.app.view.base.LoadingActivity
import com.clonelab.app.view.fake.FollowMyLocationOverlay
import java.util.TimeZone

/**
 * Per-virtual-user profile: language, timezone, country, a default fake
 * location, a custom Android ID, a custom Wi-Fi MAC, an optional
 * HTTP(S) proxy, a custom IMEI / MEID / IMSI, a phone number and a
 * Wi-Fi network name. Nothing here is fixed: every field can be set,
 * changed or cleared from this screen, and an empty field means "use
 * the default" (the phone's own value, or the built-in fake value).
 *
 * One profile per user: every app cloned into this user gets the same
 * profile, and editing the profile changes it for all of them.
 * Language/timezone/country/Android ID/MAC/proxy/IMEI/MEID/IMSI/phone
 * number/SSID are applied when the clone's process starts
 * (BlackBoxLoader), so a running clone picks them up the next time it
 * starts; the default location is applied at install time
 * (AppsRepository) and, when it changes, re-applied to apps still on
 * the old default (FakeLocationRepository).
 * The device model is deliberately NOT here — per-clone model is not
 * supported (see NOT_DONE.md).
 */
class UserProfileActivity : LoadingActivity() {

    private val viewBinding: ActivityUserProfileBinding by inflate()

    private var pendingLatitude: Double? = null
    private var pendingLongitude: Double? = null

    private val languageOptions = listOf(
        null to "System default",
        "en" to "English",
        "bn" to "বাংলা",
        "es" to "Español",
        "fr" to "Français",
        "hi" to "हिन्दी",
        "ar" to "العربية",
        "pt" to "Português",
        "ru" to "Русский",
        "de" to "Deutsch",
        "it" to "Italiano",
        "id" to "Bahasa Indonesia",
        "tr" to "Türkçe",
        "ur" to "اردو",
        "zh" to "中文"
    )

    private val timezoneOptions: List<Pair<String?, String>> by lazy {
        val zones = listOf(
            "Asia/Dhaka", "Asia/Kolkata", "Asia/Karachi", "Asia/Dubai",
            "Asia/Singapore", "Asia/Shanghai", "Asia/Tokyo", "Asia/Seoul",
            "Asia/Jakarta", "Asia/Bangkok", "Asia/Tehran", "Asia/Istanbul",
            "Europe/London", "Europe/Helsinki", "Europe/Berlin", "Europe/Paris",
            "Europe/Moscow", "Europe/Kyiv", "Africa/Cairo", "Africa/Lagos",
            "America/New_York", "America/Chicago", "America/Denver",
            "America/Los_Angeles", "America/Sao_Paulo", "America/Mexico_City",
            "Australia/Sydney", "Pacific/Auckland", "UTC"
        )
        listOf(null to getString(R.string.user_profile_system_default)) +
            zones.map { zoneId -> zoneId to "$zoneId (${utcOffsetLabel(zoneId)})" }
    }

    private val countryOptions = listOf(
        null to "System default",
        "BD" to "Bangladesh (BD)",
        "IN" to "India (IN)",
        "PK" to "Pakistan (PK)",
        "FI" to "Finland (FI)",
        "GB" to "United Kingdom (GB)",
        "US" to "United States (US)",
        "DE" to "Germany (DE)",
        "FR" to "France (FR)",
        "ES" to "Spain (ES)",
        "IT" to "Italy (IT)",
        "NL" to "Netherlands (NL)",
        "SE" to "Sweden (SE)",
        "NO" to "Norway (NO)",
        "DK" to "Denmark (DK)",
        "RU" to "Russia (RU)",
        "UA" to "Ukraine (UA)",
        "TR" to "Turkey (TR)",
        "SA" to "Saudi Arabia (SA)",
        "AE" to "UAE (AE)",
        "EG" to "Egypt (EG)",
        "NG" to "Nigeria (NG)",
        "BR" to "Brazil (BR)",
        "MX" to "Mexico (MX)",
        "CA" to "Canada (CA)",
        "AU" to "Australia (AU)",
        "JP" to "Japan (JP)",
        "KR" to "South Korea (KR)",
        "CN" to "China (CN)",
        "ID" to "Indonesia (ID)",
        "MY" to "Malaysia (MY)",
        "TH" to "Thailand (TH)",
        "VN" to "Vietnam (VN)",
        "PH" to "Philippines (PH)"
    )

    private val locationResult =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode == Activity.RESULT_OK) {
                it.data?.let { data ->
                    pendingLatitude = data.getDoubleExtra("latitude", 0.0)
                    pendingLongitude = data.getDoubleExtra("longitude", 0.0)
                    updateLocationText()
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(viewBinding.root)
        initToolbar(viewBinding.toolbarLayout.toolbar, R.string.user_profile, true)
        viewBinding.toolbarLayout.toolbar.subtitle =
            getString(R.string.virtual_profile_title, currentUserID())

        setupSpinner(viewBinding.languageSpinner, languageOptions.map { it.second })
        setupSpinner(viewBinding.timezoneSpinner, timezoneOptions.map { it.second })
        setupSpinner(viewBinding.countrySpinner, countryOptions.map { it.second })

        val settings = VirtualProfileStore.getSettings(this, currentUserID())
        viewBinding.languageSpinner.setSelection(indexOf(languageOptions, settings.languageTag))
        viewBinding.timezoneSpinner.setSelection(indexOf(timezoneOptions, settings.timezoneId))
        viewBinding.countrySpinner.setSelection(indexOf(countryOptions, settings.countryCode))
        pendingLatitude = settings.locationLatitude
        pendingLongitude = settings.locationLongitude
        updateLocationText()
        viewBinding.androidIdEdit.setText(settings.androidId ?: "")
        viewBinding.wifiMacEdit.setText(settings.wifiMac ?: "")
        viewBinding.proxyHostEdit.setText(settings.proxyHost ?: "")
        viewBinding.proxyPortEdit.setText(settings.proxyPort?.toString() ?: "")
        viewBinding.generateAndroidIdButton.setOnClickListener {
            viewBinding.androidIdEdit.setText(generateAndroidId())
        }
        viewBinding.generateMacButton.setOnClickListener {
            viewBinding.wifiMacEdit.setText(generateMac())
        }
        viewBinding.imeiEdit.setText(settings.imei ?: "")
        viewBinding.generateImeiButton.setOnClickListener {
            viewBinding.imeiEdit.setText(generateImei())
        }
        viewBinding.meidEdit.setText(settings.meid ?: "")
        viewBinding.generateMeidButton.setOnClickListener {
            viewBinding.meidEdit.setText(generateMeid())
        }
        viewBinding.imsiEdit.setText(settings.imsi ?: "")
        viewBinding.generateImsiButton.setOnClickListener {
            viewBinding.imsiEdit.setText(generateImsi())
        }
        viewBinding.phoneNumberEdit.setText(settings.phoneNumber ?: "")
        viewBinding.wifiSsidEdit.setText(settings.wifiSsid ?: "")

        viewBinding.chooseLocationButton.setOnClickListener { openMapPicker() }
        viewBinding.clearLocationButton.setOnClickListener {
            pendingLatitude = null
            pendingLongitude = null
            updateLocationText()
        }
        viewBinding.saveButton.setOnClickListener { saveAndFinish() }
        viewBinding.skipButton.setOnClickListener { skipAndFinish() }
        viewBinding.resetButton.setOnClickListener {
            viewBinding.languageSpinner.setSelection(0)
            viewBinding.timezoneSpinner.setSelection(0)
            viewBinding.countrySpinner.setSelection(0)
            pendingLatitude = null
            pendingLongitude = null
            updateLocationText()
            viewBinding.androidIdEdit.setText("")
            viewBinding.wifiMacEdit.setText("")
            viewBinding.proxyHostEdit.setText("")
            viewBinding.proxyPortEdit.setText("")
            viewBinding.imeiEdit.setText("")
            viewBinding.meidEdit.setText("")
            viewBinding.imsiEdit.setText("")
            viewBinding.phoneNumberEdit.setText("")
            viewBinding.wifiSsidEdit.setText("")
        }
    }

    private fun setupSpinner(
        spinner: android.widget.Spinner,
        displayValues: List<String>
    ) {
        spinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            displayValues
        ).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
    }

    private fun indexOf(options: List<Pair<String?, String>>, value: String?): Int {
        val index = options.indexOfFirst { it.first == value }
        return if (index >= 0) index else 0
    }

    private fun utcOffsetLabel(zoneId: String): String {
        val offsetMs = TimeZone.getTimeZone(zoneId).getOffset(System.currentTimeMillis())
        val sign = if (offsetMs < 0) "-" else "+"
        val abs = kotlin.math.abs(offsetMs)
        val hours = abs / 3600000
        val minutes = (abs % 3600000) / 60000
        return "UTC$sign%02d:%02d".format(hours, minutes)
    }

    private fun updateLocationText() {
        val latitude = pendingLatitude
        val longitude = pendingLongitude
        viewBinding.locationText.text = if (latitude != null && longitude != null) {
            getString(R.string.user_profile_location_set, latitude.toString(), longitude.toString())
        } else {
            getString(R.string.user_profile_location_not_set)
        }
    }

    private fun openMapPicker() {
        val intent = Intent(this, FollowMyLocationOverlay::class.java)
        val latitude = pendingLatitude
        val longitude = pendingLongitude
        if (latitude != null && longitude != null) {
            intent.putExtra("location", BLocation(latitude, longitude))
        }
        locationResult.launch(intent)
    }

    private fun selectedLanguage(): String? =
        languageOptions[viewBinding.languageSpinner.selectedItemPosition].first

    private fun selectedTimezone(): String? =
        timezoneOptions[viewBinding.timezoneSpinner.selectedItemPosition].first

    private fun selectedCountry(): String? =
        countryOptions[viewBinding.countrySpinner.selectedItemPosition].first

    private fun generateAndroidId(): String {
        val bytes = ByteArray(8)
        java.security.SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun generateMac(): String {
        val bytes = ByteArray(6)
        java.security.SecureRandom().nextBytes(bytes)
        // Locally administered, unicast: second hex digit is 2, 6, A or E.
        bytes[0] = (bytes[0].toInt() and 0xFE or 0x02).toByte()
        return bytes.joinToString(":") { "%02x".format(it) }
    }

    /** 15 digits with a valid Luhn check digit. */
    private fun generateImei(): String {
        val random = java.security.SecureRandom()
        val digits = IntArray(14) { random.nextInt(10) }
        var sum = 0
        for (i in digits.indices) {
            var d = digits[i]
            // The 14 digits will sit at indices 0..13 of the final
            // 15-digit IMEI; validation doubles the odd indices
            // (1, 3, 5, ...), so the check digit is computed the
            // same way here.
            if (i % 2 == 1) {
                d *= 2
                if (d > 9) d -= 9
            }
            sum += d
        }
        val check = (10 - sum % 10) % 10
        return digits.joinToString("") + check
    }

    /** 14 hex characters. */
    private fun generateMeid(): String {
        val bytes = ByteArray(7)
        java.security.SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /** 15 digits; the first is never zero. */
    private fun generateImsi(): String {
        val random = java.security.SecureRandom()
        val digits = IntArray(15) { random.nextInt(10) }
        if (digits[0] == 0) digits[0] = 1 + random.nextInt(9)
        return digits.joinToString("")
    }

    private fun isValidImei(imei: String): Boolean {
        if (!imei.matches(Regex("[0-9]{15}"))) return false
        var sum = 0
        for (i in imei.indices) {
            var d = imei[i] - '0'
            // Double digits at positions 2, 4, ... from the right
            // (indices 1, 3, 5, ... of the 15-digit string).
            if (i % 2 == 1) {
                d *= 2
                if (d > 9) d -= 9
            }
            sum += d
        }
        return sum % 10 == 0
    }

    private fun saveAndFinish() {
        val androidId = viewBinding.androidIdEdit.text.toString().trim().toLowerCase()
        if (androidId.isNotEmpty() && !androidId.matches(Regex("[0-9a-f]{16}"))) {
            toast(R.string.user_profile_invalid_android_id)
            return
        }
        val wifiMac = viewBinding.wifiMacEdit.text.toString().trim().toLowerCase()
        if (wifiMac.isNotEmpty() && !wifiMac.matches(Regex("([0-9a-f]{2}:){5}[0-9a-f]{2}"))) {
            toast(R.string.user_profile_invalid_mac)
            return
        }
        val imei = viewBinding.imeiEdit.text.toString().trim()
        if (imei.isNotEmpty() && !isValidImei(imei)) {
            toast(R.string.user_profile_invalid_imei)
            return
        }
        val meid = viewBinding.meidEdit.text.toString().trim().toLowerCase()
        if (meid.isNotEmpty() && !meid.matches(Regex("[0-9a-f]{14}"))) {
            toast(R.string.user_profile_invalid_meid)
            return
        }
        val imsi = viewBinding.imsiEdit.text.toString().trim()
        if (imsi.isNotEmpty() && !imsi.matches(Regex("[0-9]{15}"))) {
            toast(R.string.user_profile_invalid_imsi)
            return
        }
        val phoneNumber = viewBinding.phoneNumberEdit.text.toString()
            .trim().replace(" ", "").replace("-", "")
        if (phoneNumber.isNotEmpty() && !phoneNumber.matches(Regex("\\+?[0-9]{7,15}"))) {
            toast(R.string.user_profile_invalid_phone_number)
            return
        }
        val wifiSsid = viewBinding.wifiSsidEdit.text.toString().trim()
        if (wifiSsid.length > 32) {
            toast(R.string.user_profile_invalid_wifi_ssid)
            return
        }
        val proxyHost = viewBinding.proxyHostEdit.text.toString().trim()
        val proxyPortText = viewBinding.proxyPortEdit.text.toString().trim()
        val proxyPort = proxyPortText.toIntOrNull()
        if (proxyHost.isEmpty() && proxyPortText.isNotEmpty()) {
            toast(R.string.user_profile_invalid_proxy)
            return
        }
        if (proxyPortText.isNotEmpty() && (proxyPort == null || proxyPort !in 1..65535)) {
            toast(R.string.user_profile_invalid_proxy)
            return
        }
        val settings = VirtualProfileStore.Settings(
            userId = currentUserID(),
            languageTag = selectedLanguage(),
            timezoneId = selectedTimezone(),
            countryCode = selectedCountry(),
            locationLatitude = pendingLatitude,
            locationLongitude = pendingLongitude,
            androidId = androidId.ifEmpty { null },
            wifiMac = wifiMac.ifEmpty { null },
            proxyHost = proxyHost.ifEmpty { null },
            proxyPort = if (proxyHost.isEmpty()) null else (proxyPort ?: 8080),
            imei = imei.ifEmpty { null },
            meid = meid.ifEmpty { null },
            imsi = imsi.ifEmpty { null },
            phoneNumber = phoneNumber.ifEmpty { null },
            wifiSsid = wifiSsid.ifEmpty { null },
            configured = true
        )
        // The old default location, so apps still on it can be moved to
        // the new one below. Read before saving, when it is still old.
        val oldSettings = VirtualProfileStore.getSettings(this, currentUserID())
        if (VirtualProfileStore.saveSettings(this, settings)) {
            // A changed default location reaches apps already installed
            // in this user, not just apps installed later. Apps with
            // their own location, or with location off, are untouched.
            FakeLocationRepository().applyDefaultLocationToUser(
                currentUserID(),
                oldSettings.locationLatitude, oldSettings.locationLongitude,
                settings.locationLatitude, settings.locationLongitude
            )
            toast(R.string.user_profile_saved)
            val result = Intent().putExtra(EXTRA_USER_ID, currentUserID())
            setResult(Activity.RESULT_OK, result)
            finish()
        } else {
            toast(R.string.user_profile_save_failed)
        }
    }

    private fun skipAndFinish() {
        // Keep whatever is already stored, only mark the profile as seen
        // so the new-user prompt is not shown again for this user.
        val stored = VirtualProfileStore.getSettings(this, currentUserID())
        VirtualProfileStore.saveSettings(this, stored.copy(configured = true))
        val result = Intent().putExtra(EXTRA_USER_ID, currentUserID())
        setResult(Activity.RESULT_OK, result)
        finish()
    }

    companion object {
        const val EXTRA_USER_ID = "userID"

        fun start(activity: Activity, userId: Int) {
            val intent = Intent(activity, UserProfileActivity::class.java)
            intent.putExtra(EXTRA_USER_ID, userId)
            activity.startActivity(intent)
        }

        fun newIntent(context: Context, userId: Int): Intent =
            Intent(context, UserProfileActivity::class.java)
                .putExtra(EXTRA_USER_ID, userId)
    }
}
