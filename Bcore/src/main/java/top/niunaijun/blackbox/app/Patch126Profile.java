package top.niunaijun.blackbox.app;

import android.os.Process;
import android.os.UserHandle;
import android.view.Display;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;

/**
 * Patch 126 light profile snapshot plus derived helpers.
 *
 * This is deliberately NOT a second profile store. Every value
 * still comes from VirtualUserSettings effective getters (the
 * one source the profile screen fills), so a model, country or
 * operator change moves every derived value with it and no
 * hook invents a mismatched hard coded value. The only state
 * held here is what Bcore cannot read back from the holder:
 * the timezone and locale the loader applied through the Java
 * defaults before the guest Application was created. Those
 * are captured once, after applyUserProfile, in
 * BActivityThread; before that capture every snapshot getter
 * returns null and callers pass the real value through with a
 * fallback marker instead of guessing.
 *
 * Derived values are seed stable: the seed is the profile
 * Android ID plus the effective model, so the same profile
 * answers the same Bluetooth MAC, boot count, baseband shape
 * and Widevine certificate shape on every launch, two users
 * differ, and a profile change re rolls them. Nothing here
 * throws.
 */
public final class Patch126Profile {
    private static volatile String sTimezoneId;
    private static volatile String sLocaleTag;
    private static volatile boolean sCaptured;
    private static volatile boolean sCaptureIsProfile;
    private static volatile String sPreLoaderTimezoneId;
    private static volatile boolean sPreLoaderNoted;

    private Patch126Profile() {
    }

    /**
     * Note the Java default timezone before the loader runs.
     * Called from Patch126IdentityHook.install, which runs in
     * bind before onBeforeCreateApplication applies the
     * profile. This is the host zone snapshot that lets
     * captureDefaults tell a loader set zone apart from the
     * host default leaking through when the profile carries
     * no timezone setting. First note wins per process.
     */
    public static void notePreLoaderDefaults() {
        try {
            if (sPreLoaderNoted) {
                return;
            }
            sPreLoaderNoted = true;
            TimeZone tz = TimeZone.getDefault();
            sPreLoaderTimezoneId = tz == null ? null : tz.getID();
        } catch (Throwable ignored) {
        }
    }

    /**
     * Capture the profile timezone and locale. Called after
     * onBeforeCreateApplication, where the loader has applied
     * the profile values through TimeZone.setDefault and
     * Locale.setDefault when the profile carries them.
     *
     * Audit fix (B5): the old capture read the Java defaults
     * unconditionally, so a profile with no timezone or
     * locale setting captured the HOST zone and locale and
     * served them marked PROFILE. Now:
     * - locale is captured only from the holder tag the
     *   loader sets, never from Locale.getDefault;
     * - the zone is the loader set default only when it
     *   provably changed from the pre loader host snapshot,
     *   or when a configured profile is present and no
     *   snapshot exists;
     * - otherwise the country derived zone takes priority
     *   over the host default, and the Java default is
     *   aligned to it so every channel agrees;
     * - with no profile setting and no country, nothing is
     *   captured and callers fall back to the real value
     *   with a REAL marker.
     * Returns a short detail string for the caller marker, or
     * null when nothing profile sourced was captured.
     */
    public static String captureDefaults() {
        try {
            String tag = null;
            try {
                tag = VirtualUserSettings.getLocaleTag();
                if (tag != null && tag.isEmpty()) {
                    tag = null;
                }
            } catch (Throwable ignored) {
            }
            String country = null;
            String derived = null;
            try {
                country = VirtualUserSettings.getCountryCode();
                if (country != null && !country.isEmpty()) {
                    derived = VirtualUserSettings
                            .timezoneForCountry(country);
                }
            } catch (Throwable ignored) {
            }
            String current = null;
            try {
                TimeZone tz = TimeZone.getDefault();
                if (tz != null) {
                    current = tz.getID();
                }
            } catch (Throwable ignored) {
            }
            boolean usableCurrent = current != null
                    && !current.isEmpty() && !"GMT".equals(current);
            boolean loaderSet = usableCurrent
                    && sPreLoaderNoted
                    && !current.equals(sPreLoaderTimezoneId);
            boolean profilePresent = false;
            try {
                profilePresent = VirtualUserSettings.hasProfile()
                        || tag != null || country != null;
            } catch (Throwable ignored) {
            }
            String zone = null;
            String source = null;
            if (loaderSet) {
                zone = current;
                source = "loader";
            } else if (derived != null && !derived.isEmpty()) {
                // Country derived zone has priority over a
                // host default the loader never replaced.
                zone = derived;
                source = "country";
                if (!derived.equals(current)) {
                    try {
                        TimeZone.setDefault(
                                TimeZone.getTimeZone(derived));
                    } catch (Throwable ignored) {
                    }
                }
            } else if (profilePresent && usableCurrent
                    && !sPreLoaderNoted) {
                // No pre loader snapshot (hook installed late):
                // a configured profile is the only evidence
                // available, and it is enough.
                zone = current;
                source = "profile-present";
            }
            sTimezoneId = zone;
            sLocaleTag = tag;
            sCaptured = zone != null || tag != null;
            sCaptureIsProfile = sCaptured;
            if (!sCaptured) {
                return null;
            }
            boolean countryMatch = zone != null && derived != null
                    && zone.equals(derived);
            return "tz=" + zone + " locale=" + tag
                    + " source=" + source
                    + " countryMatch=" + countryMatch;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static boolean isCaptured() {
        return sCaptured;
    }

    /** True when the captured values are profile sourced. */
    public static boolean captureIsProfile() {
        return sCaptured && sCaptureIsProfile;
    }

    public static String timezoneId() {
        if (sCaptured && sTimezoneId != null) {
            return sTimezoneId;
        }
        // Before capture, a loaded profile country still
        // derives the zone; the host default is never
        // answered here.
        try {
            if (VirtualUserSettings.isProfileLoaded()) {
                String country =
                        VirtualUserSettings.getCountryCode();
                if (country != null && !country.isEmpty()) {
                    String derived = VirtualUserSettings
                            .timezoneForCountry(country);
                    if (derived != null && !derived.isEmpty()) {
                        return derived;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public static String localeTag() {
        if (sCaptured && sLocaleTag != null) {
            return sLocaleTag;
        }
        try {
            if (VirtualUserSettings.isProfileLoaded()) {
                String tag = VirtualUserSettings.getLocaleTag();
                if (tag != null && !tag.isEmpty()) {
                    return tag;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** Language part of the captured locale tag, or null. */
    public static String language() {
        String tag = localeTag();
        if (tag == null || tag.isEmpty()) {
            return null;
        }
        int dash = tag.indexOf('-');
        return dash > 0 ? tag.substring(0, dash) : tag;
    }

    /** Country part of the captured locale tag, or null. */
    public static String localeCountry() {
        String tag = localeTag();
        if (tag == null) {
            return null;
        }
        String[] parts = tag.split("-");
        for (int i = 1; i < parts.length; i++) {
            if (parts[i].length() == 2) {
                return parts[i].toUpperCase(Locale.US);
            }
        }
        String country = VirtualUserSettings.getCountryCode();
        return country == null || country.isEmpty()
                ? null : country.toUpperCase(Locale.US);
    }

    private static byte[] seedBytes(String namespace) {
        try {
            String androidId = VirtualUserSettings.effectiveAndroidId();
            if (androidId == null || androidId.isEmpty()) {
                androidId = "0000000000000000";
            }
            String model = VirtualUserSettings.effectiveModel();
            String seed = namespace + ":" + androidId + ":"
                    + (model == null ? "" : model);
            return MessageDigest.getInstance("SHA-256")
                    .digest(seed.getBytes(StandardCharsets.UTF_8));
        } catch (Throwable ignored) {
            return new byte[32];
        }
    }

    private static int seedInt(String namespace) {
        byte[] bytes = seedBytes(namespace);
        int value = ((bytes[0] & 0xff) << 24)
                | ((bytes[1] & 0xff) << 16)
                | ((bytes[2] & 0xff) << 8)
                | (bytes[3] & 0xff);
        return value & 0x7fffffff;
    }

    /**
     * Dalvik shaped http.agent value: the same model, build id
     * and Android version the profile WebView UA names, in the
     * shape libcore reports on a real phone.
     */
    public static String httpAgent() {
        try {
            String version = VirtualUserSettings.effectiveAndroidVersion();
            String model = VirtualUserSettings.effectiveModel();
            String buildId = VirtualUserSettings.effectiveBuildId();
            if (version == null || model == null || buildId == null) {
                return null;
            }
            return "Dalvik/2.1.0 (Linux; U; Android " + version
                    + "; " + model + " Build/" + buildId + ")";
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Own Bluetooth MAC: the profile Wi-Fi MAC with the last
     * octet advanced by one, the sequential allocation real
     * combo chips use. Stable per profile, never the host MAC
     * and never the 02:00 placeholder.
     */
    /**
     * True when bluetoothMac() can only answer the Android
     * placeholder because the profile Wi-Fi MAC is missing
     * or invalid. Callers mark that fallback honestly
     * instead of PROFILE.
     */
    public static boolean bluetoothMacIsFallback() {
        try {
            byte[] mac = VirtualUserSettings
                    .effectiveMacAddressBytes(
                            VirtualUserSettings.getMacAddress());
            return mac == null || mac.length != 6;
        } catch (Throwable ignored) {
            return true;
        }
    }

    public static String bluetoothMac() {
        try {
            byte[] mac = VirtualUserSettings.effectiveMacAddressBytes(
                    VirtualUserSettings.getMacAddress());
            if (mac == null || mac.length != 6) {
                return "02:00:00:00:00:00";
            }
            byte[] bt = mac.clone();
            bt[5] = (byte) ((bt[5] + 1) & 0xff);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                if (i > 0) {
                    sb.append(':');
                }
                sb.append(String.format(Locale.US, "%02X", bt[i] & 0xff));
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return "02:00:00:00:00:00";
        }
    }

    /** Stable plausible boot count for this profile. */
    public static String bootCount() {
        return String.valueOf(12 + (seedInt("boot-count") % 240));
    }

    /** GSF android_id shape: a stable positive decimal. */
    public static String gsfAndroidId() {
        long value = ((long) seedInt("gsf-id") << 20)
                | (seedInt("gsf-id-2") & 0xfffffL);
        if (value <= 0) {
            value = 1234567890123456L;
        }
        return String.valueOf(value);
    }

    /**
     * The GAID every path must agree on: the stored profile
     * value when valid, else the Patch 71 derivation from the
     * profile Android ID. Same rule as the P71 hook.
     */
    public static String effectiveGaid() {
        try {
            String stored = VirtualUserSettings.getGaid();
            if (VirtualUserSettings.isValidGaid(stored)) {
                return stored;
            }
            String androidId = VirtualUserSettings.effectiveAndroidId();
            if (androidId == null || androidId.isEmpty()) {
                androidId = "0000000000000000";
            }
            return UUID.nameUUIDFromBytes(
                    ("gaid:" + androidId).getBytes(StandardCharsets.UTF_8))
                    .toString();
        } catch (Throwable ignored) {
            return "00000000-0000-0000-0000-000000000000";
        }
    }

    /**
     * Panel refresh rate for the effective model, from the
     * published panel spec of each device table row. Unknown
     * model answers 60, the safe common panel.
     */
    public static float refreshRateHz() {
        try {
            String model = VirtualUserSettings.effectiveModel();
            if (model != null) {
                String trimmed = model.trim();
                if ("Pixel 7a".equals(trimmed)
                        || "V2310".equals(trimmed)) {
                    return "Pixel 7a".equals(trimmed) ? 90f : 60f;
                }
                if ("SM-A546B".equals(trimmed)
                        || "SM-S911B".equals(trimmed)
                        || "Redmi Note 12".equals(trimmed)
                        || "CPH2487".equals(trimmed)) {
                    return 120f;
                }
            }
        } catch (Throwable ignored) {
        }
        return 60f;
    }

    /**
     * Build a Display.Mode for the profile panel. The
     * (modeId, width, height, refreshRate) constructor is a
     * hidden API: it is absent from the SDK stubs the build
     * compiles against (only the Parcel constructor is
     * visible there), so naming it in code fails the build.
     * Reflection reaches the real constructor at runtime.
     * Newer Android versions may append extra parameters
     * (alternative refresh rates and similar); any trailing
     * parameter gets a neutral default. Returns null on any
     * failure and callers pass the real mode through.
     */
    public static Display.Mode makeDisplayMode(int width, int height,
                                              float refreshRate) {
        try {
            for (Constructor<?> ctor
                    : Display.Mode.class.getDeclaredConstructors()) {
                Class<?>[] types = ctor.getParameterTypes();
                if (types.length < 4
                        || types[0] != int.class
                        || types[1] != int.class
                        || types[2] != int.class
                        || types[3] != float.class) {
                    continue;
                }
                Object[] args = new Object[types.length];
                args[0] = Integer.valueOf(1);
                args[1] = Integer.valueOf(width);
                args[2] = Integer.valueOf(height);
                args[3] = Float.valueOf(refreshRate);
                boolean fillable = true;
                for (int i = 4; i < types.length; i++) {
                    if (types[i] == float[].class) {
                        args[i] = new float[0];
                    } else if (types[i] == int.class) {
                        args[i] = Integer.valueOf(0);
                    } else if (types[i] == float.class) {
                        args[i] = Float.valueOf(0f);
                    } else if (types[i] == boolean.class) {
                        args[i] = Boolean.FALSE;
                    } else if (!types[i].isPrimitive()) {
                        args[i] = null;
                    } else {
                        fillable = false;
                        break;
                    }
                }
                if (!fillable) {
                    continue;
                }
                try {
                    ctor.setAccessible(true);
                    Object mode = ctor.newInstance(args);
                    if (mode instanceof Display.Mode) {
                        return (Display.Mode) mode;
                    }
                } catch (Throwable ignored) {
                    // Try the next constructor shape.
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * UserHandle for a virtual user id. UserHandle.of(int)
     * and the UserHandle(int) constructor are hidden APIs,
     * absent from the SDK stubs, so both go through
     * reflection. Falls back to the public
     * Process.myUserHandle() so callers never receive null.
     */
    public static UserHandle userHandleFor(int userId) {
        try {
            Method of = UserHandle.class.getDeclaredMethod(
                    "of", int.class);
            of.setAccessible(true);
            Object handle = of.invoke(null,
                    Integer.valueOf(userId));
            if (handle instanceof UserHandle) {
                return (UserHandle) handle;
            }
        } catch (Throwable ignored) {
        }
        try {
            Constructor<UserHandle> ctor = UserHandle.class
                    .getDeclaredConstructor(int.class);
            ctor.setAccessible(true);
            return ctor.newInstance(Integer.valueOf(userId));
        } catch (Throwable ignored) {
        }
        try {
            return Process.myUserHandle();
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Storage totals with the exact Patch 73 derivation, so
     * StorageStats, StatFs and File space answers agree on
     * the total and the base free fraction. Keep in sync with
     * BActivityThread.derivePatch73StatvfsProfile.
     */
    public static long storageTotalBytes() {
        return storageProfile()[0];
    }

    public static long storageFreeBytes() {
        return storageProfile()[1];
    }

    private static long[] storageProfile() {
        int totalGiB = 128;
        int freePermille = 380;
        try {
            String androidId = VirtualUserSettings.effectiveAndroidId();
            if (androidId == null || androidId.isEmpty()) {
                androidId = "0000000000000000";
            }
            UUID uuid = UUID.nameUUIDFromBytes(
                    ("statfs:" + androidId).getBytes(StandardCharsets.UTF_8));
            long msb = uuid.getMostSignificantBits();
            long lsb = uuid.getLeastSignificantBits();
            byte[] bytes = new byte[16];
            for (int i = 0; i < 8; i++) {
                bytes[i] = (byte) (msb >> (56 - 8 * i));
                bytes[8 + i] = (byte) (lsb >> (56 - 8 * i));
            }
            totalGiB = (bytes[0] & 0x01) == 0 ? 128 : 256;
            freePermille = 350 + ((bytes[1] & 0xFF) * 250 / 255);
        } catch (Throwable ignored) {
            totalGiB = 128;
            freePermille = 380;
        }
        long total = (long) totalGiB * 1024L * 1024L * 1024L;
        long free = total / 4096L * freePermille / 1000L * 4096L;
        return new long[]{total, free};
    }

    /**
     * Baseband version shape for the effective manufacturer,
     * seed stable. The exact modem build of a profile phone
     * is not knowable, so this is a format plausible derived
     * value, never the host modem string.
     */
    public static String basebandVersion() {
        try {
            String manufacturer =
                    VirtualUserSettings.effectiveManufacturer();
            String incremental =
                    VirtualUserSettings.effectiveIncremental();
            int seed = seedInt("baseband");
            if (manufacturer != null
                    && manufacturer.equalsIgnoreCase("samsung")) {
                return incremental == null || incremental.isEmpty()
                        ? "A546BXXU8DXA1" : incremental;
            }
            if (manufacturer != null
                    && manufacturer.equalsIgnoreCase("google")) {
                return "g5123b-" + (110000 + (seed % 20000))
                        + "-231113-B-" + (10000000 + (seed % 9000000));
            }
            if (manufacturer != null
                    && (manufacturer.equalsIgnoreCase("xiaomi")
                            || manufacturer.equalsIgnoreCase("oneplus"))) {
                return "MPSS.HI.2.5.c3-000"
                        + (10 + (seed % 89)) + "-"
                        + String.format(Locale.US, "%05d", seed % 100000);
            }
            if (manufacturer != null
                    && manufacturer.equalsIgnoreCase("vivo")) {
                return "MOLY.LR12A.R3.MP.V"
                        + (100 + (seed % 800)) + ".P"
                        + (10 + (seed % 89));
            }
            return incremental == null || incremental.isEmpty()
                    ? "1.0.0" : incremental;
        } catch (Throwable ignored) {
            return "";
        }
    }

    /**
     * Widevine service certificate shape: a deterministic
     * DER headed byte string of realistic certificate length,
     * expanded from the profile service certificate seed.
     * The old answer was 16 bytes, a length no real service
     * certificate has. This is shape only; it is not a valid
     * certificate and no license path uses it.
     */
    public static byte[] widevineServiceCertificateBytes() {
        try {
            String hex = VirtualUserSettings.effectiveServiceCertificateHex();
            int length = 1024 + (seedInt("widevine-cert-len") % 512);
            byte[] out = new byte[length];
            int filled = 0;
            int round = 0;
            while (filled < length) {
                byte[] block = MessageDigest.getInstance("SHA-256")
                        .digest(("widevine-cert:" + hex + ":" + round)
                                .getBytes(StandardCharsets.UTF_8));
                int take = Math.min(block.length, length - filled);
                System.arraycopy(block, 0, out, filled, take);
                filled += take;
                round++;
            }
            int body = length - 4;
            out[0] = 0x30;
            out[1] = (byte) 0x82;
            out[2] = (byte) ((body >> 8) & 0xff);
            out[3] = (byte) (body & 0xff);
            return out;
        } catch (Throwable ignored) {
            try {
                return VirtualUserSettings.effectiveServiceCertificate();
            } catch (Throwable ignoredAgain) {
                return new byte[16];
            }
        }
    }

    /** Touchscreen input device name shape per manufacturer. */
    public static String inputDeviceName() {
        try {
            String manufacturer =
                    VirtualUserSettings.effectiveManufacturer();
            if (manufacturer != null
                    && manufacturer.equalsIgnoreCase("samsung")) {
                return "sec_touchscreen";
            }
            if (manufacturer != null
                    && manufacturer.equalsIgnoreCase("google")) {
                return "fts_ts";
            }
            if (manufacturer != null
                    && manufacturer.equalsIgnoreCase("xiaomi")) {
                return "xiaomi-touch";
            }
        } catch (Throwable ignored) {
        }
        return "touchscreen";
    }

    /** Stable 40 hex input device descriptor for this profile. */
    public static String inputDeviceDescriptor() {
        byte[] bytes = seedBytes("input-descriptor");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 20; i++) {
            sb.append(String.format(Locale.US, "%02x", bytes[i] & 0xff));
        }
        return sb.toString();
    }

    public static int inputVendorId() {
        return 0x1000 + (seedInt("input-vendor") % 0x7000);
    }

    public static int inputProductId() {
        return 0x1000 + (seedInt("input-product") % 0x7000);
    }

}
