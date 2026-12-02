package top.niunaijun.blackbox.app;

import java.util.Locale;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.utils.Md5Utils;

/**
 * Holds the per-virtual-user settings chosen in CloneLab's user profile
 * (language tag, country code, Android ID, Wi-Fi MAC) for the current
 * virtual-app process.
 *
 * Set once by BlackBoxLoader before the cloned app starts, read by the
 * locale / telephony / settings / Wi-Fi service proxies in the same
 * process. Process-local only: every clone process sets its own values
 * from its own userId, so one user's settings can never leak into
 * another user's clone. A value is null when the user left that setting
 * on system default (or, for the MAC, on the built-in fake value).
 *
 * The effective* helpers below are the single source of truth for the
 * values the hooks report: the telephony / MediaDrm hooks call them,
 * and the Diagnostics identity view calls them too, so what the user
 * sees in Diagnostics is exactly what a clone reports.
 */
public class VirtualUserSettings {
    private static volatile String sLocaleTag;
    private static volatile String sCountryCode;
    private static volatile String sAndroidId;
    private static volatile String sMacAddress;
    private static volatile String sImei;
    private static volatile String sMeid;
    private static volatile String sImsi;
    private static volatile String sPhoneNumber;
    private static volatile String sSsid;
    private static volatile String sWidevineId;
    private static volatile String sDeviceName;
    private static volatile String sLocalIp;
    private static volatile Integer sScreenWidth;
    private static volatile Integer sScreenHeight;
    private static volatile Integer sScreenDensityDpi;

    public static void setLocaleTag(String tag) {
        sLocaleTag = tag;
    }

    public static String getLocaleTag() {
        return sLocaleTag;
    }

    public static void setCountryCode(String code) {
        sCountryCode = code;
    }

    public static String getCountryCode() {
        return sCountryCode;
    }

    public static void setAndroidId(String androidId) {
        sAndroidId = androidId;
    }

    public static String getAndroidId() {
        return sAndroidId;
    }

    public static void setMacAddress(String macAddress) {
        sMacAddress = macAddress;
    }

    public static String getMacAddress() {
        return sMacAddress;
    }

    /**
     * The built-in fake Wi-Fi MAC, used whenever the profile has no
     * custom MAC. It is the same value IWifiManagerProxy has always
     * reported for WifiInfo, so the two sources never disagree.
     */
    public static final String DEFAULT_FAKE_MAC = "ac:62:5a:82:65:c4";

    /**
     * The MAC the clones report as 6 bytes: the profile value when
     * set (format "xx:xx:xx:xx:xx:xx"), otherwise the built-in
     * fake. Never the phone's real MAC.
     */
    public static byte[] effectiveMacAddressBytes(String macAddress) {
        byte[] fallback = new byte[]{
                (byte) 0xac, (byte) 0x62, (byte) 0x5a,
                (byte) 0x82, (byte) 0x65, (byte) 0xc4};
        if (macAddress == null || macAddress.isEmpty()) {
            return fallback;
        }
        try {
            String[] parts = macAddress.split(":");
            if (parts.length != 6) {
                return fallback;
            }
            byte[] result = new byte[6];
            for (int i = 0; i < 6; i++) {
                result[i] = (byte) Integer.parseInt(parts[i], 16);
            }
            return result;
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    public static void setImei(String imei) {
        sImei = imei;
    }

    public static String getImei() {
        return sImei;
    }

    public static void setMeid(String meid) {
        sMeid = meid;
    }

    public static String getMeid() {
        return sMeid;
    }

    public static void setImsi(String imsi) {
        sImsi = imsi;
    }

    public static String getImsi() {
        return sImsi;
    }

    public static void setPhoneNumber(String phoneNumber) {
        sPhoneNumber = phoneNumber;
    }

    public static String getPhoneNumber() {
        return sPhoneNumber;
    }

    public static void setSsid(String ssid) {
        sSsid = ssid;
    }

    public static String getSsid() {
        return sSsid;
    }

    public static void setWidevineId(String widevineId) {
        sWidevineId = widevineId;
    }

    public static String getWidevineId() {
        return sWidevineId;
    }

    public static void setDeviceName(String deviceName) {
        sDeviceName = deviceName;
    }

    public static String getDeviceName() {
        return sDeviceName;
    }

    public static void setLocalIp(String localIp) {
        sLocalIp = localIp;
    }

    public static String getLocalIp() {
        return sLocalIp;
    }

    /**
     * The device name a clone reports (Settings.Global.DEVICE_NAME
     * and the Bluetooth name). A value set in the profile wins; empty
     * means the neutral name "Android" — never the phone's real
     * name, which is usually the model (e.g. "iQOO I2302T").
     */
    public static String effectiveDeviceName(String deviceName) {
        if (deviceName != null && !deviceName.isEmpty()) {
            return deviceName;
        }
        return "Android";
    }

    /**
     * The fixed private IP a clone reports in WifiInfo when the
     * profile has no local IP set. A private address is shared by
     * millions of networks, so one fixed value is a fine default;
     * it is never the phone's real local IP.
     */
    public static final String DEFAULT_FAKE_IP = "192.168.1.100";

    /**
     * True when the value is a private IPv4 address (10.x.x.x,
     * 172.16.x.x–172.31.x.x or 192.168.x.x). The profile screen
     * and the hooks share this check, so a saved value is always
     * one the hook will actually use.
     */
    public static boolean isValidLocalIp(String ip) {
        if (ip == null) {
            return false;
        }
        String[] parts = ip.split("\\.");
        if (parts.length != 4) {
            return false;
        }
        int[] octets = new int[4];
        try {
            for (int i = 0; i < 4; i++) {
                if (parts[i].isEmpty() || parts[i].length() > 3) {
                    return false;
                }
                octets[i] = Integer.parseInt(parts[i]);
                if (octets[i] < 0 || octets[i] > 255) {
                    return false;
                }
            }
        } catch (NumberFormatException ignored) {
            return false;
        }
        if (octets[0] == 10) {
            return true;
        }
        if (octets[0] == 172 && octets[1] >= 16 && octets[1] <= 31) {
            return true;
        }
        if (octets[0] == 192 && octets[1] == 168) {
            return true;
        }
        return false;
    }

    /**
     * The local IP a clone reports: the profile value when set and
     * a valid private address, otherwise the fixed fake default.
     * A private address has no country of its own, so the profile
     * value is a random 192.168.x.x — it only has to differ from
     * the phone's real local IP, which it always does.
     */
    public static String effectiveLocalIp(String localIp) {
        if (isValidLocalIp(localIp)) {
            return localIp;
        }
        return DEFAULT_FAKE_IP;
    }

    /**
     * The screen a clone reports (null = the phone's real screen).
     * Width/height in pixels, density in dpi. Set from the profile;
     * only the main display (id 0) is faked, and the real window
     * frame is left alone, so the app still fills the real screen.
     */
    public static void setScreenWidth(Integer width) {
        sScreenWidth = width;
    }

    public static Integer getScreenWidth() {
        return sScreenWidth;
    }

    public static void setScreenHeight(Integer height) {
        sScreenHeight = height;
    }

    public static Integer getScreenHeight() {
        return sScreenHeight;
    }

    public static void setScreenDensityDpi(Integer dpi) {
        sScreenDensityDpi = dpi;
    }

    public static Integer getScreenDensityDpi() {
        return sScreenDensityDpi;
    }

    public static void clear() {
        sLocaleTag = null;
        sCountryCode = null;
        sAndroidId = null;
        sMacAddress = null;
        sImei = null;
        sMeid = null;
        sImsi = null;
        sPhoneNumber = null;
        sSsid = null;
        sWidevineId = null;
        sDeviceName = null;
        sLocalIp = null;
        sScreenWidth = null;
        sScreenHeight = null;
        sScreenDensityDpi = null;
    }

    /**
     * The operator code (MCC+MNC, e.g. "47001") a clone reports for
     * these settings. Follows the profile country when one is set
     * (MCC table + "01"), otherwise the first 5 digits of a custom
     * IMSI, otherwise null — the caller then falls back to the real
     * operator, as before. The real code leaks the country (470 =
     * Bangladesh) and the carrier, so a clone with a foreign profile
     * country must not report it.
     */
    public static String effectiveOperatorCode(String countryCode, String imsi) {
        if (countryCode != null && !countryCode.isEmpty()) {
            String mcc = mccForCountry(countryCode.toUpperCase(Locale.US));
            if (mcc != null) {
                return mcc + "01";
            }
        }
        if (imsi != null && imsi.length() >= 5) {
            return imsi.substring(0, 5);
        }
        return null;
    }

    // Public so the profile screen can build a country-consistent IMSI
    // (MCC prefix) for the selected country.
    public static String mccForCountry(String country) {
        switch (country) {
            case "BD": return "470";
            case "IN": return "404";
            case "PK": return "410";
            case "FI": return "244";
            case "GB": return "234";
            case "US": return "310";
            case "DE": return "262";
            case "FR": return "208";
            case "ES": return "214";
            case "IT": return "222";
            case "NL": return "204";
            case "SE": return "240";
            case "NO": return "242";
            case "DK": return "238";
            case "RU": return "250";
            case "UA": return "255";
            case "TR": return "286";
            case "SA": return "420";
            case "AE": return "424";
            case "EG": return "602";
            case "NG": return "621";
            case "BR": return "724";
            case "MX": return "334";
            case "CA": return "302";
            case "AU": return "505";
            case "JP": return "440";
            case "KR": return "450";
            case "CN": return "460";
            case "ID": return "510";
            case "MY": return "502";
            case "TH": return "520";
            case "VN": return "452";
            case "PH": return "515";
            default: return null;
        }
    }

    /**
     * The SIM serial (ICCID) a clone reports for this IMSI: "89" +
     * the first 15 IMSI digits + "01" when a custom IMSI is set, else
     * a fixed fake. Never the real serial.
     */
    public static String effectiveSimSerial(String imsi) {
        if (imsi != null && imsi.length() >= 15) {
            return "89" + imsi.substring(0, 15) + "01";
        }
        return "8991000000000000000";
    }

    public static boolean isWidevineHex(String value) {
        if (value == null || value.length() != 32) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean hex = (c >= '0' && c <= '9')
                    || (c >= 'a' && c <= 'f')
                    || (c >= 'A' && c <= 'F');
            if (!hex) {
                return false;
            }
        }
        return true;
    }

    /**
     * The Widevine device ID (32 hex characters) a clone reports.
     * A value set in the profile wins, so the user can regenerate it
     * for a fresh identity. Otherwise a stable per-user ID is derived
     * from the user and the host package — never the phone's real
     * hardware ID, so clearing a clone's data alone never brings the
     * real ID back. Identical bytes to the Patch 12 MD5 fallback.
     */
    public static String effectiveWidevineHex(int userId, String widevineHex) {
        if (isWidevineHex(widevineHex)) {
            return widevineHex.toLowerCase(Locale.US);
        }
        String md5 = Md5Utils.md5("widevine-device-id:" + userId + ":"
                + BlackBoxCore.getHostPkg());
        if (md5 == null) {
            return "00000000000000000000000000000000";
        }
        return md5.toLowerCase(Locale.US);
    }

    public static byte[] effectiveWidevineId(int userId, String widevineHex) {
        return hexToBytes(effectiveWidevineHex(userId, widevineHex));
    }

    private static byte[] hexToBytes(String hex) {
        if (hex == null) {
            return new byte[16];
        }
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) {
            int hi = Character.digit(hex.charAt(i * 2), 16);
            int lo = Character.digit(hex.charAt(i * 2 + 1), 16);
            out[i] = (byte) ((hi << 4) + lo);
        }
        return out;
    }
}
