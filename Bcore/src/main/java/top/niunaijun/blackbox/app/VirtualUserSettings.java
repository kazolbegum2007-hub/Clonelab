package top.niunaijun.blackbox.app;

/**
 * Holds the per-virtual-user settings chosen in CloneLab's user profile
 * (language tag and country code) for the current virtual-app process.
 *
 * Set once by BlackBoxLoader before the cloned app starts, read by the
 * locale / telephony service proxies in the same process. Process-local
 * only: every clone process sets its own values from its own userId,
 * so one user's settings can never leak into another user's clone.
 * Both values are null when the user left that setting on system default.
 */
public class VirtualUserSettings {
    private static volatile String sLocaleTag;
    private static volatile String sCountryCode;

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

    public static void clear() {
        sLocaleTag = null;
        sCountryCode = null;
    }
}
