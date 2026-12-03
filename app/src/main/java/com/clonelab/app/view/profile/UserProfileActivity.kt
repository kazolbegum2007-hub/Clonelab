package com.clonelab.app.view.profile

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import top.niunaijun.blackbox.entity.location.BLocation
import com.clonelab.app.R
import com.clonelab.app.data.FakeLocationRepository
import com.clonelab.app.data.profile.CLabInstaller
import com.clonelab.app.data.profile.CLabSettingsWriter
import com.clonelab.app.data.profile.VirtualProfileStore
import com.clonelab.app.databinding.ActivityUserProfileBinding
import com.clonelab.app.util.AppLogger
import com.clonelab.app.util.inflate
import com.clonelab.app.util.toast
import com.clonelab.app.view.base.LoadingActivity
import com.clonelab.app.view.fake.FollowMyLocationOverlay
import com.clonelab.app.view.xp.XpActivity
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.app.VirtualUserSettings
import top.niunaijun.blackbox.entity.pm.XposedConfig
import top.niunaijun.blackbox.fake.frameworks.BXposedManager
import java.util.TimeZone

/**
 * Per-virtual-user profile: language, timezone, country, a default fake
 * location, a custom Android ID, a custom Wi-Fi MAC, an optional
 * HTTP(S) proxy, a custom IMEI / MEID / IMSI, a phone number, a
 * Wi-Fi network name, a device name, a screen size, a local IP,
 * and a Widevine system ID / provisioning ID / service certificate
 * / security level.
 * Nothing here is fixed: every field can be set, changed or cleared
 * from this screen, and an empty field means "use the default" (the
 * phone's own value, or the built-in fake value).
 *
 * One profile per user: every app cloned into this user gets the same
 * profile, and editing the profile changes it for all of them.
 * Language/timezone/country/Android ID/MAC/proxy/IMEI/MEID/IMSI/phone
 * number/SSID/local IP are applied when the clone's process starts
 * (BlackBoxLoader), so a running clone picks them up the next time it
 * starts; the default location is applied at install time
 * (AppsRepository) and, when it changes, re-applied to apps still on
 * the old default (FakeLocationRepository).
 * Picking a country fills the country-specific fields for it
 * (language, timezone, phone number, IMSI, operator name, default
 * location) and generates any identity field still empty — Android ID,
 * MAC, IMEI, MEID, Widevine ID, Widevine system ID, provisioning ID,
 * service certificate and security level, device name, screen, local IP,
 * Wi-Fi name and the Wi-Fi scan networks. A field that already has a value
 * is never overwritten by a country pick, whether it was typed by hand
 * or filled by an earlier pick — except the four stored subscription
 * fields (phone number, IMSI, operator name, scan networks), which a
 * country change regenerates when they still hold a value an earlier
 * pick generated for the OLD country (see applyCountryDefaults); a
 * hand-typed value is never overwritten — clear it first to have it
 * filled again. Every field stays editable afterwards.
 *
 * Patch 24: the device identity (model, brand, device codename,
 * manufacturer, product, build id, fingerprint, serial) IS here now
 * — one fake device per user, picked from a small table of plausible
 * devices (VirtualUserSettings), editable with a Generate button per
 * field and one Generate button for the whole block, plus a read-only
 * summary that always shows the current getter values. A model has no
 * country of its own, so a country pick only fills empty device
 * fields — and on a country change re-rolls values that still hold a
 * table entry from an earlier pick (see regenerateStaleDeviceFields).
 * The WebView user agent has NO field here yet: it is built from the
 * fake model + language/country, so editing the model changes the UA
 * with it (Diagnostics shows it).
 *
 * Patch 22: the operator name, the Wi-Fi scan networks and a
 * read-only fake-SIM summary are added programmatically (the profile
 * layout has no views for them yet — see addPatch22ProfileFields):
 * the operator name is editable with a Generate button that takes the
 * name for the selected country from the operator table, the scan
 * networks are a comma-separated editable list (empty means the
 * country-coded per-user defaults are derived), and the fake-SIM
 * summary shows what clones report — subscription id 1 + userId,
 * SIM READY, ICCID, number and operator for the current field values.
 *
 * Patch 23: the fake-SIM summary gains a Generate button that
 * regenerates the phone number, IMSI and operator name for the
 * selected country (hand-typed values are kept — clear a field
 * first to regenerate it), and the summary always shows the
 * current values from VirtualUserSettings' getters (per-user
 * subscription id, SIM state, ICCID, number, operator, country
 * ISO). A country change regenerates the four stored subscription
 * fields only while they still hold an earlier pick's value for
 * the old country; the other country fields keep the Patch 22
 * fill-only-when-empty rule.
 *
 * Patch 24: the device-identity block (model, brand, device
 * codename, manufacturer, product, build id, fingerprint, serial)
 * is built programmatically in addPatch24DeviceFields, in the same
 * style as the Patch 22 fields — an editable field + a Generate
 * button each, a read-only summary that always shows the current
 * getter values, and one Generate button for the whole block. The
 * per-field Generate buttons pick from the device table (and keep
 * the block consistent where the model field already names a table
 * device); the block Generate button fills the whole block from one
 * random table row. A country pick fills empty device fields; a
 * country change re-rolls values that still hold a table entry.
 * No user-agent field: the UA is derived from the model, so it
 * follows the model field (see VirtualUserSettings).
 *
 * Patch 27: the rest of the Widevine identity is here now —
 * systemId (a small DECIMAL string, not 32-hex — the old format
 * was wrong), provisioningUniqueId and serviceCertificate (32 hex
 * each) and securityLevel ("L1"/"L3"). Each has an EditText +
 * Generate button in the layout, next to the Widevine device ID,
 * filled by a country pick only while empty and never overwriting
 * a hand-typed value. The systemId follows the model: a model
 * change (model Generate, block Generate, country-change re-roll,
 * or save with a hand-typed model) re-rolls a stored systemId
 * that still holds a device-table value to the new model's table
 * value (see rerollSystemIdForNewModel); a blank systemId needs
 * no re-roll — it auto-derives from the current model at runtime.
 * Country does not drive the systemId (a model has no country).
 */
class UserProfileActivity : LoadingActivity() {

    private val viewBinding: ActivityUserProfileBinding by inflate()

    private var pendingLatitude: Double? = null
    private var pendingLongitude: Double? = null

    // Patch 22 fields, built programmatically in
    // addPatch22ProfileFields (no layout views exist for them yet).
    private lateinit var operatorNameEdit: EditText
    private lateinit var scanSsidsEdit: EditText
    private lateinit var fakeSimText: TextView

    // Patch 24 fields, built programmatically in
    // addPatch24DeviceFields (no layout views exist for them yet).
    private lateinit var modelEdit: EditText
    private lateinit var brandEdit: EditText
    private lateinit var deviceEdit: EditText
    private lateinit var manufacturerEdit: EditText
    private lateinit var productNameEdit: EditText
    private lateinit var buildIdEdit: EditText
    private lateinit var fingerprintEdit: EditText
    private lateinit var serialEdit: EditText
    private lateinit var userAgentEdit: EditText
    private lateinit var deviceIdentityText: TextView

    // Patch 30 fields, built programmatically in
    // addPatch30CLabFields (no layout views exist for them yet).
    // Nullable, not lateinit: the section is only built when
    // Xposed is enabled AND the C Lab module is installed and
    // enabled — when it is not built, saveAndFinish keeps the
    // stored C Lab values instead of wiping them.
    private var cameraEnabledSwitch: Switch? = null
    private var cameraSourceSpinner: Spinner? = null
    private var cameraMediaEdit: EditText? = null
    private var cameraRotationSpinner: Spinner? = null
    private var cameraMirrorSwitch: Switch? = null
    private var micSourceSpinner: Spinner? = null
    private var micAudioEdit: EditText? = null
    private var micLoopSwitch: Switch? = null
    private var clabFieldsContainer: LinearLayout? = null
    private var clabScopeHint: TextView? = null
    private var clabMicHint: TextView? = null

    // Guards the country auto-fill: the spinner fires once when the
    // screen loads, and re-picking the same country must not refill.
    private var countrySpinnerReady = false
    private var lastAppliedCountry: String? = null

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

    private data class CountryDefaults(
        val languageTag: String,
        val timezoneId: String,
        val dialCode: String,
        val subscriberDigits: Int,
        val firstDigitMin: Int,
        val firstDigitMax: Int,
        val latitude: Double,
        val longitude: Double
    )

    // Per-country defaults used when the user picks a country: the
    // language and timezone for that country, the phone format (dial
    // code + how many digits, and what the first digit can be), and
    // the capital city's coordinates as the default fake location.
    // Timezones are the ones the timezone spinner offers; where the
    // exact zone is missing, the same-offset zone is used. Languages
    // fall back to English where the list has no matching language.
    private val countryDefaults = mapOf(
        "BD" to CountryDefaults("bn", "Asia/Dhaka", "880", 10, 1, 1, 23.8103, 90.4125),
        "IN" to CountryDefaults("hi", "Asia/Kolkata", "91", 10, 6, 9, 28.6139, 77.2090),
        "PK" to CountryDefaults("ur", "Asia/Karachi", "92", 10, 3, 3, 33.6844, 73.0479),
        "FI" to CountryDefaults("en", "Europe/Helsinki", "358", 9, 4, 5, 60.1699, 24.9384),
        "GB" to CountryDefaults("en", "Europe/London", "44", 10, 7, 7, 51.5074, -0.1278),
        "US" to CountryDefaults("en", "America/New_York", "1", 10, 2, 9, 38.9072, -77.0369),
        "DE" to CountryDefaults("de", "Europe/Berlin", "49", 10, 1, 1, 52.5200, 13.4050),
        "FR" to CountryDefaults("fr", "Europe/Paris", "33", 9, 6, 7, 48.8566, 2.3522),
        "ES" to CountryDefaults("es", "Europe/Paris", "34", 9, 6, 6, 40.4168, -3.7038),
        "IT" to CountryDefaults("it", "Europe/Paris", "39", 10, 3, 3, 41.9028, 12.4964),
        "NL" to CountryDefaults("en", "Europe/Berlin", "31", 9, 6, 6, 52.3676, 4.9041),
        "SE" to CountryDefaults("en", "Europe/Berlin", "46", 9, 7, 7, 59.3293, 18.0686),
        "NO" to CountryDefaults("en", "Europe/Berlin", "47", 8, 9, 9, 59.9139, 10.7522),
        "DK" to CountryDefaults("en", "Europe/Berlin", "45", 8, 2, 9, 55.6761, 12.5683),
        "RU" to CountryDefaults("ru", "Europe/Moscow", "7", 10, 9, 9, 55.7558, 37.6173),
        "UA" to CountryDefaults("ru", "Europe/Kyiv", "380", 9, 6, 6, 50.4501, 30.5234),
        "TR" to CountryDefaults("tr", "Asia/Istanbul", "90", 10, 5, 5, 39.9334, 32.8597),
        "SA" to CountryDefaults("ar", "Asia/Istanbul", "966", 9, 5, 5, 24.7136, 46.6753),
        "AE" to CountryDefaults("ar", "Asia/Dubai", "971", 9, 5, 5, 24.4539, 54.3773),
        "EG" to CountryDefaults("ar", "Africa/Cairo", "20", 10, 1, 1, 30.0444, 31.2357),
        "NG" to CountryDefaults("en", "Africa/Lagos", "234", 10, 8, 8, 9.0579, 7.4951),
        "BR" to CountryDefaults("pt", "America/Sao_Paulo", "55", 11, 9, 9, -15.8267, -47.9218),
        "MX" to CountryDefaults("es", "America/Mexico_City", "52", 11, 1, 1, 19.4326, -99.1332),
        "CA" to CountryDefaults("en", "America/New_York", "1", 10, 2, 9, 45.4215, -75.6972),
        "AU" to CountryDefaults("en", "Australia/Sydney", "61", 9, 4, 4, -35.2809, 149.1300),
        "JP" to CountryDefaults("en", "Asia/Tokyo", "81", 10, 8, 9, 35.6762, 139.6503),
        "KR" to CountryDefaults("en", "Asia/Seoul", "82", 10, 1, 1, 37.5665, 126.9780),
        "CN" to CountryDefaults("zh", "Asia/Shanghai", "86", 11, 1, 1, 39.9042, 116.4074),
        "ID" to CountryDefaults("id", "Asia/Jakarta", "62", 10, 8, 8, -6.2088, 106.8456),
        "MY" to CountryDefaults("en", "Asia/Singapore", "60", 9, 1, 1, 3.1390, 101.6869),
        "TH" to CountryDefaults("en", "Asia/Bangkok", "66", 9, 8, 8, 13.7563, 100.5018),
        "VN" to CountryDefaults("en", "Asia/Bangkok", "84", 9, 9, 9, 21.0278, 105.8342),
        "PH" to CountryDefaults("en", "Asia/Singapore", "63", 10, 9, 9, 14.5995, 120.9842)
    )

    // Screen presets the clone reports instead of the phone's real
    // resolution and density. The first entry is System default (the
    // real screen); the rest are common Android resolutions with
    // their usual density. A faked size can make an app lay out
    // slightly differently, so System default stays the safe choice.
    private val screenOptions = listOf(
        null to "System default",
        Triple(1080, 2400, 420) to "1080 × 2400 · 420 dpi",
        Triple(720, 1600, 320) to "720 × 1600 · 320 dpi",
        Triple(1440, 3200, 560) to "1440 × 3200 · 560 dpi",
        Triple(1080, 2340, 420) to "1080 × 2340 · 420 dpi",
        Triple(720, 1520, 320) to "720 × 1520 · 320 dpi"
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

    // Patch 30: C Lab (xCam fork) camera/mic options. The camera
    // source and mic source are stored as the first element; the
    // rotation as the Int first element. Country never picks a
    // media file — only the mic audio language suggestion follows
    // the profile language (see updateClabMicHint).
    private val cameraSourceOptions = listOf(
        "video" to "Video file",
        "image" to "Still image",
        "off" to "Off"
    )
    private val cameraRotationOptions = listOf(
        0 to "0°",
        90 to "90°",
        180 to "180°",
        270 to "270°"
    )
    private val micSourceOptions = listOf(
        "mic" to "Real microphone",
        "file" to "Audio file"
    )

    // Patch 30: media pickers. A picked file is copied at once
    // into the host xposed_remote dir (CLabSettingsWriter) — the
    // clone process cannot open the SAF URI itself — and the
    // EditText holds the host path afterwards.
    private val cameraMediaPicker =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) {
                val copied = CLabSettingsWriter.copyUriToHostDir(this, currentUserID(), uri, "camera")
                if (copied != null) cameraMediaEdit?.setText(copied)
                else toast("Could not copy the media file.")
            }
        }
    private val micAudioPicker =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) {
                val copied = CLabSettingsWriter.copyUriToHostDir(this, currentUserID(), uri, "mic")
                if (copied != null) micAudioEdit?.setText(copied)
                else toast("Could not copy the audio file.")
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
        setupSpinner(viewBinding.screenSpinner, screenOptions.map { it.second })
        // Patch 31: proxy type — HTTP or SOCKS. Protocol names,
        // not translated strings. Selection is read in
        // saveAndFinish by position (0 = HTTP, 1 = SOCKS).
        setupSpinner(viewBinding.proxyTypeSpinner, listOf("HTTP", "SOCKS"))
        // Patch 22 fields (operator name, fake-SIM summary, scan
        // networks) — built here so they exist before any field is
        // populated or any country pick can fill them.
        addPatch22ProfileFields()
        // Patch 24 fields (device identity) — same reason.
        addPatch24DeviceFields()
        // Patch 30 fields (C Lab camera/mic) — same reason. The
        // section only builds when Xposed is enabled and the C Lab
        // module is installed and enabled; otherwise a hint +
        // button to the Xposed page is shown instead.
        addPatch30CLabFields()

        val settings = VirtualProfileStore.getSettings(this, currentUserID())
        viewBinding.languageSpinner.setSelection(indexOf(languageOptions, settings.languageTag))
        viewBinding.timezoneSpinner.setSelection(indexOf(timezoneOptions, settings.timezoneId))
        viewBinding.countrySpinner.setSelection(indexOf(countryOptions, settings.countryCode))
        lastAppliedCountry = settings.countryCode
        viewBinding.countrySpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                if (!countrySpinnerReady) return
                val code = countryOptions[position].first ?: return
                if (code == lastAppliedCountry) {
                    // Same country again: the country fields are
                    // already right, but fill anything still empty
                    // (local IP, screen, device name, ...) without
                    // regenerating the phone number or IMSI.
                    fillEmptyIdentityFields()
                    val label = countryOptions.firstOrNull { it.first == code }?.second ?: code
                    toast(getString(R.string.user_profile_country_filled, label))
                    // Patch 30: the mic audio language suggestion
                    // follows the profile language — refresh it
                    // even when the country did not change.
                    updateClabMicHint()
                    return
                }
                // Patch 23: capture the old country first — a
                // country change regenerates values an earlier pick
                // made for it, while keeping hand-typed values.
                val oldCountry = lastAppliedCountry
                lastAppliedCountry = code
                applyCountryDefaults(oldCountry, code)
                // Patch 30: a country pick never regenerates the
                // camera/mic media fields (a media file has no
                // country) — only the mic audio language suggestion
                // follows the new profile language.
                updateClabMicHint()
            }

            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }
        countrySpinnerReady = true
        pendingLatitude = settings.locationLatitude
        pendingLongitude = settings.locationLongitude
        updateLocationText()
        viewBinding.androidIdEdit.setText(settings.androidId ?: "")
        viewBinding.wifiMacEdit.setText(settings.wifiMac ?: "")
        viewBinding.proxyHostEdit.setText(settings.proxyHost ?: "")
        viewBinding.proxyPortEdit.setText(settings.proxyPort?.toString() ?: "")
        // Patch 31: no Generate button for any of these — proxy
        // values are user-supplied, never derived. The password
        // is shown as typed (textPassword masks it on screen).
        viewBinding.proxyUserEdit.setText(settings.proxyUser ?: "")
        viewBinding.proxyPassEdit.setText(settings.proxyPass ?: "")
        viewBinding.proxyTypeSpinner.setSelection(
            if (settings.proxyType == "SOCKS" || settings.proxyType == "SOCKS5") 1 else 0)
        viewBinding.proxyCountryEdit.setText(settings.proxyCountry ?: "")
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
            updateFakeSimText()
        }
        viewBinding.widevineIdEdit.setText(settings.widevineId ?: "")
        viewBinding.generateWidevineIdButton.setOnClickListener {
            viewBinding.widevineIdEdit.setText(generateWidevineId())
        }
        // Patch 27: the rest of the Widevine identity — same
        // pattern as the device id above (stored value on screen,
        // Generate fills a derived value).
        viewBinding.systemIdEdit.setText(settings.systemId ?: "")
        viewBinding.generateSystemIdButton.setOnClickListener {
            viewBinding.systemIdEdit.setText(generateSystemId())
        }
        viewBinding.provisioningIdEdit.setText(settings.provisioningId ?: "")
        viewBinding.generateProvisioningIdButton.setOnClickListener {
            viewBinding.provisioningIdEdit.setText(generateProvisioningId())
        }
        viewBinding.serviceCertificateEdit.setText(settings.serviceCertificate ?: "")
        viewBinding.generateServiceCertificateButton.setOnClickListener {
            viewBinding.serviceCertificateEdit.setText(generateServiceCertificate())
        }
        viewBinding.securityLevelEdit.setText(settings.securityLevel ?: "")
        viewBinding.generateSecurityLevelButton.setOnClickListener {
            viewBinding.securityLevelEdit.setText(generateSecurityLevel())
        }
        viewBinding.phoneNumberEdit.setText(settings.phoneNumber ?: "")
        viewBinding.generatePhoneButton.setOnClickListener {
            viewBinding.phoneNumberEdit.setText(generatePhoneNumber())
            updateFakeSimText()
        }
        viewBinding.deviceNameEdit.setText(settings.deviceName ?: "")
        viewBinding.generateDeviceNameButton.setOnClickListener {
            viewBinding.deviceNameEdit.setText(generateDeviceName())
        }
        viewBinding.screenSpinner.setSelection(screenIndex(settings.screenWidth, settings.screenHeight, settings.screenDensityDpi))
        viewBinding.generateScreenButton.setOnClickListener {
            val preset = generateScreen()
            viewBinding.screenSpinner.setSelection(screenOptions.indexOfFirst { it.first == preset })
        }
        viewBinding.localIpEdit.setText(settings.localIp ?: "")
        viewBinding.generateLocalIpButton.setOnClickListener {
            viewBinding.localIpEdit.setText(generateLocalIp())
        }
        viewBinding.wifiSsidEdit.setText(settings.wifiSsid ?: "")
        viewBinding.generateSsidButton.setOnClickListener {
            viewBinding.wifiSsidEdit.setText(generateSsid())
        }
        // Patch 22: stored operator-name override and scan networks.
        // An empty operator name means "the name for the selected
        // country"; empty scan networks mean "country-coded per-user
        // defaults are derived" — both are filled by a country pick
        // while still empty, and regenerated by it while they still
        // hold a value generated for the old country (Patch 23, see
        // regenerateStaleSubscriptionFields); a hand-typed value is
        // never overwritten by a country pick.
        operatorNameEdit.setText(settings.operatorName ?: "")
        scanSsidsEdit.setText(settings.scanSsids ?: "")
        updateFakeSimText()
        // Patch 24: stored device-identity overrides. An empty field
        // means "the per-user derived value from the device table".
        modelEdit.setText(settings.model ?: "")
        brandEdit.setText(settings.brand ?: "")
        deviceEdit.setText(settings.device ?: "")
        manufacturerEdit.setText(settings.manufacturer ?: "")
        productNameEdit.setText(settings.productName ?: "")
        buildIdEdit.setText(settings.buildId ?: "")
        fingerprintEdit.setText(settings.fingerprint ?: "")
        serialEdit.setText(settings.serial ?: "")
        userAgentEdit.setText(settings.userAgent ?: "")
        updateDeviceIdentityText()
        // Patch 30: stored C Lab settings — only when the section
        // was built (Xposed on + C Lab installed/enabled). The
        // guards matter: when the section is absent the stored
        // values stay untouched (saveAndFinish reuses them).
        cameraEnabledSwitch?.isChecked = settings.cameraEnabled == true
        cameraSourceSpinner?.setSelection(
            cameraSourceOptions.indexOfFirst { it.first == settings.cameraSourceType }.takeIf { it >= 0 } ?: 0)
        cameraMediaEdit?.setText(settings.cameraMediaPath ?: "")
        cameraRotationSpinner?.setSelection(
            cameraRotationOptions.indexOfFirst { it.first == settings.cameraRotation }.takeIf { it >= 0 } ?: 0)
        cameraMirrorSwitch?.isChecked = settings.cameraMirror != false
        micSourceSpinner?.setSelection(
            micSourceOptions.indexOfFirst { it.first == settings.micSource }.takeIf { it >= 0 } ?: 0)
        micAudioEdit?.setText(settings.micAudioPath ?: "")
        micLoopSwitch?.isChecked = settings.micLoop != false
        updateClabMicHint()
        updateClabFieldsVisibility()
        // Patch 23: the fake-SIM summary follows a hand edit at
        // once — typing a phone number, IMSI or operator name
        // refreshes it without waiting for a Generate button or a
        // country pick. Refreshing only reads the fields, so it
        // cannot loop back into the watched edits.
        val simRefreshWatcher = object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { updateFakeSimText() }
        }
        viewBinding.phoneNumberEdit.addTextChangedListener(simRefreshWatcher)
        viewBinding.imsiEdit.addTextChangedListener(simRefreshWatcher)
        operatorNameEdit.addTextChangedListener(simRefreshWatcher)
        // Patch 24: the device-identity summary follows a hand edit
        // at once, the same way the fake-SIM summary does.
        val deviceRefreshWatcher = object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { updateDeviceIdentityText() }
        }
        modelEdit.addTextChangedListener(deviceRefreshWatcher)
        brandEdit.addTextChangedListener(deviceRefreshWatcher)
        deviceEdit.addTextChangedListener(deviceRefreshWatcher)
        manufacturerEdit.addTextChangedListener(deviceRefreshWatcher)
        productNameEdit.addTextChangedListener(deviceRefreshWatcher)
        buildIdEdit.addTextChangedListener(deviceRefreshWatcher)
        fingerprintEdit.addTextChangedListener(deviceRefreshWatcher)
        serialEdit.addTextChangedListener(deviceRefreshWatcher)
        userAgentEdit.addTextChangedListener(deviceRefreshWatcher)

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
            lastAppliedCountry = null
            viewBinding.countrySpinner.setSelection(0)
            pendingLatitude = null
            pendingLongitude = null
            updateLocationText()
            viewBinding.androidIdEdit.setText("")
            viewBinding.wifiMacEdit.setText("")
            viewBinding.proxyHostEdit.setText("")
            viewBinding.proxyPortEdit.setText("")
            viewBinding.proxyUserEdit.setText("")
            viewBinding.proxyPassEdit.setText("")
            viewBinding.proxyTypeSpinner.setSelection(0)
            viewBinding.proxyCountryEdit.setText("")
            viewBinding.imeiEdit.setText("")
            viewBinding.meidEdit.setText("")
            viewBinding.imsiEdit.setText("")
            viewBinding.widevineIdEdit.setText("")
            viewBinding.systemIdEdit.setText("")
            viewBinding.provisioningIdEdit.setText("")
            viewBinding.serviceCertificateEdit.setText("")
            viewBinding.securityLevelEdit.setText("")
            viewBinding.phoneNumberEdit.setText("")
            viewBinding.deviceNameEdit.setText("")
            viewBinding.screenSpinner.setSelection(0)
            viewBinding.localIpEdit.setText("")
            viewBinding.wifiSsidEdit.setText("")
            operatorNameEdit.setText("")
            scanSsidsEdit.setText("")
            updateFakeSimText()
            modelEdit.setText("")
            brandEdit.setText("")
            deviceEdit.setText("")
            manufacturerEdit.setText("")
            productNameEdit.setText("")
            buildIdEdit.setText("")
            fingerprintEdit.setText("")
            serialEdit.setText("")
            userAgentEdit.setText("")
            updateDeviceIdentityText()
            // Patch 30: reset the C Lab fields to their defaults
            // (camera off, video source, no media, 0 rotation,
            // mirror on, real mic, no audio, loop on). The scope
            // checkboxes are NOT reset here — scope is per-clone
            // and lives in the Xposed config, not in this profile.
            cameraEnabledSwitch?.isChecked = false
            cameraSourceSpinner?.setSelection(0)
            cameraMediaEdit?.setText("")
            cameraRotationSpinner?.setSelection(0)
            cameraMirrorSwitch?.isChecked = true
            micSourceSpinner?.setSelection(0)
            micAudioEdit?.setText("")
            micLoopSwitch?.isChecked = true
            updateClabMicHint()
            updateClabFieldsVisibility()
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

    private fun selectedScreen(): Triple<Int, Int, Int>? =
        screenOptions[viewBinding.screenSpinner.selectedItemPosition].first

    private fun screenIndex(width: Int?, height: Int?, dpi: Int?): Int {
        if (width == null || height == null || dpi == null) return 0
        val index = screenOptions.indexOfFirst {
            it.first?.first == width && it.first?.second == height && it.first?.third == dpi
        }
        return if (index >= 0) index else 0
    }

    /**
     * Fills everything that belongs to a country when the user picks
     * one — but only where nothing is set yet. Language and timezone
     * follow the country when they are still on System default, the
     * phone number and IMSI are generated when still empty, and the
     * default location (the capital's coordinates) is set when none
     * is chosen yet; any other identity field still empty gets a
     * generated value through fillEmptyIdentityFields — that
     * includes the device name, the screen (a random preset when it
     * is still on System default), the local IP (a random private
     * address; a private address has no country of its own, so it is
     * not derived from the country) and the Wi-Fi name.
     *
     * Patch 24: the device-identity block is filled from one random
     * device-table row (see fillEmptyDeviceFields), so the model,
     * brand, device, manufacturer, product and build id agree with
     * each other; the fingerprint and serial get fresh random
     * values from that same row.
     *
     * Patch 23 — the subscription exception: the four stored
     * subscription fields (phone number, IMSI, operator name, scan
     * networks) are the only ones a country change regenerates
     * when already filled, and only while they still hold a value
     * an earlier pick generated for the OLD country (see
     * regenerateStaleSubscriptionFields). A value typed by hand
     * differs from the old country's auto shape, so it is kept —
     * the clone keeps reporting it until the user clears or
     * regenerates it. Everything else keeps the old rule: a field
     * that already has a value is never overwritten, so picking a
     * different country keeps a language, timezone or location set
     * by hand (or by an earlier pick) — clear the field first to
     * have it filled for the new country. When there was no old
     * country (first pick from System default), nothing can be
     * proven auto-generated, so only empty fields are filled.
     * Patch 24 — the device-identity exception: the eight device
     * fields have no country value (a model belongs to no
     * country), so a country change re-rolls them only while they
     * still hold a device-table entry from an earlier pick (see
     * regenerateStaleDeviceFields); a hand-typed value is kept.
     * Fields already filled stay editable — change anything before
     * saving, including picking another point on the map. Never
     * runs on screen load (see the spinner listener).
     */
    private fun applyCountryDefaults(oldCountry: String?, countryCode: String) {
        val defaults = countryDefaults[countryCode] ?: return
        if (oldCountry != null && oldCountry != countryCode) {
            regenerateStaleSubscriptionFields(oldCountry, countryCode)
            regenerateStaleDeviceFields()
        }
        if (viewBinding.languageSpinner.selectedItemPosition == 0) {
            viewBinding.languageSpinner.setSelection(indexOf(languageOptions, defaults.languageTag))
        }
        if (viewBinding.timezoneSpinner.selectedItemPosition == 0) {
            viewBinding.timezoneSpinner.setSelection(indexOf(timezoneOptions, defaults.timezoneId))
        }
        if (viewBinding.phoneNumberEdit.text.isNullOrBlank()) {
            viewBinding.phoneNumberEdit.setText(generatePhoneNumber(countryCode))
        }
        if (viewBinding.imsiEdit.text.isNullOrBlank()) {
            viewBinding.imsiEdit.setText(generateImsi(countryCode))
        }
        // Patch 31: the proxy country follows the profile country
        // as a DEFAULT SUGGESTION only (research Group 7 mismatch
        // rule: IP country = GPS country = timezone = locale =
        // MCC). It fills only while the field is empty — a
        // hand-typed proxy country is never overwritten, and the
        // user can change it to any country afterwards.
        if (viewBinding.proxyCountryEdit.text.isNullOrBlank()) {
            viewBinding.proxyCountryEdit.setText(countryCode)
        }
        if (pendingLatitude == null || pendingLongitude == null) {
            pendingLatitude = defaults.latitude
            pendingLongitude = defaults.longitude
            updateLocationText()
        }
        fillEmptyIdentityFields()
        val label = countryOptions.firstOrNull { it.first == countryCode }?.second ?: countryCode
        toast(getString(R.string.user_profile_country_filled, label))
    }

    /**
     * Patch 23 — the country-change rule for the four stored
     * subscription fields (phone number, IMSI, operator name, scan
     * networks). On a change from [oldCountry] to [newCountry],
     * each field is regenerated from the new country ONLY while it
     * still holds a value an earlier pick generated for the old
     * country; a value typed by hand is kept. Blank fields are not
     * touched here — applyCountryDefaults / fillEmptyIdentityFields
     * fill them afterwards.
     *
     * Why a shape test, not exact equality: the engine's derived
     * values (operator code, country ISO, subscription id) are
     * deterministic, but the profile's own generators are random —
     * generatePhoneNumber / generateImsi / generateScanSsids draw
     * fresh random digits on every call, so the exact value made
     * for the old country cannot be recomputed. What CAN be
     * recognised is the old country's auto shape: a generated
     * phone is "+" + the old dial code + exactly the old
     * subscriber-digit count; a generated IMSI is the old MCC +
     * "01" + 10 digits; a generated operator name is exactly the
     * operator table's name for the old country; generated scan
     * networks are "<OLD>-<name>-<4 digits>". A hand-typed value
     * that happens to match the old auto shape exactly is
     * indistinguishable from a generated one and is regenerated
     * too — that is the known limit of this rule, and it is why
     * the values stay editable and the per-field Generate buttons
     * (and the subscription Generate button) exist to put a value
     * back. No per-field auto/manual flag is stored: the store
     * holds only values the engine reads.
     */
    private fun regenerateStaleSubscriptionFields(oldCountry: String, newCountry: String) {
        val phone = viewBinding.phoneNumberEdit.text.toString()
        if (phone.isNotBlank() && looksLikeAutoPhoneForCountry(phone, oldCountry)) {
            viewBinding.phoneNumberEdit.setText(generatePhoneNumber(newCountry))
        }
        val imsi = viewBinding.imsiEdit.text.toString()
        if (imsi.isNotBlank() && looksLikeAutoImsiForCountry(imsi, oldCountry)) {
            viewBinding.imsiEdit.setText(generateImsi(newCountry))
        }
        val operatorName = operatorNameEdit.text.toString()
        if (operatorName.isNotBlank() && looksLikeAutoOperatorNameForCountry(operatorName, oldCountry)) {
            operatorNameEdit.setText(generateOperatorName(newCountry))
        }
        val scanSsids = scanSsidsEdit.text.toString()
        if (scanSsids.isNotBlank() && looksLikeAutoScanSsidsForCountry(scanSsids, oldCountry)) {
            scanSsidsEdit.setText(generateScanSsids(newCountry))
        }
    }

    /** The phone number as saveAndFinish stores it: trimmed, spaces and dashes removed. */
    private fun normalizePhoneNumber(raw: String): String =
        raw.trim().replace(" ", "").replace("-", "")

    /** True when the number is exactly what generatePhoneNumber(countryCode) makes: "+" + dial code + the country's subscriber-digit count. */
    private fun looksLikeAutoPhoneForCountry(phone: String, countryCode: String): Boolean {
        val defaults = countryDefaults[countryCode] ?: return false
        val normalized = normalizePhoneNumber(phone)
        return normalized.startsWith("+" + defaults.dialCode) &&
            normalized.length == 1 + defaults.dialCode.length + defaults.subscriberDigits &&
            normalized.substring(1).matches(Regex("[0-9]+"))
    }

    /** True when the number matches the auto shape of ANY of the 33 countries (used by the subscription Generate button, so a value generated for an earlier country still counts as generated). */
    private fun looksLikeAutoPhoneForAnyCountry(phone: String): Boolean {
        for (code in countryDefaults.keys) {
            if (looksLikeAutoPhoneForCountry(phone, code)) return true
        }
        return false
    }

    /** True when the IMSI is exactly what generateImsi(countryCode) makes: the country's MCC + "01" + 10 digits (15 digits). */
    private fun looksLikeAutoImsiForCountry(imsi: String, countryCode: String): Boolean {
        val mcc = VirtualUserSettings.mccForCountry(countryCode) ?: return false
        val value = imsi.trim()
        return value.length == 15 && value.startsWith(mcc + "01") && value.matches(Regex("[0-9]{15}"))
    }

    /** True when the IMSI matches the auto shape of ANY of the 33 countries. */
    private fun looksLikeAutoImsiForAnyCountry(imsi: String): Boolean {
        for (code in countryDefaults.keys) {
            if (looksLikeAutoImsiForCountry(imsi, code)) return true
        }
        return false
    }

    /** True when the name is exactly the operator table's name for the country — the table is deterministic, so this is an exact test, not a shape test. */
    private fun looksLikeAutoOperatorNameForCountry(name: String, countryCode: String): Boolean {
        val tableName = VirtualUserSettings.operatorAlphaName(countryCode)
        return tableName.isNotEmpty() && name == tableName
    }

    /** True when the name is the operator table's name for ANY of the 33 countries. */
    private fun looksLikeAutoOperatorNameForAnyCountry(name: String): Boolean {
        for (code in countryDefaults.keys) {
            if (looksLikeAutoOperatorNameForCountry(name, code)) return true
        }
        return false
    }

    /** True when every listed network is exactly what generateScanSsids(countryCode) makes: "<CC>-<name>-<4 digits>" with name HomeWiFi, MyWiFi or HomeNetwork. */
    private fun looksLikeAutoScanSsidsForCountry(raw: String, countryCode: String): Boolean {
        val list = VirtualProfileStore.parseScanSsids(raw)
        if (list.isEmpty()) return false
        val pattern = Regex(countryCode + "-(HomeWiFi|MyWiFi|HomeNetwork)-[0-9]{4}")
        for (ssid in list) {
            if (!pattern.matches(ssid)) return false
        }
        return true
    }

    /**
     * Generates a value for every identity field that is still
     * empty, and picks a random screen preset when the screen is
     * still on System default. Never touches a field the user
     * already filled — so it is safe to run on a same-country
     * re-pick as well as on a real country change. The proxy has
     * no generated value: it needs a server of the user's own, so
     * it is left alone (empty means no proxy) — host, port,
     * username, password and type are never filled here, and the
     * proxy country is only suggested (when empty) by
     * applyCountryDefaults on a country pick, never generated.
     * Patch 22: the
     * operator name comes from the selected country's operator
     * table (never a generic placeholder — a country the table does
     * not know leaves the field empty), and the Wi-Fi scan networks
     * are generated country-coded (e.g. JP-HomeWiFi-1234); leaving
     * the scan field empty instead means the per-user derived
     * defaults are used at runtime.
     */
    private fun fillEmptyIdentityFields() {
        if (viewBinding.androidIdEdit.text.isNullOrBlank()) viewBinding.androidIdEdit.setText(generateAndroidId())
        if (viewBinding.wifiMacEdit.text.isNullOrBlank()) viewBinding.wifiMacEdit.setText(generateMac())
        if (viewBinding.imeiEdit.text.isNullOrBlank()) viewBinding.imeiEdit.setText(generateImei())
        if (viewBinding.meidEdit.text.isNullOrBlank()) viewBinding.meidEdit.setText(generateMeid())
        if (viewBinding.widevineIdEdit.text.isNullOrBlank()) viewBinding.widevineIdEdit.setText(generateWidevineId())
        // Patch 27: the rest of the Widevine identity, same
        // fill-only-when-empty rule. The systemId is filled below,
        // after the device block — it follows the model, so the
        // model must be filled first.
        if (viewBinding.provisioningIdEdit.text.isNullOrBlank()) viewBinding.provisioningIdEdit.setText(generateProvisioningId())
        if (viewBinding.serviceCertificateEdit.text.isNullOrBlank()) viewBinding.serviceCertificateEdit.setText(generateServiceCertificate())
        if (viewBinding.securityLevelEdit.text.isNullOrBlank()) viewBinding.securityLevelEdit.setText(generateSecurityLevel())
        if (viewBinding.deviceNameEdit.text.isNullOrBlank()) viewBinding.deviceNameEdit.setText(generateDeviceName())
        if (viewBinding.localIpEdit.text.isNullOrBlank()) viewBinding.localIpEdit.setText(generateLocalIp())
        if (viewBinding.wifiSsidEdit.text.isNullOrBlank()) viewBinding.wifiSsidEdit.setText(generateSsid())
        if (operatorNameEdit.text.isNullOrBlank()) {
            val name = generateOperatorName()
            if (name.isNotEmpty()) operatorNameEdit.setText(name)
        }
        if (scanSsidsEdit.text.isNullOrBlank()) scanSsidsEdit.setText(generateScanSsids())
        // Patch 24: the device block is filled from one random table
        // row, so model/brand/device/... agree with each other.
        fillEmptyDeviceFields()
        // Patch 27: the systemId follows the model — fill it only
        // now that the model above is filled (or was already set),
        // so a table model gets its own table systemId instead of
        // the fallback for a still-empty model. A stored auto
        // systemId was already re-rolled to the new model inside
        // fillEmptyDeviceFields.
        if (viewBinding.systemIdEdit.text.isNullOrBlank()) viewBinding.systemIdEdit.setText(generateSystemId())
        if (viewBinding.screenSpinner.selectedItemPosition == 0) {
            val preset = generateScreen()
            viewBinding.screenSpinner.setSelection(screenOptions.indexOfFirst { it.first == preset })
        }
        updateFakeSimText()
        updateDeviceIdentityText()
    }

    /** A random private address in the 192.168.x.x home range. */
    private fun generateLocalIp(): String {
        val random = java.security.SecureRandom()
        return "192.168." + random.nextInt(256) + "." + (2 + random.nextInt(253))
    }

    /** A phone number for the selected country: dial code + a plausible mobile number. No country means a plain 10-digit number. */
    private fun generatePhoneNumber(countryCode: String? = selectedCountry()): String {
        val random = java.security.SecureRandom()
        val defaults = countryCode?.let { countryDefaults[it] }
        if (defaults == null) {
            val digits = IntArray(10) { if (it == 0) 1 + random.nextInt(9) else random.nextInt(10) }
            return digits.joinToString("")
        }
        val first = defaults.firstDigitMin + random.nextInt(defaults.firstDigitMax - defaults.firstDigitMin + 1)
        val rest = IntArray(defaults.subscriberDigits - 1) { random.nextInt(10) }
        return "+" + defaults.dialCode + first + rest.joinToString("")
    }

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

    /** A neutral device name that claims no model. */
    private fun generateDeviceName(): String {
        val names = listOf("Android", "My Phone", "Android Phone", "Mobile", "Phone")
        return names[java.security.SecureRandom().nextInt(names.size)]
    }

    /** A neutral Wi-Fi name with a random suffix, so two users do not share one. */
    private fun generateSsid(): String {
        val names = listOf("HomeWiFi", "MyWiFi", "HomeNetwork", "WiFi", "MyNetwork")
        val random = java.security.SecureRandom()
        return names[random.nextInt(names.size)] + "-" + (1000 + random.nextInt(9000))
    }

    /**
     * The operator name for a country, from the operator table in
     * VirtualUserSettings. "" when the table has no name for the
     * country (or no country is selected) — the caller must leave
     * the field empty then, never write a generic placeholder: the
     * country rule says every filled value is that country's value.
     */
    private fun generateOperatorName(countryCode: String? = selectedCountry()): String {
        if (countryCode == null) return ""
        return VirtualUserSettings.operatorAlphaName(countryCode)
    }

    /**
     * Three country-coded Wi-Fi scan networks for a country pick:
     * "<CC>-<name>-<1000-9999>", so two users never share one and
     * the export shows the country at a glance. No country means
     * the plain "WiFi-" prefix. This is the auto-fill value written
     * into the scan field; leaving the field empty instead means
     * the per-user derived defaults are used at runtime.
     */
    private fun generateScanSsids(countryCode: String? = selectedCountry()): String {
        val prefix = if (countryCode.isNullOrEmpty()) "WiFi" else countryCode
        val names = listOf("HomeWiFi", "MyWiFi", "HomeNetwork")
        val random = java.security.SecureRandom()
        return names.joinToString(", ") { name ->
            prefix + "-" + name + "-" + (1000 + random.nextInt(9000))
        }
    }

    /**
     * Patch 23 — the subscription Generate button: regenerates
     * the phone number, IMSI (and so the ICCID the summary shows)
     * and operator name for the SELECTED country. A field that is
     * empty, or still holds a value an earlier Generate or country
     * pick made up (it matches the auto shape of any country, or
     * the operator table), is regenerated; a value typed by hand
     * is kept — clear the field first to regenerate it. The other
     * subscription values (MCC+MNC, country ISO, subscription id,
     * SIM state) are derived from the country at read time by
     * VirtualUserSettings, so they follow the selection with no
     * stored value to regenerate. Refreshes the summary, and says
     * so when nothing was regenerated because every field was
     * hand-typed.
     */
    private fun regenerateSubscriptionFromCountry() {
        val country = selectedCountry()
        var regenerated = false
        val phone = viewBinding.phoneNumberEdit.text.toString()
        if (phone.isBlank() || looksLikeAutoPhoneForAnyCountry(phone)) {
            viewBinding.phoneNumberEdit.setText(generatePhoneNumber(country))
            regenerated = true
        }
        val imsi = viewBinding.imsiEdit.text.toString()
        if (imsi.isBlank() || looksLikeAutoImsiForAnyCountry(imsi)) {
            viewBinding.imsiEdit.setText(generateImsi(country))
            regenerated = true
        }
        val operatorName = operatorNameEdit.text.toString()
        if (operatorName.isBlank() || looksLikeAutoOperatorNameForAnyCountry(operatorName)) {
            operatorNameEdit.setText(generateOperatorName(country))
            regenerated = true
        }
        updateFakeSimText()
        if (!regenerated) {
            toast("Kept values typed by hand — clear a field first to regenerate it.")
        }
    }

    /**
     * Patch 24 — the country-change rule for the eight device
     * fields (model, brand, device, manufacturer, product, build
     * id, fingerprint, serial). A device has no country value, so
     * there is no old-country shape to match: "stale" here means
     * the field still holds a device-table entry (or a fingerprint
     * / serial in the auto shape) from an earlier pick. Such a
     * field is re-rolled from one fresh random table row, so the
     * block stays consistent; a value typed by hand is kept.
     * Blank fields are not touched here — fillEmptyIdentityFields
     * fills them afterwards. The known limit is the same as Patch
     * 23's: a hand-typed value that happens to equal a table entry
     * (e.g. typing "Pixel 7a" by hand) is indistinguishable from a
     * generated one and is re-rolled too — the per-field Generate
     * buttons put a value back.
     * Patch 27: the stored systemId re-rolls with the model
     * (see rerollSystemIdForNewModel) — only while it still holds
     * a table systemId; a hand-typed systemId is kept.
     */
    private fun regenerateStaleDeviceFields() {
        val entry = randomDeviceEntry()
        if (modelEdit.text.toString().isNotBlank()
            && looksLikeAutoDeviceValue(0, modelEdit.text.toString())) {
            modelEdit.setText(entry[0])
        }
        if (brandEdit.text.toString().isNotBlank()
            && looksLikeAutoDeviceValue(1, brandEdit.text.toString())) {
            brandEdit.setText(entry[1])
        }
        if (deviceEdit.text.toString().isNotBlank()
            && looksLikeAutoDeviceValue(2, deviceEdit.text.toString())) {
            deviceEdit.setText(entry[2])
        }
        if (manufacturerEdit.text.toString().isNotBlank()
            && looksLikeAutoDeviceValue(3, manufacturerEdit.text.toString())) {
            manufacturerEdit.setText(entry[3])
        }
        if (productNameEdit.text.toString().isNotBlank()
            && looksLikeAutoDeviceValue(4, productNameEdit.text.toString())) {
            productNameEdit.setText(entry[4])
        }
        if (buildIdEdit.text.toString().isNotBlank()
            && looksLikeAutoDeviceValue(6, buildIdEdit.text.toString())) {
            buildIdEdit.setText(entry[6])
        }
        if (fingerprintEdit.text.toString().isNotBlank()
            && looksLikeAutoFingerprint(fingerprintEdit.text.toString())) {
            fingerprintEdit.setText(
                VirtualUserSettings.fingerprintForEntry(entry, randomHexChars(4, true)))
        }
        if (serialEdit.text.toString().isNotBlank()
            && looksLikeAutoSerial(serialEdit.text.toString())) {
            serialEdit.setText(randomHexChars(12, true))
        }
        // Patch 27: the model may have changed above — re-roll a
        // stored auto systemId to the new model's table value.
        rerollSystemIdForNewModel()
        updateDeviceIdentityText()
    }

    /** True when the value is one of the device table's values for that column (model 0, brand 1, device 2, manufacturer 3, product 4, build id 6). Patch 36: a value that still holds a PRE-Patch-36 table value (e.g. brand "OPPO" for CPH2487) counts as auto too, so a country change re-rolls a stale stored field to the corrected row. */
    private fun looksLikeAutoDeviceValue(column: Int, value: String): Boolean {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return false
        for (i in 0 until VirtualUserSettings.deviceTableSize()) {
            if (VirtualUserSettings.deviceTableEntry(i)[column] == trimmed) return true
        }
        return VirtualUserSettings.isOldDeviceValue(column, trimmed)
    }

    /**
     * True when the fingerprint is exactly what the table makes:
     * "<brand>/<product>/<device>:<version>/<buildId>/<buildNumber>"
     * + ":user/release-keys" for some table row, where the build
     * number has the row's length (the derived value only swaps its
     * last 4 chars for per-user hex). A hand-typed fingerprint in
     * this exact shape is indistinguishable from a generated one.
     */
    private fun looksLikeAutoFingerprint(value: String): Boolean {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return false
        // Patch 36: a fingerprint in the OLD table's shape counts
        // as auto too, so a country change re-rolls a stale stored
        // fingerprint to the corrected row.
        if (VirtualUserSettings.isOldAutoFingerprint(trimmed)) return true
        val suffix = ":user/release-keys"
        for (i in 0 until VirtualUserSettings.deviceTableSize()) {
            val entry = VirtualUserSettings.deviceTableEntry(i)
            val prefix = entry[1] + "/" + entry[4] + "/" + entry[2] + ":" +
                entry[5] + "/" + entry[6] + "/"
            if (trimmed.startsWith(prefix) && trimmed.endsWith(suffix) &&
                trimmed.length == prefix.length + entry[7].length + suffix.length) {
                return true
            }
        }
        return false
    }

    /** True when the serial is exactly the auto shape: 12 uppercase hex chars. */
    private fun looksLikeAutoSerial(value: String): Boolean {
        return value.trim().matches(Regex("[0-9A-F]{12}"))
    }

    /**
     * Patch 24 — the device Generate button: regenerates the whole
     * device block from ONE random table row, so the values agree
     * with each other. A field that is empty, or still holds a
     * value an earlier Generate or country pick made up (a table
     * entry, or the fingerprint/serial auto shape), is
     * regenerated; a value typed by hand is kept — clear the field
     * first to regenerate it. Refreshes the summary, and says so
     * when nothing was regenerated because every field was
     * hand-typed.
     */
    private fun regenerateDeviceFromCountry() {
        val entry = randomDeviceEntry()
        var regenerated = false
        if (modelEdit.text.isNullOrBlank() || looksLikeAutoDeviceValue(0, modelEdit.text.toString())) {
            modelEdit.setText(entry[0])
            regenerated = true
        }
        if (brandEdit.text.isNullOrBlank() || looksLikeAutoDeviceValue(1, brandEdit.text.toString())) {
            brandEdit.setText(entry[1])
            regenerated = true
        }
        if (deviceEdit.text.isNullOrBlank() || looksLikeAutoDeviceValue(2, deviceEdit.text.toString())) {
            deviceEdit.setText(entry[2])
            regenerated = true
        }
        if (manufacturerEdit.text.isNullOrBlank() || looksLikeAutoDeviceValue(3, manufacturerEdit.text.toString())) {
            manufacturerEdit.setText(entry[3])
            regenerated = true
        }
        if (productNameEdit.text.isNullOrBlank() || looksLikeAutoDeviceValue(4, productNameEdit.text.toString())) {
            productNameEdit.setText(entry[4])
            regenerated = true
        }
        if (buildIdEdit.text.isNullOrBlank() || looksLikeAutoDeviceValue(6, buildIdEdit.text.toString())) {
            buildIdEdit.setText(entry[6])
            regenerated = true
        }
        if (fingerprintEdit.text.isNullOrBlank() || looksLikeAutoFingerprint(fingerprintEdit.text.toString())) {
            fingerprintEdit.setText(
                VirtualUserSettings.fingerprintForEntry(entry, randomHexChars(4, true)))
            regenerated = true
        }
        if (serialEdit.text.isNullOrBlank() || looksLikeAutoSerial(serialEdit.text.toString())) {
            serialEdit.setText(randomHexChars(12, true))
            regenerated = true
        }
        // The UA follows the model above: re-roll it when it is
        // blank or still holds a generated UA (hand-typed free
        // text is kept). Runs after the model re-roll above, so
        // the new UA is built from the new model.
        if (userAgentEdit.text.isNullOrBlank() || looksLikeAutoUserAgent(userAgentEdit.text.toString())) {
            userAgentEdit.setText(generateUserAgent())
            regenerated = true
        }
        // Patch 27: the model may have changed above — re-roll a
        // stored auto systemId to the new model's table value.
        rerollSystemIdForNewModel()
        updateDeviceIdentityText()
        if (!regenerated) {
            toast("Kept values typed by hand — clear a field first to regenerate it.")
        }
    }

    /** One random device-table row (a consistent device: model/brand/device/... agree). */
    private fun randomDeviceEntry(): Array<String> {
        val size = VirtualUserSettings.deviceTableSize()
        return VirtualUserSettings.deviceTableEntry(java.security.SecureRandom().nextInt(size))
    }

    /**
     * The table row whose model matches the model field, or null
     * when the model field is empty or hand-typed. The per-field
     * Generate buttons use it so a generated brand/device/... comes
     * from the same device as the model already on screen, instead
     * of mixing two devices.
     */
    private fun deviceEntryForCurrentModel(): Array<String>? {
        val model = modelEdit.text.toString().trim()
        if (model.isEmpty()) return null
        for (i in 0 until VirtualUserSettings.deviceTableSize()) {
            val entry = VirtualUserSettings.deviceTableEntry(i)
            if (entry[0] == model) return entry
        }
        return null
    }

    /** Random hex chars, upper-cased when asked (serials and fingerprint suffixes use upper case). */
    private fun randomHexChars(count: Int, upper: Boolean): String {
        val bytes = ByteArray((count + 1) / 2)
        java.security.SecureRandom().nextBytes(bytes)
        val hex = bytes.joinToString("") { "%02x".format(it) }.substring(0, count)
        return if (upper) hex.toUpperCase() else hex
    }

    private fun generateModel(): String = randomDeviceEntry()[0]

    private fun generateBrand(): String =
        deviceEntryForCurrentModel()?.get(1) ?: randomDeviceEntry()[1]

    private fun generateDevice(): String =
        deviceEntryForCurrentModel()?.get(2) ?: randomDeviceEntry()[2]

    private fun generateManufacturer(): String =
        deviceEntryForCurrentModel()?.get(3) ?: randomDeviceEntry()[3]

    private fun generateProductName(): String =
        deviceEntryForCurrentModel()?.get(4) ?: randomDeviceEntry()[4]

    private fun generateBuildId(): String =
        deviceEntryForCurrentModel()?.get(6) ?: randomDeviceEntry()[6]

    /** A fingerprint for the model on screen (or a random device): the table row + a fresh random 4-hex suffix. */
    private fun generateFingerprint(): String {
        val entry = deviceEntryForCurrentModel() ?: randomDeviceEntry()
        return VirtualUserSettings.fingerprintForEntry(entry, randomHexChars(4, true))
    }

    /** 12 random uppercase hex chars, the auto serial shape. */
    private fun generateSerial(): String = randomHexChars(12, true)

    /** The derived UA for the model/build id on screen (or the table row when empty). */
    private fun generateUserAgent(): String {
        val model = modelEdit.text.toString().trim().ifEmpty { null }
        val buildId = buildIdEdit.text.toString().trim().ifEmpty { null }
        return VirtualUserSettings.effectiveUserAgent(currentUserID(), model, buildId, selectedLanguage(), selectedCountry())
    }

    /** True when the text looks like a generated UA (not hand-typed free text). */
    private fun looksLikeAutoUserAgent(text: String): Boolean =
        text.startsWith("Mozilla/5.0 (Linux; Android ") && text.contains(" AppleWebKit/537.36")

    /**
     * Fills every empty device field from ONE random table row, so
     * the block stays consistent (model/brand/device/... agree).
     * Never touches a field the user already filled. Called from
     * fillEmptyIdentityFields on a country pick.
     */
    private fun fillEmptyDeviceFields() {
        val entry = randomDeviceEntry()
        var filled = false
        if (modelEdit.text.isNullOrBlank()) { modelEdit.setText(entry[0]); filled = true }
        if (brandEdit.text.isNullOrBlank()) { brandEdit.setText(entry[1]); filled = true }
        if (deviceEdit.text.isNullOrBlank()) { deviceEdit.setText(entry[2]); filled = true }
        if (manufacturerEdit.text.isNullOrBlank()) { manufacturerEdit.setText(entry[3]); filled = true }
        if (productNameEdit.text.isNullOrBlank()) { productNameEdit.setText(entry[4]); filled = true }
        if (buildIdEdit.text.isNullOrBlank()) { buildIdEdit.setText(entry[6]); filled = true }
        if (fingerprintEdit.text.isNullOrBlank()) {
            fingerprintEdit.setText(
                VirtualUserSettings.fingerprintForEntry(entry, randomHexChars(4, true)))
            filled = true
        }
        if (serialEdit.text.isNullOrBlank()) { serialEdit.setText(randomHexChars(12, true)); filled = true }
        // Patch 27: the model may have been filled above — re-roll
        // a stored auto systemId to the new model's table value.
        rerollSystemIdForNewModel()
        if (filled) updateDeviceIdentityText()
    }

    /**
     * The read-only device-identity summary: what clones report for
     * the values currently on this screen — model, brand, device,
     * manufacturer, product, build id, fingerprint and serial. Every
     * value comes from VirtualUserSettings' effective* getters (the
     * (userId, stored) overloads, so an empty field already shows
     * the per-user derived value — unlike the fake-SIM summary's
     * phone number, which has no parameterised getter). The summary
     * follows an edit as soon as a Generate button, a country pick
     * or a hand edit refreshes it (see the TextWatchers in
     * onCreate). There is no user-agent line here on purpose: the
     * UA is derived from the model, so it follows the model field,
     * and Diagnostics shows it.
     */
    private fun updateDeviceIdentityText() {
        if (!::deviceIdentityText.isInitialized || !::modelEdit.isInitialized) return
        val userId = currentUserID()
        fun stored(edit: EditText): String? = edit.text.toString().trim().ifEmpty { null }
        val model = VirtualUserSettings.effectiveModel(userId, stored(modelEdit))
        val brand = VirtualUserSettings.effectiveBrand(userId, stored(brandEdit))
        val device = VirtualUserSettings.effectiveDevice(userId, stored(deviceEdit))
        val manufacturer = VirtualUserSettings.effectiveManufacturer(userId, stored(manufacturerEdit))
        val productName = VirtualUserSettings.effectiveProductName(userId, stored(productNameEdit))
        val buildId = VirtualUserSettings.effectiveBuildId(userId, stored(buildIdEdit))
        val fingerprint = VirtualUserSettings.effectiveFingerprint(userId, stored(fingerprintEdit))
        val serial = VirtualUserSettings.effectiveSerial(userId, stored(serialEdit))
        val userAgent = stored(userAgentEdit)
            ?: VirtualUserSettings.effectiveUserAgent(userId, stored(modelEdit), stored(buildIdEdit), selectedLanguage(), selectedCountry())
        deviceIdentityText.text = "Model: " + model + "\n" +
            "Brand: " + brand + "\n" +
            "Device: " + device + "\n" +
            "Manufacturer: " + manufacturer + "\n" +
            "Product: " + productName + "\n" +
            "Build ID: " + buildId + "\n" +
            "Fingerprint: " + fingerprint + "\n" +
            "Serial: " + serial + "\n" +
            "User agent: " + userAgent
    }

    /**
     * Patch 24 device-identity fields, built in code because the
     * profile layout has no views for them yet (activity_user_profile.xml
     * is outside this slice): nine editable fields (model, brand,
     * device codename, manufacturer, product, build id, fingerprint,
     * serial, user agent), each with its own Generate button, a read-only summary
     * that always shows the current getter values, and one Generate
     * button for the whole block (regenerateDeviceFromCountry — one
     * consistent random device, hand-typed values kept). The sections
     * are inserted into the form's LinearLayout just before the
     * Save/Skip row, after the Patch 22 sections, in the same style
     * as the XML sections (16sp label, 14sp hint, EditText +
     * Generate button row). Labels are literal strings here until
     * the layout/strings move lands — the Generate buttons reuse
     * R.string.user_profile_generate, and no strings.xml change was
     * made. Nothing here is saved on its own: the values are read
     * by saveAndFinish like every other field.
     */
    private fun addPatch24DeviceFields() {
        val container = profileFormContainer() ?: return
        val saveRow = viewBinding.saveButton.parent as? ViewGroup ?: return
        var insertAt = container.indexOfChild(saveRow).takeIf { it >= 0 } ?: container.childCount

        container.addView(sectionLabel("Device identity (what clones report)"), insertAt++)
        container.addView(sectionHint("The fake device clones report instead of this phone. Empty means a per-user value is made up for this user. A hand-typed value is never overwritten by a country pick or Generate."), insertAt++)

        modelEdit = addDeviceField(container, insertAt, "Model", "Build.MODEL — for example SM-A546B.", "e.g. SM-A546B", 64, afterGenerate = { rerollSystemIdForNewModel() }) { generateModel() }
        insertAt += 3
        brandEdit = addDeviceField(container, insertAt, "Brand", "Build.BRAND — for example samsung.", "e.g. samsung", 64) { generateBrand() }
        insertAt += 3
        deviceEdit = addDeviceField(container, insertAt, "Device", "Build.DEVICE codename — for example a54x.", "e.g. a54x", 64) { generateDevice() }
        insertAt += 3
        manufacturerEdit = addDeviceField(container, insertAt, "Manufacturer", "Build.MANUFACTURER — for example samsung.", "e.g. samsung", 64) { generateManufacturer() }
        insertAt += 3
        productNameEdit = addDeviceField(container, insertAt, "Product", "Build.PRODUCT — for example a54xnsxx.", "e.g. a54xnsxx", 64) { generateProductName() }
        insertAt += 3
        buildIdEdit = addDeviceField(container, insertAt, "Build ID", "Build.ID — for example UP1A.231005.007.", "e.g. UP1A.231005.007", 64) { generateBuildId() }
        insertAt += 3
        fingerprintEdit = addDeviceField(container, insertAt, "Fingerprint", "Build.FINGERPRINT — brand/product/device:version/build id/build number.", "e.g. samsung/a54xnsxx/a54x:14/...", 128) { generateFingerprint() }
        insertAt += 3
        serialEdit = addDeviceField(container, insertAt, "Serial", "Build.getSerial() — 12 characters.", "e.g. R5CX123ABC45", 32) { generateSerial() }
        insertAt += 3
        // Patch 24 (coordinator): whole-UA override. Empty means the
        // UA is built from the model above, so editing the model
        // changes it; a stored UA wins outright.
        userAgentEdit = addDeviceField(container, insertAt, "User agent", "WebView User-Agent — the UA string clones report. Empty means it is built from the model above.", "e.g. Mozilla/5.0 (Linux; Android 14; ...)", 512) { generateUserAgent() }
        insertAt += 3

        container.addView(sectionLabel("Device identity (current values)"), insertAt++)
        deviceIdentityText = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
            textSize = 14f
        }
        container.addView(deviceIdentityText, insertAt++)
        container.addView(sectionHint("Generate picks one consistent device for the whole block. Values typed by hand are kept."), insertAt++)
        val deviceGenerateButton = android.widget.Button(this).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) }
            text = getString(R.string.user_profile_generate)
            setOnClickListener { regenerateDeviceFromCountry() }
        }
        container.addView(deviceGenerateButton, insertAt++)
    }

    /**
     * Patch 30: the "Camera & Mic (C Lab)" section, built in code
     * because the profile layout has no views for it yet (same
     * style as the Patch 22/24 sections).
     *
     * Visibility gate (research section d): the section builds
     * only when (i) Xposed is enabled globally and (ii) the C Lab
     * module is installed and enabled. When either is missing, a
     * hint line + a button to the Xposed page is shown instead —
     * the camera/mic fields and the scope switches cannot work
     * without them. (iii) The camera/mic FIELDS show only when
     * C Lab is scoped to at least one clone of this user
     * (updateClabFieldsVisibility); until then only the per-clone
     * scope switches show, so the user can turn scope on in the
     * first place. C Lab is default-deny: a fresh install is
     * scoped to no clone.
     *
     * Scope switches: one CheckBox per clone installed in this
     * user, writing BXposedManager.setModuleScope (which kills
     * only that clone's process, so the new scope applies on the
     * next launch). The camera/mic fields write into the profile
     * store (saveAndFinish) — country never touches them; only
     * the mic audio language suggestion follows the language.
     */
    private fun addPatch30CLabFields() {
        val container = profileFormContainer() ?: return
        val saveRow = viewBinding.saveButton.parent as? ViewGroup ?: return
        var insertAt = container.indexOfChild(saveRow).takeIf { it >= 0 } ?: container.childCount
        val userId = currentUserID()
        val xpOn = try { BXposedManager.get().isXPEnable() } catch (e: Throwable) { false }
        val clabOn = try { BXposedManager.get().isModuleEnable(XposedConfig.CLAB_PACKAGE) } catch (e: Throwable) { false }
        if (!xpOn || !clabOn) {
            val offHint = sectionHint("Camera & Mic (C Lab) is off: C Lab installs itself automatically from the bundled xCam v1.2 when Xposed is on. If Xposed is off, enable it on the Xposed page first, then come back here to pick which clones it runs in. C Lab is a separate Xposed module (xCam fork, GPL-3.0).")
            container.addView(offHint, insertAt++)
            val openXpButton = android.widget.Button(this).apply {
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) }
                text = "Open Xposed page"
                setOnClickListener { XpActivity.start(this@UserProfileActivity) }
            }
            container.addView(openXpButton, insertAt++)
            // Patch 40: the bundled C Lab installs AUTOMATICALLY
            // now — dual install (module + launchable app in this
            // user, CLabInstaller.ensureDualInstalled) — as soon as
            // this profile screen opens with Xposed on and C Lab
            // missing, once per process per user
            // (markProfileAutoAttempt). No trip to the Xposed page
            // is needed any more. The button below is the manual
            // retry after a failed auto-install; it always runs.
            if (xpOn && !clabOn) {
                val installStatus = TextView(this).apply {
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
                    textSize = 14f
                    text = "Installing C Lab automatically…"
                }
                val installButton = android.widget.Button(this).apply {
                    layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) }
                    text = "Install C Lab now (bundled xCam v1.2)"
                }
                fun runDualInstall() {
                    installButton.isEnabled = false
                    installButton.text = "Installing C Lab…"
                    installStatus.text = "Installing C Lab (module + app)…"
                    CLabInstaller.ensureDualInstalled(this@UserProfileActivity, userId) { ok, msg ->
                        runOnUiThread {
                            if (ok) {
                                toast(if (msg != null) "C Lab installed — $msg" else "C Lab installed — pick which clones it runs in below.")
                                container.removeView(offHint)
                                container.removeView(openXpButton)
                                container.removeView(installButton)
                                container.removeView(installStatus)
                                addPatch30CLabFields()
                            } else {
                                installButton.isEnabled = true
                                installButton.text = "Install C Lab now (bundled xCam v1.2)"
                                installStatus.text = "C Lab install failed: ${msg ?: "unknown error"} — tap Install C Lab to retry."
                                toast("C Lab install failed: ${msg ?: "unknown error"}")
                            }
                        }
                    }
                }
                installButton.setOnClickListener { runDualInstall() }
                container.addView(installButton, insertAt++)
                container.addView(installStatus, insertAt++)
                if (CLabInstaller.markProfileAutoAttempt(userId)) {
                    runDualInstall()
                } else {
                    installStatus.text = "C Lab is not installed yet — tap Install C Lab to install it."
                }
            }
            return
        }

        container.addView(sectionLabel("Camera & Mic (C Lab)"), insertAt++)
        container.addView(sectionHint("C Lab — xCam v1.2 by hazbu (https://github.com/hazbu/xCam), GPL-3.0, bundled with CloneLab. It replaces the camera feed with a video or image and the mic input with an audio file, per clone. Default is the real camera and mic — nothing is faked until you switch it on and scope it to a clone below."), insertAt++)
        // Patch 40: open the C Lab APP inside this clone. The
        // module alone has no launcher entry the user can tap —
        // the bundled APK does (MainActivity, MAIN/LAUNCHER), so
        // once it is installed as a normal app in this user
        // (CLabInstaller dual install) it opens here, and the
        // user picks video/photo inside it. The state line never
        // uses BlackBoxCore.isInstalled: while the module is
        // enabled that reads true for every user (phantom), so
        // CLabInstaller.isAppInstalled (per-user data dir) is the
        // real check. A failed launch retries the install once
        // instead of sending the user to an empty module screen.
        val clabAppStatus = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
            textSize = 14f
        }
        container.addView(clabAppStatus, insertAt++)
        val openClabAppButton = android.widget.Button(this).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) }
        }
        fun refreshClabAppState() {
            if (CLabInstaller.isAppInstalled(userId)) {
                clabAppStatus.text = "C Lab app is installed in this user — open it to pick a video or photo for the camera, or audio for the mic."
                openClabAppButton.text = "Open C Lab app"
            } else {
                clabAppStatus.text = "C Lab app is not installed in this user yet — tap below to add it to this user's app list."
                openClabAppButton.text = "Install C Lab app in this user"
            }
        }
        fun openClabApp() {
            val launched = try {
                BlackBoxCore.get().launchApk(CLabInstaller.CLAB_PACKAGE, userId)
            } catch (e: Throwable) {
                false
            }
            if (launched) {
                AppLogger.success("CLAB", "C Lab app launched in virtual user $userId")
            } else {
                AppLogger.failure("CLAB", "C Lab app launch failed in virtual user $userId")
                toast("C Lab app could not be opened — try installing it again.")
            }
        }
        openClabAppButton.setOnClickListener {
            if (CLabInstaller.isAppInstalled(userId)) {
                openClabApp()
            } else {
                openClabAppButton.isEnabled = false
                openClabAppButton.text = "Installing C Lab app…"
                clabAppStatus.text = "Installing C Lab app in this user…"
                CLabInstaller.ensureDualInstalled(this@UserProfileActivity, userId) { ok, msg ->
                    runOnUiThread {
                        openClabAppButton.isEnabled = true
                        refreshClabAppState()
                        if (ok) {
                            if (msg != null) {
                                toast("C Lab installed — $msg")
                            }
                            openClabApp()
                        } else {
                            toast("C Lab install failed: ${msg ?: "unknown error"}")
                        }
                    }
                }
            }
        }
        container.addView(openClabAppButton, insertAt++)
        refreshClabAppState()
        container.addView(sectionLabel("C Lab scope — which clones it runs in"), insertAt++)
        clabScopeHint = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
            textSize = 14f
        }
        container.addView(clabScopeHint, insertAt++)
        val clones = try {
            BlackBoxCore.get().getInstalledApplications(0, userId)
        } catch (e: Throwable) {
            emptyList<android.content.pm.ApplicationInfo>()
        }.filter { it.packageName != XposedConfig.CLAB_PACKAGE }
            .sortedBy { info ->
                try { info.loadLabel(packageManager).toString() } catch (e: Throwable) { info.packageName }
            }
        if (clones.isEmpty()) {
            container.addView(sectionHint("No clones installed in this user yet — install a clone first, then scope C Lab to it."), insertAt++)
        }
        for (info in clones) {
            val label = try { info.loadLabel(packageManager).toString() } catch (e: Throwable) { info.packageName }
            val checkBox = CheckBox(this).apply {
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
                text = "$label (${info.packageName})"
                isChecked = try { BXposedManager.get().isModuleScoped(XposedConfig.CLAB_PACKAGE, userId, info.packageName) } catch (e: Throwable) { false }
            }
            checkBox.setOnCheckedChangeListener { _, checked ->
                try { BXposedManager.get().setModuleScope(XposedConfig.CLAB_PACKAGE, userId, info.packageName, checked) } catch (e: Throwable) { }
                updateClabFieldsVisibility()
            }
            container.addView(checkBox, insertAt++)
        }

        // The camera/mic fields live in their own container so
        // they can hide as one block until at least one clone is
        // scoped (gate (iii) above).
        val fields = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        clabFieldsContainer = fields
        container.addView(fields, insertAt++)

        fields.addView(sectionLabel("Camera source"))
        cameraEnabledSwitch = Switch(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
            text = "Fake camera source on"
        }
        fields.addView(cameraEnabledSwitch)
        fields.addView(sectionHint("Off means the real camera. On means clones scoped above show the file below instead of the real camera."))
        val sourceSpinner = Spinner(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
            adapter = ArrayAdapter(this@UserProfileActivity, android.R.layout.simple_spinner_dropdown_item, cameraSourceOptions.map { it.second })
        }
        cameraSourceSpinner = sourceSpinner
        fields.addView(sourceSpinner)
        fields.addView(sectionLabel("Camera media file"))
        fields.addView(sectionHint("Video file (.mp4) or still image. Picking copies the file into CloneLab's own folder — the clone reads the copy, not the original."))
        val mediaRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        cameraMediaEdit = EditText(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            hint = "e.g. /storage/emulated/0/DCIM/fake.mp4"
            inputType = InputType.TYPE_CLASS_TEXT
            filters = arrayOf(InputFilter.LengthFilter(512))
        }
        mediaRow.addView(cameraMediaEdit)
        val mediaPickButton = android.widget.Button(this).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
                marginStart = dp(8)
            }
            text = "Pick file"
            setOnClickListener { cameraMediaPicker.launch("*/*") }
        }
        mediaRow.addView(mediaPickButton)
        fields.addView(mediaRow.apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
        })
        fields.addView(sectionLabel("Rotation"))
        val rotationSpinner = Spinner(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
            adapter = ArrayAdapter(this@UserProfileActivity, android.R.layout.simple_spinner_dropdown_item, cameraRotationOptions.map { it.second })
        }
        cameraRotationSpinner = rotationSpinner
        fields.addView(rotationSpinner)
        cameraMirrorSwitch = Switch(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
            text = "Mirror (front camera)"
        }
        fields.addView(cameraMirrorSwitch)
        fields.addView(sectionHint("On mirrors the fake feed like a selfie preview."))
        fields.addView(sectionLabel("Mic source"))
        val micSpinner = Spinner(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
            adapter = ArrayAdapter(this@UserProfileActivity, android.R.layout.simple_spinner_dropdown_item, micSourceOptions.map { it.second })
        }
        micSourceSpinner = micSpinner
        fields.addView(micSpinner)
        fields.addView(sectionLabel("Mic audio file"))
        val micRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        micAudioEdit = EditText(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            hint = "e.g. /storage/emulated/0/Music/fake.mp3"
            inputType = InputType.TYPE_CLASS_TEXT
            filters = arrayOf(InputFilter.LengthFilter(512))
        }
        micRow.addView(micAudioEdit)
        val micPickButton = android.widget.Button(this).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
                marginStart = dp(8)
            }
            text = "Pick file"
            setOnClickListener { micAudioPicker.launch("audio/*") }
        }
        micRow.addView(micPickButton)
        fields.addView(micRow.apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
        })
        micLoopSwitch = Switch(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
            text = "Loop audio file"
        }
        fields.addView(micLoopSwitch)
        clabMicHint = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
            textSize = 14f
        }
        fields.addView(clabMicHint)
        fields.addView(sectionHint("C Lab — xCam by hazbu, GPL-3.0. Camera characteristics (lens, sensor size) are NOT faked by C Lab — an app reading them still sees the real camera."))
    }

    /**
     * Patch 30: gate (iii) — the camera/mic fields show only
     * when C Lab is scoped to at least one clone of this user.
     * The scope hint always shows the current scope state, so the
     * user can see why the fields are hidden.
     */
    private fun updateClabFieldsVisibility() {
        val container = clabFieldsContainer ?: return
        val scoped = try {
            BXposedManager.get().isModuleScopedForUser(XposedConfig.CLAB_PACKAGE, currentUserID())
        } catch (e: Throwable) {
            false
        }
        container.visibility = if (scoped) android.view.View.VISIBLE else android.view.View.GONE
        clabScopeHint?.text = if (scoped) {
            "C Lab is scoped to at least one clone above — the camera/mic fields below apply to those clones."
        } else {
            "C Lab is not scoped to any clone of this user yet — turn on at least one clone above to show the camera/mic fields."
        }
    }

    /**
     * Patch 30: the mic audio language suggestion — the ONLY thing
     * the profile language decides for C Lab. Country never picks
     * a media file (a video file has no country).
     */
    private fun updateClabMicHint() {
        val hint = clabMicHint ?: return
        val lang = selectedLanguage()
        val langName = languageOptions.firstOrNull { it.first == lang }?.second
            ?: "the profile language"
        hint.text = "Country does not pick a media file. When the mic source is an audio file, pick one in $langName to match this profile."
    }

    /**
     * One device-identity field row: a label, a hint and an EditText
     * + Generate button row, inserted at [insertAt] (3 views). The
     * Generate button writes [generate] into the field and refreshes
     * the device summary at once, then runs [afterGenerate] (only
     * the model field uses it — Patch 27: a generated model
     * re-rolls the stored systemId to the new model's table value).
     */
    private fun addDeviceField(
        container: ViewGroup,
        insertAt: Int,
        label: String,
        hintText: String,
        example: String,
        maxLength: Int,
        afterGenerate: (() -> Unit)? = null,
        generate: () -> String
    ): EditText {
        container.addView(sectionLabel(label), insertAt)
        container.addView(sectionHint(hintText), insertAt + 1)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val edit = EditText(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            hint = example
            inputType = InputType.TYPE_CLASS_TEXT
            filters = arrayOf(InputFilter.LengthFilter(maxLength))
        }
        val generateButton = android.widget.Button(this).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
                marginStart = dp(8)
            }
            text = getString(R.string.user_profile_generate)
            setOnClickListener {
                edit.setText(generate())
                updateDeviceIdentityText()
                afterGenerate?.invoke()
            }
        }
        row.addView(edit)
        row.addView(generateButton)
        container.addView(row.apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
        }, insertAt + 2)
        return edit
    }

    /**
     * The read-only fake-SIM summary: what clones report for the
     * values currently on this screen — subscription id 1 + userId,
     * SIM READY (state 5), the ICCID derived from the IMSI field, the
     * phone number, the operator (name + numeric code) and the
     * country ISO. Every value comes from VirtualUserSettings'
     * getters — the same rules the engine hooks use — with the
     * per-user id and SIM state read from fakeSubscriptionId() /
     * fakeSimState() (never a literal 1 or 5) and the country ISO
     * from effectiveCountryIso(), lower-cased as clones report it.
     * The number and operator name come straight from the fields,
     * so the summary follows an edit as soon as a Generate button,
     * a country pick or a hand edit refreshes it (see the
     * TextWatchers in onCreate). The number shows "(none)" when
     * the field is empty — there is no per-user parameterised
     * getter for the derived line-1 number, so the derived
     * fallback is not shown here; the ICCID already shows the
     * derived value when the IMSI field is empty.
     */
    private fun updateFakeSimText() {
        if (!::fakeSimText.isInitialized || !::operatorNameEdit.isInitialized) return
        val country = selectedCountry()
        val imsi = viewBinding.imsiEdit.text.toString().trim().ifEmpty { null }
        val serial = VirtualUserSettings.effectiveSimSerial(currentUserID(), imsi, country)
        val number = viewBinding.phoneNumberEdit.text.toString().trim().ifEmpty { null } ?: "(none)"
        val operatorCode = VirtualUserSettings.effectiveOperatorCode(country, imsi, true)
        val operatorName = operatorNameEdit.text.toString().trim().ifEmpty { null }
            ?: (if (country != null) VirtualUserSettings.operatorAlphaName(country) else "")
        val operator = when {
            operatorCode.isNullOrEmpty() && operatorName.isNullOrEmpty() -> "(none — no SIM)"
            operatorCode.isNullOrEmpty() -> operatorName
            operatorName.isNullOrEmpty() -> operatorCode
            else -> "$operatorName ($operatorCode)"
        }
        val countryIso = if (country != null) VirtualUserSettings.effectiveCountryIso(country, true) else ""
        fakeSimText.text = "Subscription id " + VirtualUserSettings.fakeSubscriptionId(currentUserID()) +
            " · SIM READY (state " + VirtualUserSettings.fakeSimState() + ")\n" +
            "ICCID: " + serial + "\n" +
            "Number: " + number + "\n" +
            "Operator: " + operator + "\n" +
            "Country: " + (countryIso.ifEmpty { "(none)" })
    }

    /**
     * Patch 23 profile fields, built in code because the profile
     * layout has no views for them yet (activity_user_profile.xml
     * is outside this slice): an editable Operator name with a
     * Generate button, a read-only fake-SIM summary with its own
     * Generate button (regenerateSubscriptionFromCountry — phone,
     * IMSI and operator name for the selected country, hand-typed
     * values kept), and an editable Wi-Fi scan networks field. The
     * sections are inserted into the form's LinearLayout just before
     * the Save/Skip row, in the same style as the XML sections
     * (16sp label, 14sp hint, EditText + Generate button row).
     * Labels are literal strings here until the layout/strings move
     * lands — the Generate buttons reuse
     * R.string.user_profile_generate. Nothing here is saved on its
     * own: the values are read by saveAndFinish like every other
     * field.
     */
    private fun addPatch22ProfileFields() {
        val container = profileFormContainer() ?: return
        val saveRow = viewBinding.saveButton.parent as? ViewGroup ?: return
        var insertAt = container.indexOfChild(saveRow).takeIf { it >= 0 } ?: container.childCount

        container.addView(sectionLabel("Operator name"), insertAt++)
        container.addView(sectionHint("The operator name clones report (for example SoftBank). Empty means the name for the selected country."), insertAt++)
        val operatorRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        operatorNameEdit = EditText(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            hint = "e.g. SoftBank"
            inputType = InputType.TYPE_CLASS_TEXT
            filters = arrayOf(InputFilter.LengthFilter(32))
        }
        val operatorGenerateButton = android.widget.Button(this).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
                marginStart = dp(8)
            }
            text = getString(R.string.user_profile_generate)
            setOnClickListener {
                val name = generateOperatorName()
                if (name.isNotEmpty()) operatorNameEdit.setText(name)
                updateFakeSimText()
            }
        }
        operatorRow.addView(operatorNameEdit)
        operatorRow.addView(operatorGenerateButton)
        container.addView(operatorRow.apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
        }, insertAt++)

        container.addView(sectionLabel("Fake SIM (what clones report)"), insertAt++)
        fakeSimText = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
            textSize = 14f
        }
        container.addView(fakeSimText, insertAt++)
        // Patch 23: Generate button for the subscription block —
        // regenerates the phone number, IMSI and operator name for
        // the selected country (hand-typed values are kept; clear a
        // field first to regenerate it). The summary refreshes at
        // once, so it never shows the old values.
        container.addView(sectionHint("Generate regenerates the phone number, IMSI and operator name for the selected country. Values typed by hand are kept."), insertAt++)
        val simGenerateButton = android.widget.Button(this).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) }
            text = getString(R.string.user_profile_generate)
            setOnClickListener { regenerateSubscriptionFromCountry() }
        }
        container.addView(simGenerateButton, insertAt++)

        container.addView(sectionLabel("Wi-Fi scan networks"), insertAt++)
        container.addView(sectionHint("Comma-separated network names clones report as nearby Wi-Fi. Empty means country-coded networks are made up for this user."), insertAt++)
        scanSsidsEdit = EditText(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
            hint = "e.g. JP-HomeWiFi-1234, JP-MyWiFi-5678"
            inputType = InputType.TYPE_CLASS_TEXT
        }
        container.addView(scanSsidsEdit, insertAt++)
    }

    /** The form's vertical LinearLayout: root ConstraintLayout -> ScrollView -> LinearLayout. */
    private fun profileFormContainer(): ViewGroup? {
        val root = viewBinding.root
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i)
            if (child is android.widget.ScrollView && child.childCount > 0) {
                return child.getChildAt(0) as? ViewGroup
            }
        }
        return null
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun sectionLabel(text: String): TextView = TextView(this).apply {
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) }
        textSize = 16f
        setText(text)
    }

    private fun sectionHint(text: String): TextView = TextView(this).apply {
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
        textSize = 14f
        setText(text)
    }

    /** A random screen preset (never System default). */
    private fun generateScreen(): Triple<Int, Int, Int> {
        val presets = screenOptions.mapNotNull { it.first }
        return presets[java.security.SecureRandom().nextInt(presets.size)]
    }

    /** 16 random bytes as 32 hex characters. */
    private fun generateWidevineId(): String {
        val bytes = ByteArray(16)
        java.security.SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /**
     * Patch 27 — the Widevine systemId for the model on screen:
     * the device-table decimal for a table model, else the
     * effective getter's derivation (a stable small decimal for
     * a hand-typed model, never the phone's real value). A blank
     * stored value means "derive from the current model".
     */
    private fun generateSystemId(): String {
        val model = modelEdit.text.toString().trim().ifEmpty { null }
        return VirtualUserSettings.systemIdForModel(model)
            ?: VirtualUserSettings.effectiveSystemId(currentUserID(), null)
    }

    /** Patch 27 — 16 random bytes as 32 hex characters, same style as generateWidevineId. */
    private fun generateProvisioningId(): String {
        val bytes = ByteArray(16)
        java.security.SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /** Patch 27 — 16 random bytes as 32 hex characters, same style as generateWidevineId. */
    private fun generateServiceCertificate(): String {
        val bytes = ByteArray(16)
        java.security.SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /** Patch 27 — the Widevine security level for the model on screen ("L1" for every table row today). */
    private fun generateSecurityLevel(): String {
        val model = modelEdit.text.toString().trim().ifEmpty { null }
        return VirtualUserSettings.securityLevelForModel(model) ?: "L1"
    }

    /**
     * Patch 27 — model-change re-roll for the stored systemId.
     * The engine has no hook point for a model change, so the UI
     * owns it (see the comment above systemIdForModel in
     * VirtualUserSettings). Only a value that still holds a
     * device-table systemId is re-rolled — a hand-typed value is
     * never touched, and a blank field needs nothing (the
     * effective getter derives from the current model
     * automatically). When the new model is not a table row there
     * is no table value to take, so the field is cleared instead
     * of keeping the old model's id — blank auto-derives a stable
     * decimal for the new model at runtime.
     */
    private fun rerollSystemIdForNewModel() {
        if (!::modelEdit.isInitialized) return
        val current = viewBinding.systemIdEdit.text.toString().trim()
        if (current.isEmpty()) return
        if (!VirtualUserSettings.isAutoSystemId(current)) return
        val model = modelEdit.text.toString().trim().ifEmpty { null }
        val next = VirtualUserSettings.systemIdForModel(model)
        if (next != null) viewBinding.systemIdEdit.setText(next)
        else viewBinding.systemIdEdit.setText("")
    }

    /** 15 digits. With a country, MCC + "01" + 10 random digits, so the IMSI matches the country; without one, 15 random digits, the first never zero. */
    private fun generateImsi(countryCode: String? = selectedCountry()): String {
        val random = java.security.SecureRandom()
        val mcc = countryCode?.let { VirtualUserSettings.mccForCountry(it) }
        if (mcc != null) {
            val digits = IntArray(10) { random.nextInt(10) }
            return mcc + "01" + digits.joinToString("")
        }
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

    /** A hostname (letters, digits, hyphens and dots) or an IPv4 address. */
    private fun isValidProxyHost(host: String): Boolean {
        if (host.isEmpty() || host.length > 253) return false
        if (host.contains(":") || host.contains(" ") || host.contains("_")) return false
        if (host.startsWith(".") || host.endsWith(".") || host.contains("..")) return false
        // An all-digits-and-dots value must be a real IPv4 address,
        // so 999.999.999.999 is rejected instead of passing as a
        // hostname; anything with a letter goes through the hostname
        // check below. An IPv6 literal is not accepted here — the
        // engine expects a plain hostname or IPv4 address.
        if (host.all { it.isDigit() || it == '.' }) return isValidIpv4(host)
        return host.matches(Regex("[A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?(\\.[A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?)*"))
    }

    private fun isValidIpv4(host: String): Boolean {
        val parts = host.split(".")
        if (parts.size != 4) return false
        for (part in parts) {
            if (part.isEmpty() || part.length > 3) return false
            if (part.length > 1 && part.startsWith("0")) return false
            val value = part.toIntOrNull() ?: return false
            if (value !in 0..255) return false
        }
        return true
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
        val widevineId = viewBinding.widevineIdEdit.text.toString().trim().toLowerCase()
        if (widevineId.isNotEmpty() && !widevineId.matches(Regex("[0-9a-f]{32}"))) {
            toast(R.string.user_profile_invalid_widevine_id)
            return
        }
        // Patch 27: the model on screen is final here — if the
        // stored systemId still holds an auto value for another
        // model (e.g. the model was typed by hand), re-roll it to
        // this model's table value now. Hand-typed values are
        // kept; a blank field stays blank (it auto-derives from
        // the model at runtime).
        rerollSystemIdForNewModel()
        val systemId = viewBinding.systemIdEdit.text.toString().trim()
        if (systemId.isNotEmpty() && !VirtualUserSettings.isDecimalString(systemId)) {
            toast(R.string.user_profile_invalid_system_id)
            return
        }
        val provisioningId = viewBinding.provisioningIdEdit.text.toString().trim().toLowerCase()
        if (provisioningId.isNotEmpty() && !provisioningId.matches(Regex("[0-9a-f]{32}"))) {
            toast(R.string.user_profile_invalid_provisioning_id)
            return
        }
        val serviceCertificate = viewBinding.serviceCertificateEdit.text.toString().trim().toLowerCase()
        if (serviceCertificate.isNotEmpty() && !serviceCertificate.matches(Regex("[0-9a-f]{32}"))) {
            toast(R.string.user_profile_invalid_service_certificate)
            return
        }
        val securityLevel = viewBinding.securityLevelEdit.text.toString().trim().toUpperCase()
        if (securityLevel.isNotEmpty() && securityLevel != "L1" && securityLevel != "L3") {
            toast(R.string.user_profile_invalid_security_level)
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
        val deviceName = viewBinding.deviceNameEdit.text.toString().trim()
        if (deviceName.length > 32) {
            toast(R.string.user_profile_invalid_device_name)
            return
        }
        val operatorName = operatorNameEdit.text.toString().trim()
        if (operatorName.length > 32) {
            toast("Operator name must be 32 characters or fewer.")
            return
        }
        val scanSsidList = VirtualProfileStore.parseScanSsids(scanSsidsEdit.text.toString())
        if (scanSsidList.any { it.length > 32 }) {
            toast("Each scan network name must be 32 characters or fewer.")
            return
        }
        // Patch 24: device-identity overrides. Lengths match the
        // EditText filters above; anything longer cannot be typed.
        val model = modelEdit.text.toString().trim()
        if (model.length > 64) {
            toast("Model must be 64 characters or fewer.")
            return
        }
        val brand = brandEdit.text.toString().trim()
        if (brand.length > 64) {
            toast("Brand must be 64 characters or fewer.")
            return
        }
        val device = deviceEdit.text.toString().trim()
        if (device.length > 64) {
            toast("Device must be 64 characters or fewer.")
            return
        }
        val manufacturer = manufacturerEdit.text.toString().trim()
        if (manufacturer.length > 64) {
            toast("Manufacturer must be 64 characters or fewer.")
            return
        }
        val productName = productNameEdit.text.toString().trim()
        if (productName.length > 64) {
            toast("Product must be 64 characters or fewer.")
            return
        }
        val buildId = buildIdEdit.text.toString().trim()
        if (buildId.length > 64) {
            toast("Build ID must be 64 characters or fewer.")
            return
        }
        val fingerprint = fingerprintEdit.text.toString().trim()
        if (fingerprint.length > 128) {
            toast("Fingerprint must be 128 characters or fewer.")
            return
        }
        val serial = serialEdit.text.toString().trim()
        if (serial.length > 32) {
            toast("Serial must be 32 characters or fewer.")
            return
        }
        val userAgent = userAgentEdit.text.toString().trim()
        if (userAgent.length > 512) {
            toast("User agent must be 512 characters or fewer.")
            return
        }
        // Patch 30: C Lab camera/mic settings. When the section
        // was not built (Xposed off or C Lab not installed /
        // enabled), the stored values are reused untouched — the
        // user never loses a saved camera choice because the
        // section hid. When it was built, an emptied field saves
        // as empty (not restored from storage).
        val storedClab = VirtualProfileStore.getSettings(this, currentUserID())
        val cameraEnabled = cameraEnabledSwitch?.isChecked ?: storedClab.cameraEnabled
        val cameraSourceType = cameraSourceSpinner?.let { cameraSourceOptions[it.selectedItemPosition].first }
            ?: storedClab.cameraSourceType
        var cameraMediaPath: String? = if (cameraMediaEdit != null) {
            cameraMediaEdit!!.text.toString().trim().ifEmpty { null }
        } else {
            storedClab.cameraMediaPath
        }
        val cameraRotation = cameraRotationSpinner?.let { cameraRotationOptions[it.selectedItemPosition].first }
            ?: storedClab.cameraRotation
        val cameraMirror = cameraMirrorSwitch?.isChecked ?: storedClab.cameraMirror
        val micSource = micSourceSpinner?.let { micSourceOptions[it.selectedItemPosition].first }
            ?: storedClab.micSource
        var micAudioPath: String? = if (micAudioEdit != null) {
            micAudioEdit!!.text.toString().trim().ifEmpty { null }
        } else {
            storedClab.micAudioPath
        }
        val micLoop = micLoopSwitch?.isChecked ?: storedClab.micLoop
        if ((cameraMediaPath?.length ?: 0) > 512) {
            toast("Camera media path must be 512 characters or fewer.")
            return
        }
        if ((micAudioPath?.length ?: 0) > 512) {
            toast("Mic audio path must be 512 characters or fewer.")
            return
        }
        // A pasted content:// URI is copied into the host
        // xposed_remote dir now (the clone process cannot open a
        // SAF URI); a plain file path is copied there too when it
        // exists, so the clone reads the copy instead of a path
        // the IO redirect would remap (e.g. /sdcard). A failed
        // content copy aborts the save — a saved dead URI would
        // only pretend the camera is faked. A failed plain-file
        // copy keeps the typed path (best effort).
        if (cameraMediaPath != null && cameraMediaPath.startsWith("content://")) {
            val copied = CLabSettingsWriter.ensureHostCopy(this, currentUserID(), cameraMediaPath, "camera")
            if (copied == null) {
                toast("Could not copy the camera media file.")
                return
            }
            cameraMediaPath = copied
        } else if (cameraMediaPath != null) {
            cameraMediaPath = CLabSettingsWriter.copyFileToHostDir(this, currentUserID(), cameraMediaPath, "camera")
        }
        if (micAudioPath != null && micAudioPath.startsWith("content://")) {
            val copied = CLabSettingsWriter.ensureHostCopy(this, currentUserID(), micAudioPath, "mic")
            if (copied == null) {
                toast("Could not copy the mic audio file.")
                return
            }
            micAudioPath = copied
        } else if (micAudioPath != null) {
            micAudioPath = CLabSettingsWriter.copyFileToHostDir(this, currentUserID(), micAudioPath, "mic")
        }
        val localIp = viewBinding.localIpEdit.text.toString().trim()
        if (localIp.isNotEmpty() && !VirtualUserSettings.isValidLocalIp(localIp)) {
            toast(R.string.user_profile_invalid_local_ip)
            return
        }
        val screen = selectedScreen()
        val proxyHost = viewBinding.proxyHostEdit.text.toString().trim()
        val proxyPortText = viewBinding.proxyPortEdit.text.toString().trim()
        val proxyPort = proxyPortText.toIntOrNull()
        if (proxyHost.isNotEmpty() && !isValidProxyHost(proxyHost)) {
            toast(R.string.user_profile_invalid_proxy_host)
            return
        }
        if (proxyHost.isEmpty() && proxyPortText.isNotEmpty()) {
            toast(R.string.user_profile_invalid_proxy)
            return
        }
        if (proxyPortText.isNotEmpty() && (proxyPort == null || proxyPort !in 1..65535)) {
            toast(R.string.user_profile_invalid_proxy)
            return
        }
        // Patch 31: proxy credentials / country. The password is
        // NOT trimmed (it may contain spaces); the username and
        // the country are. Credentials without a host are a
        // mistake, and a password without a username is
        // meaningless — both are rejected, never silently dropped.
        // The type always has a value (spinner, HTTP default).
        // The country is only a 2-letter code when set; an empty
        // country is fine (the proxy simply has no country tag).
        val proxyUser = viewBinding.proxyUserEdit.text.toString().trim()
        val proxyPass = viewBinding.proxyPassEdit.text.toString()
        val proxyType = if (viewBinding.proxyTypeSpinner.selectedItemPosition == 1) "SOCKS" else "HTTP"
        val proxyCountry = viewBinding.proxyCountryEdit.text.toString().trim().toUpperCase()
        if (proxyHost.isEmpty() && (proxyUser.isNotEmpty() || proxyPass.isNotEmpty())) {
            toast(R.string.user_profile_invalid_proxy_auth)
            return
        }
        if (proxyUser.isEmpty() && proxyPass.isNotEmpty()) {
            toast(R.string.user_profile_invalid_proxy_auth)
            return
        }
        if (proxyCountry.isNotEmpty() && !VirtualUserSettings.isValidProxyCountry(proxyCountry)) {
            toast(R.string.user_profile_invalid_proxy_country)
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
            // Patch 31: credentials / type / country. The type and
            // the country are stored even without a host, so the
            // choice survives until the user adds a host; the
            // credentials are stored only with a host (the
            // validation above rejects them without one).
            proxyUser = proxyUser.ifEmpty { null },
            proxyPass = if (proxyPass.isEmpty()) null else proxyPass,
            proxyType = proxyType,
            proxyCountry = proxyCountry.ifEmpty { null },
            imei = imei.ifEmpty { null },
            meid = meid.ifEmpty { null },
            imsi = imsi.ifEmpty { null },
            phoneNumber = phoneNumber.ifEmpty { null },
            wifiSsid = wifiSsid.ifEmpty { null },
            widevineId = widevineId.ifEmpty { null },
            systemId = systemId.ifEmpty { null },
            provisioningId = provisioningId.ifEmpty { null },
            serviceCertificate = serviceCertificate.ifEmpty { null },
            securityLevel = securityLevel.ifEmpty { null },
            deviceName = deviceName.ifEmpty { null },
            localIp = localIp.ifEmpty { null },
            screenWidth = screen?.first,
            screenHeight = screen?.second,
            screenDensityDpi = screen?.third,
            configured = true,
            operatorName = operatorName.ifEmpty { null },
            scanSsids = if (scanSsidList.isEmpty()) null else scanSsidList.joinToString(", "),
            model = model.ifEmpty { null },
            brand = brand.ifEmpty { null },
            device = device.ifEmpty { null },
            manufacturer = manufacturer.ifEmpty { null },
            productName = productName.ifEmpty { null },
            buildId = buildId.ifEmpty { null },
            fingerprint = fingerprint.ifEmpty { null },
            serial = serial.ifEmpty { null },
            userAgent = userAgent.ifEmpty { null },
            cameraEnabled = cameraEnabled,
            cameraSourceType = cameraSourceType,
            cameraMediaPath = cameraMediaPath,
            cameraRotation = cameraRotation,
            cameraMirror = cameraMirror,
            micSource = micSource,
            micAudioPath = micAudioPath,
            micLoop = micLoop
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
            // Patch 30: write the fork's fallback settings before
            // any clone launches (the fork reads them at first
            // Context attach). Best effort — the in-process
            // VirtualUserSettings path carries the same values.
            CLabSettingsWriter.writeRemotePrefs(
                this, currentUserID(),
                cameraEnabled == true,
                cameraMediaPath,
                cameraMirror != false,
                cameraRotation ?: 0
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
