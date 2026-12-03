package top.niunaijun.blackbox.app;

import java.net.InetSocketAddress;
import java.net.Proxy;
import java.util.ArrayList;
import java.util.List;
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
 * shared by all users, and never the phone's real value. Patch 24 adds
 * the same pattern for the device identity (Build model/brand/device/
 * manufacturer/product/build id/fingerprint/serial) and the WebView
 * user agent, picked per user from a small table of plausible devices.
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
    private static volatile String sSystemId;
    private static volatile String sProvisioningId;
    private static volatile String sServiceCertificate;
    private static volatile String sSecurityLevel;
    private static volatile String sDeviceName;
    private static volatile String sLocalIp;
    // Patch 32: per-user fake-location coordinates (profile value).
    // Stored profile lat/lon (the capital of the profile country,
    // or a map-picked point) — null when the profile has none.
    // The clone-start seed (BlackBoxLoader) and the GPS
    // consistency helpers below read these; the effective
    // location falls back to the profile country's capital when
    // no stored point exists.
    private static volatile Double sLocationLatitude;
    private static volatile Double sLocationLongitude;
    private static volatile String sOperatorName;
    private static volatile List<String> sScanSsids;
    private static volatile String sModel;
    private static volatile String sBrand;
    private static volatile String sDevice;
    private static volatile String sManufacturer;
    private static volatile String sProductName;
    private static volatile String sBuildId;
    private static volatile String sFingerprint;
    private static volatile String sSerial;
    private static volatile String sUserAgent;
    // Patch 31: per-user proxy (network) for this virtual user.
    // Stored profile values only — the proxy is user-supplied
    // (host, port, credentials, type, country), never derived and
    // never generated. Empty host = no proxy (current behaviour).
    // The ProxyHook (per-process ProxySelector + Authenticator)
    // and the WebView proxy override read these; the profile
    // screen writes them. The password lives ONLY here (in
    // memory, per clone process) and in the profile store — it is
    // never logged, never audited, never shown in Diagnostics.
    private static volatile String sProxyHost;
    private static volatile Integer sProxyPort;
    private static volatile String sProxyUser;
    private static volatile String sProxyPass;
    private static volatile String sProxyType;
    private static volatile String sProxyCountry;
    // Patch 30: C Lab (xCam fork) camera/mic settings for this
    // virtual user. Read by the C Lab fork's settings adapter
    // (CLabSettings — reflection, no Bcore dependency at fork
    // build time) inside the clone process, so the fork needs no
    // IPC and the values are per-user by construction. A media
    // path is a host-side file path (CLabSettingsWriter copies a
    // picked file into the host xposed_remote dir) — never a SAF
    // URI, which the clone process could not open. Country never
    // picks a media file (no natural relation); only the mic
    // audio LANGUAGE suggestion in the profile screen follows the
    // profile language. Defaults: camera off (never fake by
    // surprise), source video, rotation 0, mirror on (selfie
    // preview is mirrored by nature), mic real, mic loop on.
    private static volatile Boolean sCameraEnabled;
    private static volatile String sCameraSourceType;
    private static volatile String sCameraMediaPath;
    private static volatile Integer sCameraRotation;
    private static volatile Boolean sCameraMirror;
    private static volatile String sMicSource;
    private static volatile String sMicAudioPath;
    private static volatile Boolean sMicLoop;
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
        sSystemId = null;
        sProvisioningId = null;
        sServiceCertificate = null;
        sSecurityLevel = null;
        sDeviceName = null;
        sLocalIp = null;
        // Patch 32: per-user fake-location coordinates.
        sLocationLatitude = null;
        sLocationLongitude = null;
        sOperatorName = null;
        sScanSsids = null;
        sModel = null;
        sBrand = null;
        sDevice = null;
        sManufacturer = null;
        sProductName = null;
        sBuildId = null;
        sFingerprint = null;
        sSerial = null;
        sUserAgent = null;
        // Patch 31: per-user proxy.
        sProxyHost = null;
        sProxyPort = null;
        sProxyUser = null;
        sProxyPass = null;
        sProxyType = null;
        sProxyCountry = null;
        // Patch 30: C Lab camera/mic settings.
        sCameraEnabled = null;
        sCameraSourceType = null;
        sCameraMediaPath = null;
        sCameraRotation = null;
        sCameraMirror = null;
        sMicSource = null;
        sMicAudioPath = null;
        sMicLoop = null;
        sScreenWidth = null;
        sScreenHeight = null;
        sScreenDensityDpi = null;
        sUserId = 0;
        sHasProfile = false;
    }

    /**
     * The operator code (MCC+MNC, e.g. "47001") a clone reports.
     * NEVER null: with a profile, "" when no country or IMSI can
     * derive an operator (looks like no SIM); otherwise the derived
     * code — profile country in the MCC table → MCC + "01", profile
     * country OUTSIDE the table → generic fake "00101" (S2-D-06), no
     * country but a custom IMSI → its first 5 digits. Patch 22: with
     * NO profile, the code derives from the per-user IMSI (MCC 001
     * + per-user digits) instead of passing through to the real
     * operator — two users without a profile still get different
     * codes, and the real carrier never leaks. Callers must follow
     * the rule: "" → return ""; code → return the code.
     */
    public static String effectiveOperatorCode() {
        return effectiveOperatorCode(sCountryCode, sImsi, sHasProfile);
    }

    public static String effectiveOperatorCode(String countryCode, String imsi) {
        return effectiveOperatorCode(countryCode, imsi, sHasProfile);
    }

    public static String effectiveOperatorCode(String countryCode, String imsi, boolean hasProfile) {
        if (!hasProfile) {
            // Patch 22: no profile — never the real operator. Derive
            // from the per-user IMSI (MCC 001 + per-user digits), so
            // two users without a profile still get different codes.
            // effectiveImsi() is always 15 digits; "00101" below is
            // unreachable defensive fallback, never a live value.
            String derived = effectiveImsi();
            if (derived != null && derived.length() >= 5) {
                return derived.substring(0, 5);
            }
            return "00101";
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
     * NEVER null (Patch 22): "" when no profile exists (no country
     * to report — the real country never passes through) or when a
     * profile exists but no country is set; otherwise the profile
     * country.
     */
    public static String effectiveCountryIso() {
        return effectiveCountryIso(sCountryCode, sHasProfile);
    }

    public static String effectiveCountryIso(String countryCode, boolean hasProfile) {
        if (!hasProfile) {
            return "";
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

    // ------------------------------------------------------------------
    // Patch 22: fill the telephony / SIM / operator-name empties.
    //
    // Country rule: every filled value is the SELECTED country's
    // value — operator numeric + alpha name, phone format, IMSI MCC,
    // SIM serial derivation — using the same country tables as the
    // profile screen (UserProfileActivity.countryDefaults) and the
    // existing effectiveOperatorCode / mccForCountry mechanisms. No
    // shared/generic placeholder is ever returned as an identifier.
    // Per-user distinctness: every derived value below is keyed on
    // userId (+ host package) via Md5Utils, so two users with the
    // SAME country still get different IMSI / phone / serial / MAC /
    // SSID values, and two users with DIFFERENT countries get
    // different country values. With no country at all there is no
    // country value to report: operatorAlphaName() is "" and the
    // phone fallback is a plain 10-digit number — never a real value,
    // never one constant shared by all users (the digits still vary
    // per user). The no-profile path is the same: derived values
    // apply, never the phone's real values.
    // ------------------------------------------------------------------

    /**
     * Stored operator-name override, set from the profile screen.
     * operatorAlphaName() returns it when non-empty, else the table
     * value for the profile country.
     */
    public static void setOperatorName(String name) {
        sOperatorName = name;
    }

    public static String getOperatorName() {
        return sOperatorName;
    }

    /**
     * The carrier display name a clone reports for the profile
     * country (e.g. "SoftBank" for JP, "Telekom" for DE). "" when
     * no country is set or the country has no table entry — never a
     * generic placeholder, never the real carrier.
     *
     * Consistency with the numeric code: effectiveOperatorCode()
     * returns MCC + "01" for every country, so where the carrier
     * below actually holds MNC 01 the name and the code name the
     * same carrier (BD, PK, DE, FR, ES, IT, SE, NO, DK, RU, UA, TR,
     * SA, EG, AU, ID, TH, VN, CN). Where MNC 01 belongs to another
     * carrier — or its holder is uncertain — the name below is the
     * country's best-known largest carrier instead, and the numeric
     * code (MCC 01) and the name disagree by one MNC digit; see the
     * per-country notes. The profile screen's country table cannot
     * express a per-country MNC, so this mismatch is inherent to
     * the existing MCC + "01" mechanism, not something this patch
     * can fix without changing the numeric code other hooks and
     * Diagnostics already share.
     */
    public static String operatorAlphaName() {
        if (sOperatorName != null && !sOperatorName.isEmpty()) {
            return sOperatorName;
        }
        return operatorAlphaName(sCountryCode);
    }

    public static String operatorAlphaName(String countryCode) {
        if (countryCode == null || countryCode.isEmpty()) {
            return "";
        }
        switch (countryCode.toUpperCase(Locale.US)) {
            case "BD": return "Grameenphone"; // 47001, largest carrier.
            case "IN": return "Vodafone Idea"; // 40401; Jio is largest, MNC differs.
            case "PK": return "Jazz"; // 41001, largest carrier.
            case "FI": return "Elisa"; // MNC 01 holder uncertain; Elisa is a largest carrier.
            case "GB": return "EE"; // Largest carrier; real EE MNC is 30, not 01.
            case "US": return "T-Mobile"; // Largest carrier; real T-Mobile MNC is 260, not 01.
            case "DE": return "Telekom"; // 26201, largest carrier.
            case "FR": return "Orange"; // 20801, largest carrier.
            case "ES": return "Movistar"; // 21401, largest carrier.
            case "IT": return "TIM"; // 22201, largest carrier.
            case "NL": return "KPN"; // MNC 01 holder uncertain; KPN is the largest carrier.
            case "SE": return "Telia"; // 24001, largest carrier.
            case "NO": return "Telenor"; // 24201, largest carrier.
            case "DK": return "TDC"; // 23801, largest carrier (TDC/YouSee).
            case "RU": return "MTS"; // 25001, largest carrier.
            case "UA": return "Vodafone Ukraine"; // 25501, largest carrier (ex-MTS).
            case "TR": return "Turkcell"; // 28601, largest carrier.
            case "SA": return "STC"; // 42001, largest carrier.
            case "AE": return "Etisalat"; // MNC 01 holder uncertain; Etisalat is the largest carrier.
            case "EG": return "Orange"; // 60201, largest carrier.
            case "NG": return "MTN"; // MNC 01 holder uncertain; MTN is the largest carrier.
            case "BR": return "Vivo"; // MNC 01 holder uncertain; Vivo is the largest carrier.
            case "MX": return "Telcel"; // MNC 01 holder uncertain; Telcel is the largest carrier.
            case "CA": return "Rogers"; // MNC 01 holder uncertain; Rogers is a largest carrier.
            case "AU": return "Telstra"; // 50501, largest carrier.
            case "JP": return "SoftBank"; // Largest carrier; real SoftBank MNC is 20, not 01.
            case "KR": return "SK Telecom"; // MNC 01 holder uncertain; SK Telecom is the largest carrier.
            case "CN": return "China Unicom"; // 46001, the MNC 01 holder; China Mobile is largest.
            case "ID": return "Indosat"; // 51001, largest carrier.
            case "MY": return "Maxis"; // MNC 01 holder uncertain; Maxis is the largest carrier.
            case "TH": return "AIS"; // 52001, largest carrier.
            case "VN": return "MobiFone"; // 45201, largest carrier.
            case "PH": return "Globe"; // MNC 01 holder uncertain; Globe is the largest carrier.
            default: return "";
        }
    }

    /**
     * The fake subscription id a clone reports: one fake SIM, id
     * 1 + userId (user 0 → 1, user 1 → 2, ...). Per-user, never one
     * shared constant — the same rule as every Patch 21/22 fake, so
     * two users' clones report different subscription ids. The
     * no-arg form reads the current virtual user set by
     * applyUserProfile via setCurrentUserId() (the same static
     * current-user mechanism every other no-arg effective*()
     * helper uses); the int form is for callers that already know
     * the userId. The no-arg signature is kept: ISubProxy and
     * HookAudit call it with no arguments.
     */
    public static int fakeSubscriptionId() {
        return fakeSubscriptionId(sUserId);
    }

    public static int fakeSubscriptionId(int userId) {
        return 1 + userId;
    }

    /** The fake SIM slot index a clone reports: slot 0. */
    public static int fakeSlotIndex() {
        return 0;
    }

    /** The fake phone id a clone reports: phone 0. */
    public static int fakePhoneId() {
        return 0;
    }

    /** The fake SIM state a clone reports: TelephonyManager.SIM_STATE_READY (5). */
    public static int fakeSimState() {
        return 5;
    }

    /** The fake carrier name a clone reports: the profile carrier name. */
    public static String fakeCarrierName() {
        return operatorAlphaName();
    }

    /**
     * The line-1 (own) number a clone reports: the profile number
     * when set, otherwise a stable per-user number derived from the
     * profile country — dial code + subscriber digits + first-digit
     * range exactly as the profile screen generates them
     * (UserProfileActivity.generatePhoneNumber / countryDefaults),
     * with the digits drawn from MD5("line1:" + userId + ":" +
     * hostPkg) instead of a random generator, so the number is
     * stable per user, different for every user in the same country,
     * and in the right national format for the country. No country
     * means a plain 10-digit number (first digit 1-9), mirroring
     * the profile screen's no-country fallback. Never the real
     * number, never null. No Luhn check applies to a phone number.
     */
    public static String effectiveLine1Number() {
        if (sPhoneNumber != null && !sPhoneNumber.isEmpty()) {
            return sPhoneNumber;
        }
        return derivedLine1Number(sUserId, sCountryCode);
    }

    private static String derivedLine1Number(int userId, String countryCode) {
        String dial = null;
        int digits = 10;
        int firstMin = 1;
        int firstMax = 9;
        if (countryCode != null && !countryCode.isEmpty()) {
            switch (countryCode.toUpperCase(Locale.US)) {
                case "BD": dial = "880"; digits = 10; firstMin = 1; firstMax = 1; break;
                case "IN": dial = "91"; digits = 10; firstMin = 6; firstMax = 9; break;
                case "PK": dial = "92"; digits = 10; firstMin = 3; firstMax = 3; break;
                case "FI": dial = "358"; digits = 9; firstMin = 4; firstMax = 5; break;
                case "GB": dial = "44"; digits = 10; firstMin = 7; firstMax = 7; break;
                case "US": dial = "1"; digits = 10; firstMin = 2; firstMax = 9; break;
                case "DE": dial = "49"; digits = 10; firstMin = 1; firstMax = 1; break;
                case "FR": dial = "33"; digits = 9; firstMin = 6; firstMax = 7; break;
                case "ES": dial = "34"; digits = 9; firstMin = 6; firstMax = 6; break;
                case "IT": dial = "39"; digits = 10; firstMin = 3; firstMax = 3; break;
                case "NL": dial = "31"; digits = 9; firstMin = 6; firstMax = 6; break;
                case "SE": dial = "46"; digits = 9; firstMin = 7; firstMax = 7; break;
                case "NO": dial = "47"; digits = 8; firstMin = 9; firstMax = 9; break;
                case "DK": dial = "45"; digits = 8; firstMin = 2; firstMax = 9; break;
                case "RU": dial = "7"; digits = 10; firstMin = 9; firstMax = 9; break;
                case "UA": dial = "380"; digits = 9; firstMin = 6; firstMax = 6; break;
                case "TR": dial = "90"; digits = 10; firstMin = 5; firstMax = 5; break;
                case "SA": dial = "966"; digits = 9; firstMin = 5; firstMax = 5; break;
                case "AE": dial = "971"; digits = 9; firstMin = 5; firstMax = 5; break;
                case "EG": dial = "20"; digits = 10; firstMin = 1; firstMax = 1; break;
                case "NG": dial = "234"; digits = 10; firstMin = 8; firstMax = 8; break;
                case "BR": dial = "55"; digits = 11; firstMin = 9; firstMax = 9; break;
                case "MX": dial = "52"; digits = 11; firstMin = 1; firstMax = 1; break;
                case "CA": dial = "1"; digits = 10; firstMin = 2; firstMax = 9; break;
                case "AU": dial = "61"; digits = 9; firstMin = 4; firstMax = 4; break;
                case "JP": dial = "81"; digits = 10; firstMin = 8; firstMax = 9; break;
                case "KR": dial = "82"; digits = 10; firstMin = 1; firstMax = 1; break;
                case "CN": dial = "86"; digits = 11; firstMin = 1; firstMax = 1; break;
                case "ID": dial = "62"; digits = 10; firstMin = 8; firstMax = 8; break;
                case "MY": dial = "60"; digits = 9; firstMin = 1; firstMax = 1; break;
                case "TH": dial = "66"; digits = 9; firstMin = 8; firstMax = 8; break;
                case "VN": dial = "84"; digits = 9; firstMin = 9; firstMax = 9; break;
                case "PH": dial = "63"; digits = 10; firstMin = 9; firstMax = 9; break;
                default: dial = null; break;
            }
        }
        String seedDigits = md5Digits("line1:" + userId + ":"
                + BlackBoxCore.getHostPkg(), digits);
        if (seedDigits == null) {
            StringBuilder fallback = new StringBuilder(digits);
            fallback.append('1');
            for (int i = 1; i < digits; i++) {
                fallback.append('0');
            }
            seedDigits = fallback.toString();
        }
        int firstDigit = firstMin
                + ((seedDigits.charAt(0) - '0') % (firstMax - firstMin + 1));
        StringBuilder sb = new StringBuilder();
        if (dial != null) {
            sb.append('+').append(dial);
        }
        sb.append((char) ('0' + firstDigit));
        for (int i = 1; i < digits; i++) {
            sb.append(seedDigits.charAt(i));
        }
        return sb.toString();
    }

    /**
     * Stored scan-SSID override, set from the profile screen. The
     * first entry, when present, becomes the first fake scan SSID.
     */
    public static void setScanSsids(List<String> ssids) {
        sScanSsids = ssids == null ? null : new ArrayList<>(ssids);
    }

    public static List<String> getScanSsids() {
        return sScanSsids == null ? null : new ArrayList<>(sScanSsids);
    }

    /**
     * Three fake nearby Wi-Fi SSIDs. The first is the stored scan
     * override's first entry when present, else the profile SSID
     * when set, else a derived "<CC>-Home-<4hex>". The other two
     * are always derived "<CC>-Cafe-<4hex>" and "<CC>-Guest-<4hex>".
     * The country code is the profile country (upper-cased), or
     * "XX" when no country is set — so the pattern is visibly
     * country-derived — and the 4 hex chars come from
     * MD5("scan-ssid:" + userId + ":" + index + ":" + hostPkg), so
     * two users in the same country still get different SSIDs.
     * Never a bare generic constant shared by all users, never a
     * real nearby network.
     */
    public static List<String> fakeScanSsids() {
        String cc = sCountryCode != null && !sCountryCode.isEmpty()
                ? sCountryCode.toUpperCase(Locale.US) : "XX";
        List<String> out = new ArrayList<>(3);
        String first = null;
        if (sScanSsids != null && !sScanSsids.isEmpty()
                && sScanSsids.get(0) != null && !sScanSsids.get(0).isEmpty()) {
            first = sScanSsids.get(0);
        } else if (sSsid != null && !sSsid.isEmpty()) {
            first = sSsid;
        } else {
            first = cc + "-Home-" + scanHex(0);
        }
        out.add(first);
        out.add(cc + "-Cafe-" + scanHex(1));
        out.add(cc + "-Guest-" + scanHex(2));
        return out;
    }

    private static String scanHex(int index) {
        String md5 = Md5Utils.md5("scan-ssid:" + sUserId + ":" + index + ":"
                + BlackBoxCore.getHostPkg());
        if (md5 == null || md5.length() < 4) {
            return "0000";
        }
        return md5.substring(0, 4).toUpperCase(Locale.US);
    }

    /** First 6 bytes of MD5(seed), first byte forced locally-administered unicast. */
    private static byte[] derivedMacBytesForSeed(String seed) {
        byte[] bytes = new byte[6];
        String md5 = Md5Utils.md5(seed);
        if (md5 != null && md5.length() >= 12) {
            byte[] raw = hexToBytes(md5.substring(0, 12));
            System.arraycopy(raw, 0, bytes, 0, 6);
        }
        bytes[0] = (byte) ((bytes[0] & 0xFE) | 0x02);
        return bytes;
    }

    /**
     * The fake BSSID for one fake scan result: a locally-administered
     * unicast MAC derived deterministically from userId + index
     * (seed "scan-bssid:"), so it is stable per user, different for
     * every user and every index, and never the Wi-Fi MAC (a
     * different seed; equality is checked and the last byte flipped
     * if it ever collides). Never a real router's BSSID.
     */
    public static String fakeScanBssid(int index) {
        byte[] bytes = derivedMacBytesForSeed("scan-bssid:" + sUserId + ":"
                + index + ":" + BlackBoxCore.getHostPkg());
        String mac = macBytesToString(bytes);
        if (mac.equalsIgnoreCase(effectiveMacAddress())) {
            bytes[5] = (byte) (bytes[5] ^ 0x01);
            mac = macBytesToString(bytes);
        }
        return mac;
    }

    /**
     * The fake bonded Bluetooth device address: a locally-administered
     * unicast MAC derived deterministically from the userId (seed
     * "bonded-bt:"), stable per user and different for every user.
     * It is never the Wi-Fi MAC and never any fake scan BSSID (the
     * last byte is bumped until it differs from all of them).
     * Never a real device's address.
     */
    public static String fakeBondedBtAddress() {
        byte[] bytes = derivedMacBytesForSeed("bonded-bt:" + sUserId + ":"
                + BlackBoxCore.getHostPkg());
        for (int guard = 0; guard < 8; guard++) {
            String mac = macBytesToString(bytes);
            boolean clash = mac.equalsIgnoreCase(effectiveMacAddress());
            if (!clash) {
                for (int i = 0; i < 3 && !clash; i++) {
                    clash = mac.equalsIgnoreCase(fakeScanBssid(i));
                }
            }
            if (!clash) {
                return mac;
            }
            bytes[5] = (byte) (bytes[5] + 1);
        }
        return macBytesToString(bytes);
    }

    /**
     * The fake bonded Bluetooth device name: the profile device
     * name + " Headset" when one is set and it is not the neutral
     * "Android", else "Wireless Headphones".
     */
    public static String fakeBondedBtName() {
        if (sDeviceName != null && !sDeviceName.isEmpty()
                && !"Android".equals(sDeviceName)) {
            return sDeviceName + " Headset";
        }
        return "Wireless Headphones";
    }

    /**
     * The fake saved-network SSID: the profile SSID when set, else
     * the first fake scan SSID. Never the real saved network.
     */
    public static String fakeSavedSsid() {
        if (sSsid != null && !sSsid.isEmpty()) {
            return sSsid;
        }
        try {
            List<String> ssids = fakeScanSsids();
            if (ssids != null && !ssids.isEmpty()) {
                return ssids.get(0);
            }
        } catch (Throwable ignored) {
            // Fall through to "" below (no saved network).
        }
        return "";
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

    /**
     * Patch 33: no-arg form — the holder-seeded value, like
     * effectiveProvisioningHex() and effectiveServiceCertificateHex().
     * PersonaConsistency reads the holder, so it needs this form.
     */
    public static String effectiveWidevineHex() {
        return effectiveWidevineHex(sUserId, sWidevineId);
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

    // ------------------------------------------------------------------
    // Patch 27: Widevine systemId (decimal) + provisioningUniqueId +
    // serviceCertificate + securityLevel.
    //
    // systemId bug (Patch 21/24): the getPropertyString("systemId")
    // hook returned effectiveWidevineHex — a 32-hex string. A real
    // systemId is a SMALL DECIMAL provisioning id (e.g. 26759), so
    // the 32-hex value was itself a clone tell. The fix is per-MODEL:
    // each DEVICE_TABLE row carries its own decimal systemId
    // (column 8), and the hook returns that — never the widevine hex,
    // never a country-derived value. A stored override wins only
    // when it is a non-empty DECIMAL string; a stored 32-hex value
    // (left over from the old buggy hook) is ignored and the table
    // value is used instead, so the old format can never surface.
    //
    // provisioningUniqueId / serviceCertificate are byte[] properties
    // read through the same getPropertyByteArray hook as the device
    // unique id. Each derives its own 32-hex value from its own salt
    // ("widevine-provisioning:" / "widevine-service-cert:") + userId
    // + hostPkg — deliberately DIFFERENT salts from the widevine
    // device-id salt ("widevine-device-id:"), so the three values
    // never coincide with each other or with the device unique id.
    //
    // securityLevel is a getPropertyString value ("L1"/"L3"), covered
    // by the same string hook as systemId. Column 9 of the table
    // holds it ("L1" for every row — see the table comment).
    //
    // Model-change rule (same shape as Patch 23's subscription
    // rule): when the profile model changes, the stored systemId
    // must re-derive from the NEW model ONLY if it still holds the
    // OLD model's auto-generated value. There is no engine-side
    // hook point for a model change — the model is picked in the
    // profile screen (UserProfileActivity), which owns the re-roll
    // (like regenerateStaleDeviceFields on a country change). The
    // helpers for that wiring are systemIdForModel() (the table
    // value for a model, null when the model is not a table row)
    // and isAutoSystemId() (true when a value is one of the table's
    // systemIds): the UI re-rolls the stored systemId to
    // systemIdForModel(newModel) only when isAutoSystemId(old
    // stored value) is true, and never touches a hand-typed value.
    // A stored value left EMPTY needs no re-roll at all — the
    // effective* helpers below always derive from the CURRENT
    // effective model, so an empty stored value follows a model
    // change automatically.
    // ------------------------------------------------------------------

    /** True when the value is a non-empty string of decimal digits only. */
    public static boolean isDecimalString(String value) {
        if (value == null || value.isEmpty()) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    /**
     * The device-table row for a model name (column 0 match), or null
     * when the model is not one of the table rows (e.g. hand-typed).
     * The UI re-roll helpers and the effective* fallbacks share it.
     */
    public static String[] deviceRowForModel(String model) {
        if (model == null) {
            return null;
        }
        String trimmed = model.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        for (int i = 0; i < DEVICE_TABLE.length; i++) {
            if (trimmed.equals(DEVICE_TABLE[i][0])) {
                return DEVICE_TABLE[i].clone();
            }
        }
        return null;
    }

    /**
     * The table systemId (column 8) for a model name, or null when
     * the model is not a table row. UI wiring: on a model change,
     * set the stored systemId to this for the NEW model — but only
     * when the old stored value still passes isAutoSystemId().
     */
    public static String systemIdForModel(String model) {
        String[] row = deviceRowForModel(model);
        if (row == null || row.length <= 8) {
            return null;
        }
        return row[8];
    }

    /**
     * Last-resort decimal systemId (the first table row's value),
     * for hook catch-fallbacks that must return a decimal even when
     * the effective* helper itself threw — which it never does by
     * design, so this is belt-and-braces only.
     */
    public static String fallbackSystemId() {
        return DEVICE_TABLE[0][8];
    }

    /**
     * True when the value is one of the device table's systemIds
     * (column 8) — i.e. it is an auto-generated value, not one the
     * user typed by hand. A hand-typed value that happens to equal
     * a table systemId is indistinguishable from a generated one
     * (same known limit as Patch 23's subscription rule).
     */
    public static boolean isAutoSystemId(String value) {
        if (value == null || value.isEmpty()) {
            return false;
        }
        String trimmed = value.trim();
        for (int i = 0; i < DEVICE_TABLE.length; i++) {
            if (trimmed.equals(DEVICE_TABLE[i][8])) {
                return true;
            }
        }
        return false;
    }

    /** The table securityLevel (column 9) for a model name, or null when the model is not a table row. */
    public static String securityLevelForModel(String model) {
        String[] row = deviceRowForModel(model);
        if (row == null || row.length <= 9) {
            return null;
        }
        return row[9];
    }

    public static void setSystemId(String systemId) {
        sSystemId = systemId;
    }

    public static String getSystemId() {
        return sSystemId;
    }

    /**
     * The Widevine systemId a clone reports (MediaDrm
     * getPropertyString("systemId")): a SMALL DECIMAL string. The
     * stored profile value wins when it is a non-empty decimal
     * string; otherwise the device-table value for the user's
     * effective model (profile model when set, else the table row
     * picked by userId). A stored 32-hex value is NOT decimal, so
     * it is ignored — the old buggy format can never be returned.
     * A hand-typed model outside the table gets a stable small
     * decimal derived from MD5("system-id:" + userId + ":" +
     * model) (10000–99999), so the value stays decimal and stable
     * per user+model. Never throws: the last resort is the first
     * table row's systemId.
     */
    public static String effectiveSystemId() {
        return effectiveSystemId(sUserId, sSystemId);
    }

    public static String effectiveSystemId(int userId, String storedSystemId) {
        if (storedSystemId != null) {
            String trimmed = storedSystemId.trim();
            if (isDecimalString(trimmed)) {
                return trimmed;
            }
        }
        try {
            String model = effectiveModel(userId, sModel);
            String tableId = systemIdForModel(model);
            if (tableId != null) {
                return tableId;
            }
            String md5 = Md5Utils.md5("system-id:" + userId + ":" + model);
            if (md5 != null && md5.length() >= 7) {
                try {
                    long v = Long.parseLong(md5.substring(0, 7), 16) % 90000L + 10000L;
                    return String.valueOf(v);
                } catch (Throwable ignored) {
                    // Fall through to the table-row fallback below.
                }
            }
        } catch (Throwable ignored) {
            // Fall through to the table-row fallback below.
        }
        return DEVICE_TABLE[0][8];
    }

    public static void setProvisioningId(String provisioningId) {
        sProvisioningId = provisioningId;
    }

    public static String getProvisioningId() {
        return sProvisioningId;
    }

    /**
     * The Widevine provisioning unique id (32 hex) a clone reports
     * (MediaDrm getPropertyByteArray("provisioningUniqueId")): the
     * stored profile value when it is a valid 32-hex string, else
     * MD5("widevine-provisioning:" + userId + ":" + hostPkg) — a
     * different salt from the device-id derivation, so this value
     * never equals the device unique id. Same pattern as
     * effectiveWidevineHex.
     */
    public static String effectiveProvisioningHex(int userId, String stored) {
        if (isWidevineHex(stored)) {
            return stored.toLowerCase(Locale.US);
        }
        String md5 = Md5Utils.md5("widevine-provisioning:" + userId + ":"
                + BlackBoxCore.getHostPkg());
        if (md5 == null) {
            return "00000000000000000000000000000000";
        }
        return md5.toLowerCase(Locale.US);
    }

    public static String effectiveProvisioningHex() {
        return effectiveProvisioningHex(sUserId, sProvisioningId);
    }

    public static byte[] effectiveProvisioningId(int userId, String stored) {
        return hexToBytes(effectiveProvisioningHex(userId, stored));
    }

    public static byte[] effectiveProvisioningId() {
        return effectiveProvisioningId(sUserId, sProvisioningId);
    }

    public static void setServiceCertificate(String serviceCertificate) {
        sServiceCertificate = serviceCertificate;
    }

    public static String getServiceCertificate() {
        return sServiceCertificate;
    }

    /**
     * The Widevine service certificate (32 hex) a clone reports
     * (MediaDrm getPropertyByteArray("serviceCertificate")): the
     * stored profile value when it is a valid 32-hex string, else
     * MD5("widevine-service-cert:" + userId + ":" + hostPkg) — its
     * own salt, different from both the device-id and the
     * provisioning salts. Same pattern as effectiveWidevineHex.
     */
    public static String effectiveServiceCertificateHex(int userId, String stored) {
        if (isWidevineHex(stored)) {
            return stored.toLowerCase(Locale.US);
        }
        String md5 = Md5Utils.md5("widevine-service-cert:" + userId + ":"
                + BlackBoxCore.getHostPkg());
        if (md5 == null) {
            return "00000000000000000000000000000000";
        }
        return md5.toLowerCase(Locale.US);
    }

    public static String effectiveServiceCertificateHex() {
        return effectiveServiceCertificateHex(sUserId, sServiceCertificate);
    }

    public static byte[] effectiveServiceCertificate(int userId, String stored) {
        return hexToBytes(effectiveServiceCertificateHex(userId, stored));
    }

    public static byte[] effectiveServiceCertificate() {
        return effectiveServiceCertificate(sUserId, sServiceCertificate);
    }

    public static void setSecurityLevel(String securityLevel) {
        sSecurityLevel = securityLevel;
    }

    public static String getSecurityLevel() {
        return sSecurityLevel;
    }

    /**
     * The Widevine security level a clone reports (MediaDrm
     * getPropertyString("securityLevel")): "L1" or "L3". The stored
     * profile value wins when it is exactly "L1" or "L3";
     * otherwise the device-table value (column 9) for the user's
     * effective model — "L1" for every row today. Any other stored
     * value is ignored, so a typo can never surface as a level no
     * device reports. Never throws: the last resort is "L1".
     */
    public static String effectiveSecurityLevel() {
        return effectiveSecurityLevel(sUserId, sSecurityLevel);
    }

    public static String effectiveSecurityLevel(int userId, String stored) {
        if (stored != null) {
            String trimmed = stored.trim();
            if ("L1".equals(trimmed) || "L3".equals(trimmed)) {
                return trimmed;
            }
        }
        try {
            String model = effectiveModel(userId, sModel);
            String level = securityLevelForModel(model);
            if (level != null && !level.isEmpty()) {
                return level;
            }
        } catch (Throwable ignored) {
            // Fall through to "L1" below.
        }
        return "L1";
    }

    // ------------------------------------------------------------------
    // Patch 24: per-user fake device identity (Build fields) + WebView
    // user agent.
    //
    // Why: Audit 8 cause #1 — Meto still restores the old account
    // with 0 REAL in the Hook audit, because Build.MODEL/BRAND/etc.,
    // getSerialForPackage(), the WebView UA, the Firebase ID and the
    // GAID reach clones unhooked. This slice is the data side: the
    // stored manual overrides (set by the profile screen, wired into
    // the holder by applyUserProfile) plus the per-user derived
    // fallbacks the engine hooks call. The hook wiring itself lives
    // in the engine slice — until it lands, clones still report the
    // real Build fields; the Diagnostics Identity view already shows
    // the values below, because it reads these same getters.
    //
    // Country rule: a device model has no country of its own, so
    // there is no per-country model table. The derived value is
    // picked by userId from the table below, so two users get
    // different devices; a country pick in the profile screen only
    // fills empty device fields (and re-rolls values that still
    // hold a table entry from an earlier pick — see
    // UserProfileActivity.regenerateStaleDeviceFields). A value
    // typed by hand is never overwritten. The user agent is built
    // from the same fake model + the profile language/country +
    // a plausible Chrome/Android version.
    //
    // Table columns: 0 model, 1 brand, 2 device, 3 manufacturer,
    // 4 product, 5 Android version, 6 build id, 7 build number
    // (the fingerprint's incremental part), 8 Widevine systemId
    // (small decimal — Patch 27), 9 Widevine securityLevel
    // ("L1" for every row — Patch 27). Every row is one
    // real, plausible device, so model/brand/device/manufacturer/
    // product always agree with each other — a mix (e.g. a Pixel
    // model with a Samsung brand) would itself be a fingerprint.
    //
    // Patch 27 — systemId values (column 8): the real systemId is a
    // SMALL DECIMAL provisioning id, not a 32-hex string (the Patch
    // 21/24 hook returned the 32-hex widevine derivation by mistake —
    // a value no real device ever reports, so it was itself a
    // clone tell). Each row carries one plausible small decimal,
    // taken from the real values seen in the research
    // (26759, 33098, 34953, 40417, 41556, 2147483647):
    //   SM-A546B -> 26759, Pixel 7a -> 33098,
    //   Redmi Note 12 -> 34953, SM-S911B -> 40417,
    //   V2310 -> 41556, CPH2487 -> 2147483647 (2^31-1, the largest
    //   signed 32-bit value — observed as a real systemId).
    // The systemId is per-MODEL (from the device-table row), never
    // per-country: a provisioning id belongs to the device, not to
    // the SIM country. SecurityLevel (column 9) is "L1" for all 6
    // rows: most shipped devices are L1 (hardware-backed Widevine),
    // and L3 would claim software-only DRM for a flagship model —
    // a mismatch an app could spot.
    // ------------------------------------------------------------------

    private static final String[][] DEVICE_TABLE = {
        {"SM-A546B", "samsung", "a54x", "samsung", "a54xnsxx", "14", "UP1A.231005.007", "A546BXXU8DXA1", "26759", "L1"},
        {"Pixel 7a", "google", "lynx", "Google", "lynx", "14", "UP1A.231005.007", "TQ3A.230901.001", "33098", "L1"},
        {"Redmi Note 12", "Xiaomi", "topaz", "Xiaomi", "topaz_global", "13", "TKQ1.221013.002", "V14.0.5.0.TMGMIXM", "34953", "L1"},
        {"SM-S911B", "samsung", "dm1q", "samsung", "dm1qxxx", "14", "UP1A.231005.007", "S911BXXU3BWKC", "40417", "L1"},
        {"V2310", "vivo", "V2310", "vivo", "V2310", "14", "UP1A.231005.007", "V2310_13.1.8.1", "41556", "L1"},
        {"CPH2487", "OPPO", "CPH2487", "OPPO", "CPH2487", "13", "TP1A.220905.001", "CPH2487_13.1.0.581", "2147483647", "L1"}
    };

    /** Number of device rows the profile screen can pick from. */
    public static int deviceTableSize() {
        return DEVICE_TABLE.length;
    }

    /**
     * One defensive copy of a device-table row (columns as above).
     * The index wraps, so any int is safe to pass. The profile
     * screen uses this for its Generate buttons and for recognising
     * auto-generated values on a country change.
     */
    public static String[] deviceTableEntry(int index) {
        String[] row = DEVICE_TABLE[((index % DEVICE_TABLE.length)
                + DEVICE_TABLE.length) % DEVICE_TABLE.length];
        return row.clone();
    }

    /** The table row a user derives from: picked by userId only, so users differ. */
    private static String[] derivedDeviceEntry(int userId) {
        return deviceTableEntry(userId);
    }

    public static void setModel(String model) {
        sModel = model;
    }

    public static String getModel() {
        return sModel;
    }

    /**
     * The device model a clone reports (Build.MODEL): the profile
     * value when set, otherwise the table model picked by userId.
     * Never the phone's real model, and different for most users
     * (two users whose ids are 6 apart share a model — the table
     * has 6 rows — but their fingerprint/serial still differ).
     */
    public static String effectiveModel() {
        return effectiveModel(sUserId, sModel);
    }

    public static String effectiveModel(int userId, String model) {
        if (model != null && !model.isEmpty()) {
            return model;
        }
        return derivedDeviceEntry(userId)[0];
    }

    public static void setBrand(String brand) {
        sBrand = brand;
    }

    public static String getBrand() {
        return sBrand;
    }

    /** The brand a clone reports (Build.BRAND): profile value, else the table brand for the user's row. */
    public static String effectiveBrand() {
        return effectiveBrand(sUserId, sBrand);
    }

    public static String effectiveBrand(int userId, String brand) {
        if (brand != null && !brand.isEmpty()) {
            return brand;
        }
        return derivedDeviceEntry(userId)[1];
    }

    public static void setDevice(String device) {
        sDevice = device;
    }

    public static String getDevice() {
        return sDevice;
    }

    /** The device codename a clone reports (Build.DEVICE): profile value, else the table device for the user's row. */
    public static String effectiveDevice() {
        return effectiveDevice(sUserId, sDevice);
    }

    public static String effectiveDevice(int userId, String device) {
        if (device != null && !device.isEmpty()) {
            return device;
        }
        return derivedDeviceEntry(userId)[2];
    }

    public static void setManufacturer(String manufacturer) {
        sManufacturer = manufacturer;
    }

    public static String getManufacturer() {
        return sManufacturer;
    }

    /** The manufacturer a clone reports (Build.MANUFACTURER): profile value, else the table manufacturer for the user's row. */
    public static String effectiveManufacturer() {
        return effectiveManufacturer(sUserId, sManufacturer);
    }

    public static String effectiveManufacturer(int userId, String manufacturer) {
        if (manufacturer != null && !manufacturer.isEmpty()) {
            return manufacturer;
        }
        return derivedDeviceEntry(userId)[3];
    }

    public static void setProductName(String productName) {
        sProductName = productName;
    }

    public static String getProductName() {
        return sProductName;
    }

    /** The product name a clone reports (Build.PRODUCT): profile value, else the table product for the user's row. */
    public static String effectiveProductName() {
        return effectiveProductName(sUserId, sProductName);
    }

    public static String effectiveProductName(int userId, String productName) {
        if (productName != null && !productName.isEmpty()) {
            return productName;
        }
        return derivedDeviceEntry(userId)[4];
    }

    public static void setBuildId(String buildId) {
        sBuildId = buildId;
    }

    public static String getBuildId() {
        return sBuildId;
    }

    /** The build id a clone reports (Build.ID): profile value, else the table build id for the user's row. */
    public static String effectiveBuildId() {
        return effectiveBuildId(sUserId, sBuildId);
    }

    public static String effectiveBuildId(int userId, String buildId) {
        if (buildId != null && !buildId.isEmpty()) {
            return buildId;
        }
        return derivedDeviceEntry(userId)[6];
    }

    /**
     * Builds a fingerprint string from a table row plus a 4-hex
     * suffix: "brand/product/device:version/buildId/buildNumber"
     * + ":user/release-keys", where the build number's last 4
     * chars are the suffix. The profile screen passes a fresh
     * random suffix for its Generate button; effectiveFingerprint
     * passes the per-user derived suffix below, so two users on
     * the same table row still get different fingerprints.
     */
    public static String fingerprintForEntry(String[] entry, String suffix4) {
        String buildNumber = entry[7];
        String derivedNumber;
        if (buildNumber != null && buildNumber.length() > 4
                && suffix4 != null && suffix4.length() == 4) {
            derivedNumber = buildNumber.substring(0, buildNumber.length() - 4) + suffix4;
        } else {
            derivedNumber = buildNumber;
        }
        return entry[1] + "/" + entry[4] + "/" + entry[2] + ":"
                + entry[5] + "/" + entry[6] + "/" + derivedNumber
                + ":user/release-keys";
    }

    public static void setFingerprint(String fingerprint) {
        sFingerprint = fingerprint;
    }

    public static String getFingerprint() {
        return sFingerprint;
    }

    /**
     * The build fingerprint a clone reports (Build.FINGERPRINT):
     * the profile value when set, otherwise the table row's
     * fingerprint for the user, with the build number's last 4
     * chars replaced by 4 hex chars from MD5("fingerprint:" +
     * userId + ":" + hostPkg) — so the fingerprint is plausible
     * in shape and different for every user, even two users on
     * the same table row. Never the phone's real fingerprint.
     */
    public static String effectiveFingerprint() {
        return effectiveFingerprint(sUserId, sFingerprint);
    }

    public static String effectiveFingerprint(int userId, String fingerprint) {
        if (fingerprint != null && !fingerprint.isEmpty()) {
            return fingerprint;
        }
        String[] entry = derivedDeviceEntry(userId);
        String suffix = "0000";
        String md5 = Md5Utils.md5("fingerprint:" + userId + ":"
                + BlackBoxCore.getHostPkg());
        if (md5 != null && md5.length() >= 4) {
            suffix = md5.substring(0, 4).toUpperCase(Locale.US);
        }
        return fingerprintForEntry(entry, suffix);
    }

    public static void setSerial(String serial) {
        sSerial = serial;
    }

    public static String getSerial() {
        return sSerial;
    }

    /**
     * The serial a clone reports (Build.getSerial() /
     * getSerialForPackage()): the profile value when set,
     * otherwise 12 uppercase hex chars from MD5("serial:" +
     * userId + ":" + hostPkg). Alphanumeric, plausible in shape,
     * and different for every user — so the value that is
     * identical across users today (MD5(hostPkg)) stops being a
     * cross-user correlator. Never the phone's real serial.
     */
    public static String effectiveSerial() {
        return effectiveSerial(sUserId, sSerial);
    }

    public static String effectiveSerial(int userId, String serial) {
        if (serial != null && !serial.isEmpty()) {
            return serial;
        }
        String md5 = Md5Utils.md5("serial:" + userId + ":"
                + BlackBoxCore.getHostPkg());
        if (md5 == null || md5.length() < 12) {
            return "000000000000";
        }
        return md5.substring(0, 12).toUpperCase(Locale.US);
    }

    /**
     * The WebView user agent a clone reports: the stored profile
     * override when set (hand-typed in the profile screen), else
     * "Mozilla/5.0 (Linux; Android &lt;version&gt;; &lt;fake
     * model&gt; Build/ &lt;fake build id&gt;; &lt;language&gt;)
     * AppleWebKit/537.36 (KHTML, like Gecko) Chrome/&lt;version&gt;
     * Mobile Safari/537.36". The model/build id/version are the fake
     * values above (profile override wins, else the user's table
     * row); the language is the profile language + country
     * ("bn-BD", "de-DE") or "en-US" when neither is set; the
     * Chrome version is derived per user from MD5("ua:" + userId
     * + ":" + hostPkg) — major 120-135, so two users' UAs differ
     * in the Chrome build too. The "; language" token follows the
     * older Android UA shape (newer Chrome UAs omit it). The
     * WebViewUserAgentHook (Patch 24) returns this same value, so
     * Diagnostics and the wire agree.
     */
    public static String effectiveUserAgent() {
        if (sUserAgent != null && !sUserAgent.isEmpty()) {
            return sUserAgent;
        }
        return effectiveUserAgent(sUserId, sModel, sBuildId, sLocaleTag, sCountryCode);
    }

    public static void setUserAgent(String userAgent) {
        sUserAgent = userAgent;
    }

    public static String getUserAgent() {
        return sUserAgent;
    }

    // Patch 30: C Lab camera/mic settings (see the field comment
    // above). Null means "not set": camera disabled, source video,
    // no media file, rotation 0, mirror on, mic real, no audio
    // file, mic loop on. The fork reads these through the
    // reflection adapter (CLabSettings), never directly.
    public static void setCameraEnabled(Boolean enabled) {
        sCameraEnabled = enabled;
    }

    public static Boolean getCameraEnabled() {
        return sCameraEnabled;
    }

    /** True only when the user switched the camera source on. */
    public static boolean isCameraEnabled() {
        return sCameraEnabled != null && sCameraEnabled;
    }

    public static void setCameraSourceType(String sourceType) {
        sCameraSourceType = sourceType;
    }

    public static String getCameraSourceType() {
        return sCameraSourceType;
    }

    /** "video", "image" or "off" — "video" when nothing is set. */
    public static String effectiveCameraSourceType() {
        if (sCameraSourceType != null && !sCameraSourceType.isEmpty()) {
            return sCameraSourceType;
        }
        return "video";
    }

    public static void setCameraMediaPath(String mediaPath) {
        sCameraMediaPath = mediaPath;
    }

    public static String getCameraMediaPath() {
        return sCameraMediaPath;
    }

    public static void setCameraRotation(Integer rotation) {
        sCameraRotation = rotation;
    }

    public static Integer getCameraRotation() {
        return sCameraRotation;
    }

    /** 0, 90, 180 or 270 — 0 when nothing is set. */
    public static int effectiveCameraRotation() {
        if (sCameraRotation != null
                && (sCameraRotation == 0 || sCameraRotation == 90
                || sCameraRotation == 180 || sCameraRotation == 270)) {
            return sCameraRotation;
        }
        return 0;
    }

    public static void setCameraMirror(Boolean mirror) {
        sCameraMirror = mirror;
    }

    public static Boolean getCameraMirror() {
        return sCameraMirror;
    }

    /** Mirror on when nothing is set (selfie-style preview). */
    public static boolean isCameraMirror() {
        return sCameraMirror == null || sCameraMirror;
    }

    public static void setMicSource(String micSource) {
        sMicSource = micSource;
    }

    public static String getMicSource() {
        return sMicSource;
    }

    /** "mic" or "file" — "mic" (the real microphone) when nothing is set. */
    public static String effectiveMicSource() {
        if (sMicSource != null && !sMicSource.isEmpty()) {
            return sMicSource;
        }
        return "mic";
    }

    public static void setMicAudioPath(String audioPath) {
        sMicAudioPath = audioPath;
    }

    public static String getMicAudioPath() {
        return sMicAudioPath;
    }

    public static void setMicLoop(Boolean loop) {
        sMicLoop = loop;
    }

    public static Boolean getMicLoop() {
        return sMicLoop;
    }

    /** Loop on when nothing is set. */
    public static boolean isMicLoop() {
        return sMicLoop == null || sMicLoop;
    }

    public static String effectiveUserAgent(int userId, String model, String buildId,
            String languageTag, String countryCode) {
        String[] entry = derivedDeviceEntry(userId);
        String fakeModel = (model != null && !model.isEmpty()) ? model : entry[0];
        String fakeBuildId = (buildId != null && !buildId.isEmpty()) ? buildId : entry[6];
        String version = entry[5];
        String lang = "en-US";
        if (languageTag != null && !languageTag.isEmpty()) {
            if (languageTag.contains("-")) {
                lang = languageTag;
            } else if (countryCode != null && !countryCode.isEmpty()) {
                lang = languageTag + "-" + countryCode.toUpperCase(Locale.US);
            } else {
                lang = languageTag;
            }
        } else if (countryCode != null && !countryCode.isEmpty()) {
            lang = "en-" + countryCode.toUpperCase(Locale.US);
        }
        String md5 = Md5Utils.md5("ua:" + userId + ":"
                + BlackBoxCore.getHostPkg());
        int major = 120;
        int build = 6000;
        int patch = 10;
        if (md5 != null && md5.length() >= 6) {
            try {
                major = 120 + (Character.digit(md5.charAt(0), 16) % 16);
                build = 6000 + (Integer.parseInt(md5.substring(1, 4), 16) % 1000);
                patch = 10 + (Integer.parseInt(md5.substring(4, 6), 16) % 90);
            } catch (Throwable ignored) {
                // Keep the 120 / 6000 / 10 fallback above.
            }
        }
        return "Mozilla/5.0 (Linux; Android " + version + "; " + fakeModel
                + " Build/" + fakeBuildId + "; " + lang + ") AppleWebKit/537.36"
                + " (KHTML, like Gecko) Chrome/" + major + ".0." + build + "." + patch
                + " Mobile Safari/537.36";
    }

    // ------------------------------------------------------------------
    // Patch 32: camera characteristics + GPS consistency (research
    // Group 10).
    //
    // (a) CAMERA_TABLE — one row per DEVICE_TABLE row, same order,
    // keyed by the model name (column 0). Only the MAIN (wide)
    // rear camera and the single front camera are modelled: those
    // are the cameras a video-chat / camera-info app opens
    // (camera ids "0" rear, "1" front). Ultrawide / telephoto /
    // macro lenses have no row — an app that enumerates them sees
    // the real phone's values for THOSE ids only (NOT_DONE.md).
    //
    // Columns (all strings, parsed by cameraSpec()):
    //   0 model (must equal DEVICE_TABLE column 0)
    //   1 rear MP, full resolution (VERIFIED — published spec)
    //   2 rear aperture f-number (VERIFIED — published spec)
    //   3 rear sensor size, 1/x inch-type denominator (VERIFIED —
    //     published spec; 1.56 means a 1/1.56" sensor)
    //   4 rear pixel-array width (DERIVED — full-res 4:3 pixels
    //     for the MP count, e.g. 50 MP -> 8160x6120)
    //   5 rear pixel-array height (DERIVED, as column 4)
    //   6 rear focal length in mm, ACTUAL lens focal length —
    //     NOT the 35 mm-equivalent printed in spec sheets
    //     (DERIVED — f_actual = f_equiv * sensorDiag / 43.27,
    //     sensorDiag = 16 / denom mm; per-model inputs in
    //     CHANGES_BN.md)
    //   7 rear OIS "1"/"0" (VERIFIED — OIS listed in the spec or not)
    //   8 rear 4K video "1"/"0" (VERIFIED — max video resolution)
    //   9 front MP (VERIFIED)
    //  10 front aperture f-number (VERIFIED)
    //  11 front sensor size denominator (VERIFIED where published;
    //     DERIVED from MP x pixel pitch where the spec sheet does
    //     not print it — Pixel 7a and Galaxy S23 fronts)
    //  12 front pixel-array width (DERIVED, as column 4)
    //  13 front pixel-array height (DERIVED, as column 4)
    //  14 front focal length in mm (DERIVED, as column 6)
    //  15 front autofocus "1"/"0" (VERIFIED — AF listed, else
    //     fixed focus)
    //  16 front 4K video "1"/"0" (VERIFIED)
    //
    // NOT in this table (computed, so the Camera2 and Camera1
    // hooks can never disagree): physical sensor size in mm
    // (diag = 16 / denom mm, 4:3 -> w = diag*0.8, h = diag*0.6)
    // and view angles (2*atan(size / (2*focal))). Sensitivity /
    // exposure ranges are generic DERIVED values, not per-model
    // (no spec sheet publishes them): rear ISO 50-3200, front
    // ISO 50-1600; exposure 125000 ns - 30 s rear, 125000 ns -
    // 10 s front; max frame duration 1 s; colour filter RGGB (0).
    // Flash: rear LED flash true on all six models (VERIFIED),
    // front false on all six (no front LED flash on any of them —
    // "screen flash" on the Redmi Note 12 / Reno10 is not a flash
    // unit, so it does not count). All derived values are labelled
    // DERIVED in CHANGES_BN.md, never presented as real specs.
    //
    // (b) CAPITAL_TABLE — the profile countries' capitals: the
    // SAME lat/lon/timezone triples as the profile screen's
    // countryDefaults (UserProfileActivity.kt), copied verbatim
    // so the Java side and the UI can never disagree about what
    // "the capital of XX" means. A stored profile location wins
    // over the capital; the capital is the fallback when the
    // profile has a country but no stored point.
    // ------------------------------------------------------------------

    /** One camera (rear or front) of one device-table model. */
    public static final class CameraSpec {
        public final String model;
        public final boolean rear;
        public final int mp;
        public final float aperture;
        public final double sensorDenom;
        public final int pixelW;
        public final int pixelH;
        public final float focalMm;
        public final boolean ois;
        public final boolean video4K;
        public final float minFocus;

        CameraSpec(String model, boolean rear, int mp, float aperture,
                double sensorDenom, int pixelW, int pixelH,
                float focalMm, boolean ois, boolean video4K,
                float minFocus) {
            this.model = model;
            this.rear = rear;
            this.mp = mp;
            this.aperture = aperture;
            this.sensorDenom = sensorDenom;
            this.pixelW = pixelW;
            this.pixelH = pixelH;
            this.focalMm = focalMm;
            this.ois = ois;
            this.video4K = video4K;
            this.minFocus = minFocus;
        }

        /** Physical sensor size in mm, from the 1/x" type: diag = 16/x. */
        public float[] physicalSizeMm() {
            float diag = (float) (16.0 / sensorDenom);
            return new float[]{diag * 0.8f, diag * 0.6f};
        }

        /** Horizontal view angle in degrees, from sensor width + focal. */
        public float horizontalViewAngle() {
            float[] size = physicalSizeMm();
            return (float) Math.toDegrees(2.0
                    * Math.atan(size[0] / (2.0f * focalMm)));
        }

        /** Vertical view angle in degrees, from sensor height + focal. */
        public float verticalViewAngle() {
            float[] size = physicalSizeMm();
            return (float) Math.toDegrees(2.0
                    * Math.atan(size[1] / (2.0f * focalMm)));
        }
    }

    private static final String[][] CAMERA_TABLE = {
        // SM-A546B Galaxy A54: rear 50 MP f/1.8 1/1.56" 8160x6120
        // 5.5 mm OIS 4K; front 32 MP f/2.2 1/2.74" 6528x4896
        // 3.4 mm fixed-focus 4K.
        {"SM-A546B", "50", "1.8", "1.56", "8160", "6120", "5.5", "1", "1",
            "32", "2.2", "2.74", "6528", "4896", "3.4", "0", "1"},
        // Pixel 7a: rear 64 MP f/1.89 1/1.73" 9248x6936 5.6 mm OIS
        // 4K; front 13 MP f/2.2 1/2.73" (derived) 4208x3120
        // 2.7 mm fixed-focus 4K.
        {"Pixel 7a", "64", "1.89", "1.73", "9248", "6936", "5.6", "1", "1",
            "13", "2.2", "2.73", "4208", "3120", "2.7", "0", "1"},
        // Redmi Note 12: rear 48 MP f/1.8 1/2.0" 8000x6000 4.8 mm
        // no OIS 1080p; front 13 MP f/2.45 1/3.0" 4208x3120
        // 3.2 mm fixed-focus 1080p.
        {"Redmi Note 12", "48", "1.8", "2.0", "8000", "6000", "4.8", "0", "0",
            "13", "2.45", "3.0", "4208", "3120", "3.2", "0", "0"},
        // SM-S911B Galaxy S23: rear 50 MP f/1.8 1/1.56" 8160x6120
        // 5.7 mm OIS 4K; front 12 MP f/2.2 1/2.86" (derived)
        // 4000x3000 3.4 mm Dual Pixel AF 4K.
        {"SM-S911B", "50", "1.8", "1.56", "8160", "6120", "5.7", "1", "1",
            "12", "2.2", "2.86", "4000", "3000", "3.4", "1", "1"},
        // V2310 vivo V29: rear 50 MP f/1.88 1/1.56" 8160x6120
        // 5.5 mm OIS 4K; front 50 MP f/2.0 1/2.76" 8160x6120
        // 2.9 mm AF 1080p.
        {"V2310", "50", "1.88", "1.56", "8160", "6120", "5.5", "1", "1",
            "50", "2.0", "2.76", "8160", "6120", "2.9", "1", "0"},
        // CPH2487 OPPO Reno10: rear 64 MP f/1.7 1/2" 9248x6936
        // 4.6 mm no OIS 4K; front 32 MP f/2.4 1/2.74" 6528x4896
        // 3.0 mm AF 1080p.
        {"CPH2487", "64", "1.7", "2.0", "9248", "6936", "4.6", "0", "1",
            "32", "2.4", "2.74", "6528", "4896", "3.0", "1", "0"}
    };

    /**
     * The camera spec for one side of the model a clone reports
     * (effectiveModel), or null when that model has no camera row
     * (e.g. a hand-typed model override that matches no table
     * row). Null means "do not fake": the hooks pass the real
     * characteristics through rather than presenting values for
     * a different model. All six device-table models have rows.
     */
    public static CameraSpec cameraSpec(boolean rear) {
        return cameraSpecForModel(effectiveModel(), rear);
    }

    /** The camera spec for one side of the given model, or null. */
    public static CameraSpec cameraSpecForModel(String model, boolean rear) {
        if (model == null || model.isEmpty()) {
            return null;
        }
        for (int i = 0; i < CAMERA_TABLE.length; i++) {
            String[] row = CAMERA_TABLE[i];
            if (!model.equals(row[0])) {
                continue;
            }
            try {
                if (rear) {
                    // All six rear cameras have PDAF/AF: minimum
                    // focus distance 0.1 dioptres (10 cm).
                    return new CameraSpec(model, true,
                            Integer.parseInt(row[1]),
                            Float.parseFloat(row[2]),
                            Double.parseDouble(row[3]),
                            Integer.parseInt(row[4]),
                            Integer.parseInt(row[5]),
                            Float.parseFloat(row[6]),
                            "1".equals(row[7]),
                            "1".equals(row[8]),
                            0.1f);
                } else {
                    // Fixed-focus front: 0.0 dioptres; AF front:
                    // 0.1 dioptres, as the rear.
                    float minFocus = "1".equals(row[15]) ? 0.1f : 0.0f;
                    return new CameraSpec(model, false,
                            Integer.parseInt(row[9]),
                            Float.parseFloat(row[10]),
                            Double.parseDouble(row[11]),
                            Integer.parseInt(row[12]),
                            Integer.parseInt(row[13]),
                            Float.parseFloat(row[14]),
                            false,
                            "1".equals(row[16]),
                            minFocus);
                }
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }

    /**
     * One Diagnostics line for the camera characteristics a clone
     * reports: model + both cameras (MP + aperture + sensor type),
     * or the honest pass-through note when the model has no row.
     */
    public static String cameraSummary() {
        String model = effectiveModel();
        CameraSpec rear = cameraSpecForModel(model, true);
        CameraSpec front = cameraSpecForModel(model, false);
        if (rear == null || front == null) {
            return model + " — no camera row (unknown model: "
                    + "characteristics pass through real)";
        }
        return model + " — rear " + rear.mp + " MP f/" + rear.aperture
                + " (1/" + rear.sensorDenom + "\", "
                + rear.pixelW + "x" + rear.pixelH + ", " + rear.focalMm
                + " mm, flash yes, " + (rear.ois ? "OIS" : "no OIS") + ")"
                + ", front " + front.mp + " MP f/" + front.aperture
                + " (1/" + front.sensorDenom + "\", "
                + front.pixelW + "x" + front.pixelH + ", " + front.focalMm
                + " mm) — characteristics faked";
    }

    // ------------------------------------------------------------------
    // Patch 32 (b): per-user fake-location coordinates + GPS
    // consistency (research Groups 7 + 10: one persona — location
    // country == profile country == timezone country == operator
    // country).
    // ------------------------------------------------------------------

    public static void setLocationLatitude(Double latitude) {
        sLocationLatitude = latitude;
    }

    public static Double getLocationLatitude() {
        return sLocationLatitude;
    }

    public static void setLocationLongitude(Double longitude) {
        sLocationLongitude = longitude;
    }

    public static Double getLocationLongitude() {
        return sLocationLongitude;
    }

    /**
     * The latitude a clone's fake location uses: the stored
     * profile point when set, else the capital of the profile
     * country, else null (no location to fake — the clone keeps
     * real GPS unless the user set a per-app fake location).
     */
    public static Double effectiveLocationLatitude() {
        if (sLocationLatitude != null) {
            return sLocationLatitude;
        }
        double[] capital = capitalForCountry(sCountryCode);
        return capital == null ? null : Double.valueOf(capital[0]);
    }

    /** As {@link #effectiveLocationLatitude()}, for longitude. */
    public static Double effectiveLocationLongitude() {
        if (sLocationLongitude != null) {
            return sLocationLongitude;
        }
        double[] capital = capitalForCountry(sCountryCode);
        return capital == null ? null : Double.valueOf(capital[1]);
    }

    /**
     * Capital coordinates + timezone per profile country — the
     * SAME triples as the profile screen's countryDefaults,
     * copied verbatim. Columns: country, latitude, longitude,
     * IANA timezone id. Where the screen uses a same-offset zone
     * (ES/IT -> Europe/Paris, NL/SE/NO/DK -> Europe/Berlin,
     * SA -> Asia/Istanbul, MY/PH -> Asia/Singapore, CA ->
     * America/New_York, VN -> Asia/Bangkok), this table does the
     * same — the timezone check compares against THIS table, so
     * a screen-chosen timezone always matches its own country.
     */
    private static final String[][] CAPITAL_TABLE = {
        {"BD", "23.8103", "90.4125", "Asia/Dhaka"},
        {"IN", "28.6139", "77.2090", "Asia/Kolkata"},
        {"PK", "33.6844", "73.0479", "Asia/Karachi"},
        {"FI", "60.1699", "24.9384", "Europe/Helsinki"},
        {"GB", "51.5074", "-0.1278", "Europe/London"},
        {"US", "38.9072", "-77.0369", "America/New_York"},
        {"DE", "52.5200", "13.4050", "Europe/Berlin"},
        {"FR", "48.8566", "2.3522", "Europe/Paris"},
        {"ES", "40.4168", "-3.7038", "Europe/Paris"},
        {"IT", "41.9028", "12.4964", "Europe/Paris"},
        {"NL", "52.3676", "4.9041", "Europe/Berlin"},
        {"SE", "59.3293", "18.0686", "Europe/Berlin"},
        {"NO", "59.9139", "10.7522", "Europe/Berlin"},
        {"DK", "55.6761", "12.5683", "Europe/Berlin"},
        {"RU", "55.7558", "37.6173", "Europe/Moscow"},
        {"UA", "50.4501", "30.5234", "Europe/Kyiv"},
        {"TR", "39.9334", "32.8597", "Asia/Istanbul"},
        {"SA", "24.7136", "46.6753", "Asia/Istanbul"},
        {"AE", "24.4539", "54.3773", "Asia/Dubai"},
        {"EG", "30.0444", "31.2357", "Africa/Cairo"},
        {"NG", "9.0579", "7.4951", "Africa/Lagos"},
        {"BR", "-15.8267", "-47.9218", "America/Sao_Paulo"},
        {"MX", "19.4326", "-99.1332", "America/Mexico_City"},
        {"CA", "45.4215", "-75.6972", "America/New_York"},
        {"AU", "-35.2809", "149.1300", "Australia/Sydney"},
        {"JP", "35.6762", "139.6503", "Asia/Tokyo"},
        {"KR", "37.5665", "126.9780", "Asia/Seoul"},
        {"CN", "39.9042", "116.4074", "Asia/Shanghai"},
        {"ID", "-6.2088", "106.8456", "Asia/Jakarta"},
        {"MY", "3.1390", "101.6869", "Asia/Singapore"},
        {"TH", "13.7563", "100.5018", "Asia/Bangkok"},
        {"VN", "21.0278", "105.8342", "Asia/Bangkok"},
        {"PH", "14.5995", "120.9842", "Asia/Singapore"}
    };

    /** Capital {latitude, longitude} for a country, or null. */
    public static double[] capitalForCountry(String countryCode) {
        if (countryCode == null || countryCode.isEmpty()) {
            return null;
        }
        for (int i = 0; i < CAPITAL_TABLE.length; i++) {
            if (countryCode.equalsIgnoreCase(CAPITAL_TABLE[i][0])) {
                try {
                    return new double[]{
                        Double.parseDouble(CAPITAL_TABLE[i][1]),
                        Double.parseDouble(CAPITAL_TABLE[i][2])};
                } catch (Throwable ignored) {
                    return null;
                }
            }
        }
        return null;
    }

    /** The timezone id the profile screen assigns to a country, or null. */
    public static String timezoneForCountry(String countryCode) {
        if (countryCode == null || countryCode.isEmpty()) {
            return null;
        }
        for (int i = 0; i < CAPITAL_TABLE.length; i++) {
            if (countryCode.equalsIgnoreCase(CAPITAL_TABLE[i][0])) {
                return CAPITAL_TABLE[i][3];
            }
        }
        return null;
    }

    /**
     * True when the given timezone id is the one the profile
     * screen assigns to the given country. A hand-changed
     * timezone that differs from the country's table zone is a
     * MISMATCH (location/timezone/operator no longer agree).
     */
    public static boolean timezoneMatchesCountry(String timezoneId,
            String countryCode) {
        if (timezoneId == null || countryCode == null) {
            return false;
        }
        String expected = timezoneForCountry(countryCode);
        return expected != null && expected.equals(timezoneId);
    }

    /**
     * The country a lat/lon belongs to, by capital match: the
     * country whose capital is within 0.05 degrees (about 5 km)
     * on both axes. Null when the point is no capital — a
     * user-picked map point, whose country cannot be known
     * offline. Null is CUSTOM/unknown, never a mismatch: only a
     * capital of a DIFFERENT country is a mismatch.
     */
    public static String countryForLocation(double latitude,
            double longitude) {
        for (int i = 0; i < CAPITAL_TABLE.length; i++) {
            try {
                double capLat = Double.parseDouble(CAPITAL_TABLE[i][1]);
                double capLon = Double.parseDouble(CAPITAL_TABLE[i][2]);
                if (Math.abs(latitude - capLat) <= 0.05
                        && Math.abs(longitude - capLon) <= 0.05) {
                    return CAPITAL_TABLE[i][0];
                }
            } catch (Throwable ignored) {
                // Skip a malformed row, never break the lookup.
            }
        }
        return null;
    }

    /**
     * The country the effective fake location belongs to (capital
     * match), or null when there is no effective location or it
     * is a custom map point. Diagnostics uses this for the
     * MATCH/MISMATCH/CUSTOM line.
     */
    public static String effectiveLocationCountry() {
        Double lat = effectiveLocationLatitude();
        Double lon = effectiveLocationLongitude();
        if (lat == null || lon == null) {
            return null;
        }
        return countryForLocation(lat.doubleValue(), lon.doubleValue());
    }

    // ------------------------------------------------------------------
    // Patch 31: per-user proxy (network).
    //
    // The proxy is entirely user-supplied: host, port, username,
    // password, type (HTTP/SOCKS) and country. NOTHING here is
    // derived or generated — an empty host means no proxy, exactly
    // as before this patch. The profile screen owns the values
    // (VirtualProfileStore persists them); applyUserProfile pushes
    // them into this holder; the ProxyHook (per-process
    // ProxySelector + Authenticator) and the WebView proxy
    // override (WebViewUserAgentHook) read them from here.
    //
    // SECURITY: the username and password are returned by
    // getProxyUser()/getProxyPass() ONLY to the Authenticator,
    // which hands them to the configured proxy server and nowhere
    // else. No method in this file logs them; proxySummary() —
    // the one string Diagnostics and HookAudit ever see — carries
    // host:port + type only, never credentials. Any caller that
    // prints a proxy value must use proxySummary(), never the
    // raw getters.
    //
    // Country rule (research Group 7, mismatch §c): the proxy
    // country should equal the profile country — IP country =
    // GPS country = timezone = locale = MCC — so the profile
    // screen suggests the profile country when the proxy country
    // is empty. The suggestion is a default only: a hand-typed
    // proxy country is never overwritten, and nothing here
    // enforces equality (a mismatch is the user's choice, and
    // the Diagnostics line shows both countries side by side so
    // a mismatch is visible).
    // ------------------------------------------------------------------

    public static void setProxyHost(String proxyHost) {
        sProxyHost = proxyHost;
    }

    public static String getProxyHost() {
        return sProxyHost;
    }

    public static void setProxyPort(Integer proxyPort) {
        sProxyPort = proxyPort;
    }

    public static Integer getProxyPort() {
        return sProxyPort;
    }

    public static void setProxyUser(String proxyUser) {
        sProxyUser = proxyUser;
    }

    public static String getProxyUser() {
        return sProxyUser;
    }

    public static void setProxyPass(String proxyPass) {
        sProxyPass = proxyPass;
    }

    public static String getProxyPass() {
        return sProxyPass;
    }

    public static void setProxyType(String proxyType) {
        sProxyType = proxyType;
    }

    public static String getProxyType() {
        return sProxyType;
    }

    public static void setProxyCountry(String proxyCountry) {
        sProxyCountry = proxyCountry;
    }

    public static String getProxyCountry() {
        return sProxyCountry;
    }

    /**
     * The proxy port a clone uses: the stored port when it is in
     * 1..65535, else 8080 — the same default the profile screen
     * stores when the user leaves the port empty.
     */
    public static int effectiveProxyPort() {
        return effectiveProxyPort(sProxyPort);
    }

    public static int effectiveProxyPort(Integer storedPort) {
        if (storedPort != null && storedPort >= 1 && storedPort <= 65535) {
            return storedPort;
        }
        return 8080;
    }

    /**
     * The proxy type a clone uses: "SOCKS" when the stored type
     * is "SOCKS" or "SOCKS5" (case-insensitive, trimmed), "HTTP"
     * for anything else (blank, "HTTP", a typo). There is no
     * third type: an unknown value degrades to HTTP rather than
     * breaking the connection.
     */
    public static String effectiveProxyType() {
        return effectiveProxyType(sProxyType);
    }

    public static String effectiveProxyType(String storedType) {
        if (storedType != null) {
            String trimmed = storedType.trim();
            if ("SOCKS".equalsIgnoreCase(trimmed)
                    || "SOCKS5".equalsIgnoreCase(trimmed)) {
                return "SOCKS";
            }
        }
        return "HTTP";
    }

    /** True when the stored proxy type means SOCKS. */
    public static boolean proxyTypeIsSocks() {
        return "SOCKS".equals(effectiveProxyType());
    }

    /**
     * True when this user has a proxy: a non-blank host. The port
     * cannot make it false — an unset port means 8080. An empty
     * host means no proxy, exactly as before this patch.
     */
    public static boolean hasProxy() {
        return sProxyHost != null && !sProxyHost.trim().isEmpty();
    }

    /**
     * True when proxy credentials are set: a non-blank username
     * AND a non-empty password. A username without a password (or
     * the reverse) is not credentials — the profile screen rejects
     * that combination, so this is belt-and-braces only.
     */
    public static boolean hasProxyCredentials() {
        return sProxyUser != null && !sProxyUser.trim().isEmpty()
                && sProxyPass != null && !sProxyPass.isEmpty();
    }

    /**
     * The java.net.Proxy a clone routes through, or null when no
     * proxy is configured. HTTP type → Proxy.Type.HTTP (plain
     * HTTP to the proxy; https targets go through CONNECT, TLS
     * end to end inside the tunnel); SOCKS type →
     * Proxy.Type.SOCKS. Never throws: a bad host still builds an
     * (unresolved) InetSocketAddress, and any failure returns
     * null (direct) instead of breaking the caller.
     */
    public static Proxy effectiveProxy() {
        if (!hasProxy()) {
            return null;
        }
        try {
            Proxy.Type type = proxyTypeIsSocks()
                    ? Proxy.Type.SOCKS : Proxy.Type.HTTP;
            return new Proxy(type, new InetSocketAddress(
                    sProxyHost.trim(), effectiveProxyPort()));
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * The proxy country a clone's proxy is in: the stored 2-letter
     * code, upper-cased, or null when blank. Diagnostics shows it
     * next to the profile country so a mismatch is visible.
     */
    public static String effectiveProxyCountry() {
        if (sProxyCountry == null) {
            return null;
        }
        String trimmed = sProxyCountry.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.toUpperCase(Locale.US);
    }

    /** True when the value is exactly 2 ASCII letters (a country code). */
    public static boolean isValidProxyCountry(String code) {
        if (code == null) {
            return false;
        }
        String trimmed = code.trim();
        if (trimmed.length() != 2) {
            return false;
        }
        for (int i = 0; i < 2; i++) {
            char c = trimmed.charAt(i);
            boolean letter = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
            if (!letter) {
                return false;
            }
        }
        return true;
    }

    /**
     * The one proxy string Diagnostics and HookAudit may print:
     * "host:port (TYPE)" — or "(none)" when no proxy is set.
     * NEVER carries the username or password. Any log/audit/
     * Diagnostics line about the proxy must use this, never the
     * raw getters.
     */
    public static String proxySummary() {
        if (!hasProxy()) {
            return "(none)";
        }
        return sProxyHost.trim() + ":" + effectiveProxyPort()
                + " (" + effectiveProxyType() + ")";
    }
}
