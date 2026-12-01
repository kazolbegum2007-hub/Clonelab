package top.niunaijun.blackbox.app;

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
    }
}
