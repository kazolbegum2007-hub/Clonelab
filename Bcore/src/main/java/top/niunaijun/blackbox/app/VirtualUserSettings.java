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
 * on system default.
 *
 * The effective* helpers below are the single source of truth for the
 * values the hooks report: the telephony / MediaDrm hooks call them,
 * and the Diagnostics identity view calls them too, so what the user
 * sees in Diagnostics is exactly what a clone reports. When a profile
 * value is set it wins; otherwise the helper derives a stable per-user
 * fake from the userId and the host package (Patch 21) — never a value
 * shared by all users, and never the phone's real value.
 *
 * The holder must know which virtual user it serves: applyUserProfile
 * calls {@link #setCurrentUserId(int)} right after {@link #clear()} and
 * {@link #setHasProfile(boolean)} once it knows whether a Settings
 * record exists for that user. Until then the userId defaults to 0
 * and hasProfile() is false (meaning: no profile — hooks pass through
 * to the real value, as before).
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
    private static volatile int sUserId = 0;
    private static volatile boolean sHasProfile = false;

    /**
     * The virtual user this process is running as. Called by
     * applyUserProfile right after clear(); the per-user derived
     * fallbacks below are keyed on this id. No holder stored the
     * userId before Patch 21 — this is the accessor other groups
     * should use (see {@link #getCurrentUserId()}).
     */
    public static void setCurrentUserId(int userId) {
        sUserId = userId;
    }

    public static int getCurrentUserId() {
        return sUserId;
    }

    /**
     * True iff a Settings record exists for the current user. Set by
     * applyUserProfile (Group C wires it); false until then. The
     * operator / country helpers use it to tell "no profile" (pass
     * through to the real value) from "profile, but no SIM" (return
     * an empty fake).
     */
    public static void setHasProfile(boolean hasProfile) {
        sHasProfile = hasProfile;
    }

    public static boolean hasProfile() {
        return sHasProfile;
    }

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

    /**
     * The Android ID a clone reports: the profile value when set,
     * otherwise a stable per-user value — the first 16 hex chars of
     * MD5("android-id:" + userId + ":" + hostPkg). Never the phone's
     * real Android ID, and different for every virtual user.
     */
    public static String effectiveAndroidId() {
        return effectiveAndroidId(sUserId, sAndroidId);
    }

    public static String effectiveAndroidId(int userId, String androidId) {
        if (androidId != null && !androidId.isEmpty()) {
            return androidId;
        }
        String md5 = Md5Utils.md5("android-id:" + userId + ":"
                + BlackBoxCore.getHostPkg());
        if (md5 == null || md5.length() < 16) {
            return "0000000000000000";
        }
        return md5.substring(0, 16).toLowerCase(Locale.US);
    }

    public static void setMacAddress(String macAddress) {
        sMacAddress = macAddress;
    }

    public static String getMacAddress() {
        return sMacAddress;
    }

    /**
     * Legacy fixed fake MAC. Kept only so older callers and the
     * audit's fixed-fake check still compile — nothing returns it
     * any more; the per-user derived MAC below replaced it (it was
     * identical for every user, a cross-user correlator).
     */
    public static final String DEFAULT_FAKE_MAC = "ac:62:5a:82:65:c4";

    /**
     * The Wi-Fi MAC a clone reports: the profile value when set,
     * otherwise a stable per-user locally-administered unicast MAC
     * derived from the userId (first byte forced to (b &amp; 0xFE) |
     * 0x02, so the 2nd hex digit is 2/6/a/e). Never the phone's real
     * MAC, and different for every virtual user.
     */
    public static String effectiveMacAddress() {
        return effectiveMacAddress(sUserId, sMacAddress);
    }

    public static String effectiveMacAddress(int userId, String macAddress) {
        if (macAddress != null && !macAddress.isEmpty()) {
            return macAddress;
        }
        return macBytesToString(derivedMacBytes(userId));
    }

    /** First 6 bytes of MD5("mac:" + userId + ":" + hostPkg), first byte forced locally-administered unicast. */
    private static byte[] derivedMacBytes(int userId) {
        byte[] bytes = new byte[6];
        String md5 = Md5Utils.md5("mac:" + userId + ":"
                + BlackBoxCore.getHostPkg());
        if (md5 != null && md5.length() >= 12) {
            byte[] raw = hexToBytes(md5.substring(0, 12));
            System.arraycopy(raw, 0, bytes, 0, 6);
        }
        bytes[0] = (byte) ((bytes[0] & 0xFE) | 0x02);
        return bytes;
    }

    private static String macBytesToString(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < bytes.length; i++) {
            if (i > 0) {
                sb.append(':');
            }
            int v = bytes[i] & 0xFF;
            if (v < 16) {
                sb.append('0');
            }
            sb.append(Integer.toHexString(v));
        }
        return sb.toString();
    }

    /**
     * The MAC the clones report as 6 bytes: the profile value when
     * set and parseable ("xx:xx:xx:xx:xx:xx"), otherwise the
     * per-user derived MAC. Never the phone's real MAC.
     */
    public static byte[] effectiveMacAddressBytes(String macAddress) {
        return effectiveMacAddressBytes(sUserId, macAddress);
    }

    public static byte[] effectiveMacAddressBytes(int userId, String macAddress) {
        if (macAddress != null && !macAddress.isEmpty()) {
            try {
                String[] parts = macAddress.split(":");
                if (parts.length == 6) {
                    byte[] result = new byte[6];
                    for (int i = 0; i < 6; i++) {
                        if (parts[i].length() < 1 || parts[i].length() > 2) {
                            return derivedMacBytes(userId);
                        }
                        result[i] = (byte) Integer.parseInt(parts[i], 16);
                    }
                    return result;
                }
            } catch (Throwable ignored) {
                // Fall through to the derived MAC below.
            }
        }
        return derivedMacBytes(userId);
    }

    /**
     * The MAC bytes for one network interface, for the Pine
     * NetworkInterface hook and the /sys redirects (Group C calls
     * this). wlan0/wlan1 report the profile/derived MAC; p2p0/eth0
     * report a deterministic per-interface fake derived from the
     * profile MAC + the interface name — stable per user+interface
     * and never the same value on two interfaces; any other name
     * returns null (do not fake it). Never the phone's real MAC.
     */
    public static byte[] effectiveMacAddressBytesForInterface(String iface) {
        if (iface == null) {
            return null;
        }
        if ("wlan0".equals(iface) || "wlan1".equals(iface)) {
            return effectiveMacAddressBytes(sUserId, sMacAddress);
        }
        if ("p2p0".equals(iface) || "eth0".equals(iface)) {
            String seed = "mac-iface:" + effectiveMacAddress(sUserId, sMacAddress)
                    + ":" + iface;
            byte[] bytes = new byte[6];
            String md5 = Md5Utils.md5(seed);
            if (md5 != null && md5.length() >= 12) {
                byte[] raw = hexToBytes(md5.substring(0, 12));
                System.arraycopy(raw, 0, bytes, 0, 6);
            }
            bytes[0] = (byte) ((bytes[0] & 0xFE) | 0x02);
            return bytes;
        }
        return null;
    }

    public static void setImei(String imei) {
        sImei = imei;
    }

    public static String getImei() {
        return sImei;
    }

    /**
     * The IMEI a clone reports: the profile value when set, otherwise
     * 15 decimal digits derived per user from MD5("imei:" + userId +
     * ":" + hostPkg) with a valid Luhn check digit. Format-valid (unlike
     * the old shared 32-hex MD5) and different for every user.
     */
    public static String effectiveImei() {
        return effectiveImei(sUserId, sImei);
    }

    public static String effectiveImei(int userId, String imei) {
        if (imei != null && !imei.isEmpty()) {
            return imei;
        }
        String digits = md5Digits("imei:" + userId + ":"
                + BlackBoxCore.getHostPkg(), 14);
        if (digits == null) {
            return "000000000000000";
        }
        return digits + luhnCheckDigit(digits);
    }

    /**
     * Maps the first {@code count} hex chars of MD5(seed) to decimal
     * digits (hex value mod 10). Null when the digest is unavailable.
     */
    private static String md5Digits(String seed, int count) {
        String md5 = Md5Utils.md5(seed);
        if (md5 == null || md5.length() < count) {
            return null;
        }
        StringBuilder sb = new StringBuilder(count);
        for (int i = 0; i < count; i++) {
            sb.append(Character.digit(md5.charAt(i), 16) % 10);
        }
        return sb.toString();
    }

    /**
     * Luhn check digit for a 14-digit prefix of a 15-digit number
     * (IMEI/IMSI): double the digits in the even 1-based positions
     * (2, 4, ..., 14), subtract 9 when a doubled value exceeds 9.
     * Verified against the known IMEI 490154203237518 (check digit 8)
     * — the Patch 7 lesson: double the correct positions.
     */
    private static char luhnCheckDigit(String first14) {
        int sum = 0;
        for (int i = 0; i < first14.length(); i++) {
            int d = first14.charAt(i) - '0';
            if ((i + 1) % 2 == 0) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
        }
        return (char) ('0' + (10 - sum % 10) % 10);
    }

    public static void setMeid(String meid) {
        sMeid = meid;
    }

    public static String getMeid() {
        return sMeid;
    }

    /**
     * The MEID a clone reports: the profile value when set, otherwise
     * 14 hex chars derived per user from MD5("meid:" + userId + ":" +
     * hostPkg). Format-valid (unlike the old shared 32-hex MD5) and
     * different for every user.
     */
    public static String effectiveMeid() {
        return effectiveMeid(sUserId, sMeid);
    }

    public static String effectiveMeid(int userId, String meid) {
        if (meid != null && !meid.isEmpty()) {
            return meid;
        }
        String md5 = Md5Utils.md5("meid:" + userId + ":"
                + BlackBoxCore.getHostPkg());
        if (md5 == null || md5.length() < 14) {
            return "00000000000000";
        }
        return md5.substring(0, 14).toLowerCase(Locale.US);
    }

    public static void setImsi(String imsi) {
        sImsi = imsi;
    }

    public static String getImsi() {
        return sImsi;
    }

    /**
     * The IMSI a clone reports: the profile value when set, otherwise
     * 15 decimal digits — the MCC of the profile country (or "001"
     * when there is no country or it is outside the MCC table) + 11
     * per-user digits from MD5("imsi:" + userId + ":" + hostPkg) + a
     * valid Luhn check digit. Format-valid and different per user.
     */
    public static String effectiveImsi() {
        return effectiveImsi(sUserId, sImsi, sCountryCode);
    }

    public static String effectiveImsi(int userId, String imsi, String countryCode) {
        if (imsi != null && !imsi.isEmpty()) {
            return imsi;
        }
        String mcc = "001";
        if (countryCode != null && !countryCode.isEmpty()) {
            String table = mccForCountry(countryCode.toUpperCase(Locale.US));
            if (table != null) {
                mcc = table;
            }
        }
        String digits = md5Digits("imsi:" + userId + ":"
                + BlackBoxCore.getHostPkg(), 11);
        if (digits == null) {
            digits = "00000000000";
        }
        String prefix = mcc + digits;
        return prefix + luhnCheckDigit(prefix);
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
     * The fixed private IP of earlier patches. Kept only so older
     * callers still compile — nothing returns it any more; the
     * per-user derived IP below replaced it (it was identical for
     * every user, a cross-user correlator).
     */
    public static final String DEFAULT_FAKE_IP = "192.168.1.100";

    /**
     * True when the value is a private IPv4 address (10.x.x.x,
     * 172.16.x.x–172.31.x.x or 192.168.x.x). Strict (S1-D6): exactly
     * 4 groups (a trailing dot fails), digits only, no leading zeros,
     * and the last octet must not be 0 (network) or 255 (broadcast).
     * The profile screen and the hooks share this check, so a saved
     * value is always one the hook will actually use.
     */
    public static boolean isValidLocalIp(String ip) {
        if (ip == null) {
            return false;
        }
        String[] parts = ip.split("\\.", -1);
        if (parts.length != 4) {
            return false;
        }
        int[] octets = new int[4];
        for (int i = 0; i < 4; i++) {
            String part = parts[i];
            if (part.isEmpty() || part.length() > 3) {
                return false;
            }
            if (part.length() > 1 && part.charAt(0) == '0') {
                return false;
            }
            for (int j = 0; j < part.length(); j++) {
                char c = part.charAt(j);
                if (c < '0' || c > '9') {
                    return false;
                }
            }
            octets[i] = Integer.parseInt(part);
            if (octets[i] < 0 || octets[i] > 255) {
                return false;
            }
        }
        if (octets[3] == 0 || octets[3] == 255) {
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
     * a valid private address, otherwise a stable per-user
     * 192.168.x.y derived from the userId (x 0–255, y 2–254).
     * A private address has no country of its own, so the profile
     * value is a random 192.168.x.x — it only has to differ from
     * the phone's real local IP, which it always does.
     */
    public static String effectiveLocalIp(String localIp) {
        return effectiveLocalIp(sUserId, localIp);
    }

    public static String effectiveLocalIp() {
        return effectiveLocalIp(sUserId, sLocalIp);
    }

    public static String effectiveLocalIp(int userId, String localIp) {
        if (isValidLocalIp(localIp)) {
            return localIp;
        }
        return derivedLocalIp(userId);
    }

    /** 192.168.x.y from MD5("local-ip:" + userId + ":" + hostPkg): x is the first byte, y is 2 + (second byte % 253). */
    private static String derivedLocalIp(int userId) {
        int x = 1;
        int y = 2;
        String md5 = Md5Utils.md5("local-ip:" + userId + ":"
                + BlackBoxCore.getHostPkg());
        if (md5 != null && md5.length() >= 4) {
            try {
                x = Integer.parseInt(md5.substring(0, 2), 16);
                y = 2 + (Integer.parseInt(md5.substring(2, 4), 16) % 253);
            } catch (Throwable ignored) {
                // Keep the 192.168.1.2 fallback above.
            }
        }
        return "192.168." + x + "." + y;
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
        sUserId = 0;
        sHasProfile = false;
    }

    /**
     * The operator code (MCC+MNC, e.g. "47001") a clone reports.
     * NEVER null when a profile exists: null ONLY when hasProfile()
     * is false (meaning: no profile — the caller passes through to
     * the real operator); "" when a profile exists but no country or
     * IMSI can derive an operator (looks like no SIM); otherwise the
     * derived code — profile country in the MCC table → MCC + "01",
     * profile country OUTSIDE the table → generic fake "00101"
     * (S2-D-06), no country but a custom IMSI → its first 5 digits.
     * Callers must follow the rule: null → invoke/pass through the
     * real method; "" → return ""; code → return the code. The real
     * code leaks the country (470 = Bangladesh) and the carrier, so
     * a clone with a profile must never report it.
     */
    public static String effectiveOperatorCode() {
        return effectiveOperatorCode(sCountryCode, sImsi, sHasProfile);
    }

    public static String effectiveOperatorCode(String countryCode, String imsi) {
        return effectiveOperatorCode(countryCode, imsi, sHasProfile);
    }

    public static String effectiveOperatorCode(String countryCode, String imsi, boolean hasProfile) {
        if (!hasProfile) {
            return null;
        }
        if (countryCode != null && !countryCode.isEmpty()) {
            String mcc = mccForCountry(countryCode.toUpperCase(Locale.US));
            if (mcc != null) {
                return mcc + "01";
            }
            return "00101";
        }
        if (imsi != null && imsi.length() >= 5) {
            return imsi.substring(0, 5);
        }
        return "";
    }

    /**
     * The SIM/network country ISO a clone reports, lower-cased.
     * Same null/empty rule as the operator code: null ONLY when no
     * profile exists (caller passes through to the real value); ""
     * when a profile exists but no country is set; otherwise the
     * profile country.
     */
    public static String effectiveCountryIso() {
        return effectiveCountryIso(sCountryCode, sHasProfile);
    }

    public static String effectiveCountryIso(String countryCode, boolean hasProfile) {
        if (!hasProfile) {
            return null;
        }
        if (countryCode != null && !countryCode.isEmpty()) {
            return countryCode.toLowerCase(Locale.US);
        }
        return "";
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
     * The SIM serial (ICCID) a clone reports: "89" + the first 15
     * IMSI digits + "01" — from a custom IMSI when one is set, else
     * from the per-user derived IMSI. Never the real serial, and
     * different for every user (the old fixed fake was identical
     * for all users).
     */
    public static String effectiveSimSerial() {
        return effectiveSimSerial(sUserId, sImsi, sCountryCode);
    }

    public static String effectiveSimSerial(String imsi) {
        return effectiveSimSerial(sUserId, imsi, sCountryCode);
    }

    public static String effectiveSimSerial(int userId, String imsi, String countryCode) {
        if (imsi != null && imsi.length() >= 15) {
            return "89" + imsi.substring(0, 15) + "01";
        }
        String derived = effectiveImsi(userId, null, countryCode);
        return "89" + derived.substring(0, 15) + "01";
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
