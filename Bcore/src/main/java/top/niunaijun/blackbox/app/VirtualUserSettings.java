package top.niunaijun.blackbox.app;

import android.hardware.Sensor;

import java.net.InetSocketAddress;
import java.net.Proxy;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.UUID;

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
 *
 * Patch 114 item 2: {@link #isProfileLoaded()} is a separate flag —
 * false from process start and after every {@link #clear()}, set true
 * only when applyUserProfile has FINISHED seeding the holder. It is
 * not hasProfile(): a user with no Settings record still finishes
 * loading (hasProfile false, profileLoaded true), so post-load hooks
 * keep serving the per-user derived fakes exactly as before. Only a
 * hook that runs before applyUserProfile finished sees
 * profileLoaded false; IConnectivityManagerProxy uses it to null the
 * transport WifiInfo instead of deriving an "XX-..." SSID from the
 * still-empty holder (which both leaked a clone tell and disagreed
 * with the profile SSID served moments later).
 */
public class VirtualUserSettings {
    private static volatile String sLocaleTag;
    private static volatile String sCountryCode;
    private static volatile String sAndroidId;
    // Patch 146: per-profile identity salt (SecureRandom, stored
    // in profile prefs, regenerated on fresh profile and on
    // reinstall because prefs are gone). Every deterministic
    // derivation below mixes it in, so derived values never
    // match another user, another profile, or the same phone
    // after uninstall/reinstall. Never served to a guest.
    private static volatile String sIdentitySalt;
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
    // Patch 73: per-user common-packages list (see the Patch 73
    // section before clear()). Null = never seeded / nothing stored.
    private static volatile List<String> sCommonPackages;
    private static volatile String sModel;
    private static volatile String sBrand;
    private static volatile String sDevice;
    private static volatile String sManufacturer;
    private static volatile String sProductName;
    private static volatile String sBuildId;
    private static volatile String sFingerprint;
    private static volatile String sSerial;
    private static volatile String sUserAgent;
    // Patch 126: real WebView Chrome version captured in the
    // guest process before the UA hook installs. The served UA
    // names this version so it agrees with the real WebView
    // package record the guest can read. Null outside a guest
    // process, where the derived version below stands.
    private static volatile String sRealWebViewChromeVersion;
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
    // Patch 114 item 2: true only after applyUserProfile finished
    // seeding this holder (see the class comment). Volatile like
    // every holder field: hooks read it on binder/app threads while
    // applyUserProfile writes it on the startup thread.
    private static volatile boolean sProfileLoaded = false;
    // Patch 127: true only while the holder holds the early
    // snapshot seed (Patch127Snapshot.preloadGuest, before bind
    // and hooks). clear() resets it, so the loader re-seed that
    // follows reports not-seeded until it finishes and sets
    // sProfileLoaded. Identity hooks may serve from either
    // state (isIdentityReady); side-effect timing (native MAC,
    // redirects, location seed, DNS gateway) still keys on
    // isProfileLoaded alone and is unchanged.
    private static volatile boolean sSnapshotSeeded = false;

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

    /** Patch 146: seed the per-profile identity salt. */
    public static void setIdentitySalt(String salt) {
        sIdentitySalt = salt;
    }

    public static String getIdentitySalt() {
        return sIdentitySalt;
    }

    private static volatile String sEphemeralSalt;

    /**
     * Patch 146 audit: salt suffix for every derivation seed.
     * Missing salt must never fall back to the old universal
     * deterministic values (identical for every user): an
     * ephemeral per-process random salt stands in, and the
     * launch gate blocks a guest whose real salt never seeded.
     */
    static String saltSuffix() {
        String salt = sIdentitySalt;
        if (salt != null && !salt.isEmpty()) {
            return ":salt:" + salt;
        }
        String eph = sEphemeralSalt;
        if (eph == null) {
            byte[] bytes = new byte[16];
            new java.security.SecureRandom().nextBytes(bytes);
            StringBuilder sb = new StringBuilder(32);
            for (byte b : bytes) {
                sb.append(String.format(Locale.US, "%02x", b & 0xff));
            }
            eph = sb.toString();
            sEphemeralSalt = eph;
        }
        return ":salt:eph:" + eph;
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

    /**
     * Patch 114 item 2: mark that applyUserProfile finished seeding
     * this holder for the current user. Called once, as the last
     * step of BlackBoxLoader.applyUserProfile; clear() resets it, so
     * a recycled process that is re-seeded for another user reports
     * not-loaded again until that seeding finishes. If seeding throws
     * part-way the flag stays false for the life of the process and
     * the transport-WifiInfo scrub nulls the info instead of serving
     * values derived from a half-seeded holder — connectivity is
     * untouched, only the WifiInfo detail is absent.
     */
    public static void setProfileLoaded(boolean profileLoaded) {
        sProfileLoaded = profileLoaded;
    }

    /** True iff applyUserProfile finished seeding this holder. */
    public static boolean isProfileLoaded() {
        return sProfileLoaded;
    }

    /** Patch 127: mark the early snapshot seed (see field). */
    public static void setSnapshotSeeded(boolean snapshotSeeded) {
        sSnapshotSeeded = snapshotSeeded;
    }

    /** True iff the holder holds the Patch 127 snapshot seed. */
    public static boolean isSnapshotSeeded() {
        return sSnapshotSeeded;
    }

    /**
     * Patch 127: the holder carries this user profile values,
     * either from the early snapshot or from the finished
     * loader seed, so identity answers (SSID, timezone,
     * model, operator) may serve profile values instead of
     * the empty-holder derivation or a null. This never
     * claims the loader side effects ran.
     */
    public static boolean isIdentityReady() {
        return sProfileLoaded || sSnapshotSeeded;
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
                + BlackBoxCore.getHostPkg() + saltSuffix());
        if (md5 == null || md5.length() < 16) {
            return "0000000000000000";
        }
        return md5.substring(0, 16).toLowerCase(Locale.US);
    }

    // ------------------------------------------------------------------
    // Patch 73: per-user Firebase Installation ID (FID), changeable.
    //
    // The P72 hook derived the FID from the profile Android ID at
    // every clone start (SHA-256("fid:" + androidId), 0x70 header,
    // base64url — see BActivityThread.derivePatch72Fid). That value
    // is stable but NOT changeable on its own: regenerating the
    // Android ID changes every other identity too. Patch 73 stores
    // the FID as its own per-user profile value, so the user can
    // regenerate JUST the Firebase identity.
    //
    // Rules, in order (the hook in BActivityThread applies them):
    // - A stored value wins, but only when it is a valid FID
    //   (^[cdef][\w-]{21}$, 22 chars — the official Firebase
    //   format, see isValidFirebaseId); an invalid stored value
    //   is ignored, never served.
    // - No stored value -> the P72 derivation from the effective
    //   Android ID, so existing users keep exactly the FID they
    //   already had: no migration, no behaviour change until the
    //   user regenerates.
    // - A regenerated value is RANDOM (SecureRandom 16 bytes, 0x70
    //   header, base64url — same construction as the P72
    //   derivation), never derived from the Android ID, so it
    //   cannot be re-derived by anyone who knows the Android ID.
    //
    // The holder is process-local, like every other setting here:
    // the profile screen persists the value in VirtualProfileStore
    // ("user_<id>_firebase_id") and BlackBoxLoader.applyUserProfile
    // loads it into the holder at clone start. regenerateFirebaseId()
    // below only changes the LIVE process value; the profile screen
    // is what makes a regenerated value survive a restart (it
    // writes the new value into the field and saves it).
    // ------------------------------------------------------------------
    private static volatile String sFirebaseId;

    public static void setFirebaseId(String firebaseId) {
        sFirebaseId = firebaseId;
    }

    public static String getFirebaseId() {
        return sFirebaseId;
    }

    /**
     * True iff the value is a valid Firebase Installation ID:
     * exactly 22 base64url characters ([A-Za-z0-9_-]), the first
     * one c, d, e or f (the official Firebase format — the first
     * 4 bits of the first byte are 0111, so the base64url first
     * character can only be one of those four). The profile screen
     * and the P72 hook share this check, so a saved value is
     * always one the hook will actually use.
     */
    public static boolean isValidFirebaseId(String fid) {
        if (fid == null || fid.length() != 22) {
            return false;
        }
        char first = fid.charAt(0);
        if (first != 'c' && first != 'd' && first != 'e' && first != 'f') {
            return false;
        }
        for (int i = 1; i < 22; i++) {
            char c = fid.charAt(i);
            boolean ok = (c >= 'A' && c <= 'Z')
                    || (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9')
                    || c == '_' || c == '-';
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    /**
     * A fresh random valid FID: 16 SecureRandom bytes with the
     * official 0111 header bits forced on the first byte (same
     * 0x70-header + base64url construction as the P72 derivation),
     * so the result always matches ^[cdef][\w-]{21}$. Random, not
     * derived from the Android ID — regenerating it breaks any
     * link to the previous Firebase identity.
     */
    public static String generateRandomFirebaseId() {
        byte[] bytes = new byte[16];
        new SecureRandom().nextBytes(bytes);
        bytes[0] = (byte) (0x70 | (bytes[0] & 0x0F));
        return encodeFirebaseIdBase64Url(bytes);
    }

    /**
     * Picks a new random valid FID, stores it in the holder, and
     * returns it. Process-local only: callers that need the new
     * value to survive a restart must persist it (the profile
     * screen saves it through VirtualProfileStore). The P72 hook
     * reads the holder at clone start, so a regenerated value
     * takes effect at the next clone start.
     */
    public static String regenerateFirebaseId() {
        String fid = generateRandomFirebaseId();
        sFirebaseId = fid;
        return fid;
    }

    /**
     * Base64url-encode 16 bytes with no padding -> exactly 22
     * characters in [A-Za-z0-9_-]. Same algorithm as
     * BActivityThread.encodePatch72Base64Url (kept local because
     * that one is private to BActivityThread); java.util.Base64
     * is API 26+ and Bcore has minSdk 21 with no
     * coreLibraryDesugaring. 16 bytes = 5 full 3-byte groups
     * (20 chars) + 1 leftover byte (2 chars); the last char
     * carries only 2 real bits, so it is always one of A/Q/g/w.
     */
    private static String encodeFirebaseIdBase64Url(byte[] bytes) {
        final String alphabet =
                "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
        StringBuilder out = new StringBuilder(22);
        int i = 0;
        while (i + 3 <= bytes.length) {
            int b0 = bytes[i] & 0xFF;
            int b1 = bytes[i + 1] & 0xFF;
            int b2 = bytes[i + 2] & 0xFF;
            out.append(alphabet.charAt(b0 >> 2));
            out.append(alphabet.charAt(((b0 & 0x03) << 4) | (b1 >> 4)));
            out.append(alphabet.charAt(((b1 & 0x0F) << 2) | (b2 >> 6)));
            out.append(alphabet.charAt(b2 & 0x3F));
            i += 3;
        }
        if (i < bytes.length) {
            int b0 = bytes[i] & 0xFF;
            out.append(alphabet.charAt(b0 >> 2));
            out.append(alphabet.charAt((b0 & 0x03) << 4));
        }
        return out.toString();
    }

    public static void setMacAddress(String macAddress) {
        sMacAddress = macAddress;
    }

    // ------------------------------------------------------------------
    // Patch 85: per-user Google Advertising ID (GAID), changeable.
    //
    // The P71 hook derived the GAID from the effective Android ID
    // at every clone start (UUID.nameUUIDFromBytes("gaid:" +
    // androidId) — see BActivityThread.derivePatch71Gaid). That
    // value is stable, but it is NOT per-profile: the effective
    // Android ID falls back to the same MD5("android-id:" +
    // userId + ":" + hostPkg) whenever the profile has no Android
    // ID loaded, so two different profiles (different stored
    // Android IDs, IMEIs, models, countries) served the SAME
    // GAID — Diagnostics #12 vs export "2" both showed
    // da5b8718-fe0a-3713-8b60-7486a8db6 — and a server seeing that
    // GAID from both "devices" can link the profiles as one
    // device. Patch 85 stores the GAID as its own per-user
    // profile value, exactly like the P73 stored FID, so the
    // user can regenerate JUST the advertising identity.
    //
    // Rules, in order (the hook in BActivityThread applies them):
    // - A stored value wins, but only when it is a valid GAID
    //   (a UUID string, 36 chars, not all-zero — see
    //   isValidGaid); an invalid stored value is ignored, never
    //   served.
    // - No stored value -> the P71 derivation from the effective
    //   Android ID, so existing users keep exactly the GAID they
    //   already had: no migration, no behaviour change until the
    //   user regenerates.
    // - A regenerated value is RANDOM (UUID.randomUUID()), never
    //   derived from the Android ID, so it cannot be re-derived
    //   by anyone who knows the Android ID.
    //
    // The holder is process-local, like every other setting here:
    // the profile screen persists the value in VirtualProfileStore
    // ("user_<id>_gaid") and BlackBoxLoader.applyUserProfile
    // loads it into the holder at clone start. regenerateGaid()
    // below only changes the LIVE process value; the profile screen
    // is what makes a regenerated value survive a restart (it
    // writes the new value into the field and saves it).
    // ------------------------------------------------------------------
    private static volatile String sGaid;

    public static void setGaid(String gaid) {
        sGaid = gaid;
    }

    public static String getGaid() {
        return sGaid;
    }

    /**
     * True iff the value is a valid GAID: a UUID string (36
     * characters, 8-4-4-4-12 hex with dashes — UUID.fromString
     * enforces the shape) that is not the all-zero UUID. The
     * profile screen and the P71 hook share this check, so a
     * saved value is always one the hook will actually use.
     * Mako's platformUid treats an all-zero value as empty and
     * would fetch again, so it is rejected here too.
     */
    public static boolean isValidGaid(String gaid) {
        if (gaid == null || gaid.length() != 36) {
            return false;
        }
        if ("00000000-0000-0000-0000-000000000000".equals(gaid)) {
            return false;
        }
        try {
            UUID.fromString(gaid);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * A fresh random valid GAID: UUID.randomUUID() (type-4),
     * lowercase, 36 characters — the same format the P71
     * derivation produces (UUID.toString()). Random, not derived
     * from the Android ID — regenerating it breaks any link to
     * the previous advertising identity.
     */
    public static String generateRandomGaid() {
        return UUID.randomUUID().toString();
    }

    /**
     * Picks a new random valid GAID, stores it in the holder, and
     * returns it. Process-local only: callers that need the new
     * value to survive a restart must persist it (the profile
     * screen saves it through VirtualProfileStore). The P71 hook
     * reads the holder at clone start, so a regenerated value
     * takes effect at the next clone start.
     */
    public static String regenerateGaid() {
        String gaid = generateRandomGaid();
        sGaid = gaid;
        return gaid;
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
                + BlackBoxCore.getHostPkg() + saltSuffix());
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
            String md5 = Md5Utils.md5(seed + saltSuffix());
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
        String md5 = Md5Utils.md5(seed + saltSuffix());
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
                + BlackBoxCore.getHostPkg() + saltSuffix());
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
                + BlackBoxCore.getHostPkg() + saltSuffix());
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

    // ------------------------------------------------------------------
    // Patch 73: common-packages list (per virtual user).
    //
    // Why: P72 R25 answered null for every non-virtual package, and
    // P54's catch-all answered a generic fake for ANY package — both
    // extremes are tells. A real phone always has the same ~20
    // universal apps (Play Services, Play Store, WebView, Chrome,
    // YouTube, ...), so a clone that answers null for Chrome looks
    // emptier than any real phone, while a clone that claims EVERY
    // package is installed looks wrong the other way. The middle
    // ground is this bounded, per-user list: only its packages get
    // a fake record; anything else still answers null/-1.
    //
    // Storage: the list is a stored per-user value
    // (VirtualProfileStore "user_<id>_common_packages",
    // comma-separated — same pattern as the scan-SSID override).
    // The holder below is the clone-process copy, seeded by
    // BlackBoxLoader.applyUserProfile at clone start. A null/blank
    // stored value means "never customised": the built-in default
    // below applies (same blank-means-default rule as the scan
    // networks). There is no way to express an empty list — blank
    // always falls back to the default; remove individual packages
    // instead. The profile screen shows the effective list and its
    // Generate button restores the default
    // (VirtualProfileStore.regenerateCommonPackages writes it back
    // to prefs); regenerateCommonPackages() here only resets this
    // process's holder copy.
    //
    // Precedence (IPackageManagerProxy): the virtual record first,
    // then the P53 fakes (gms/vending/webview — all three are in
    // this list, but their P53 record wins over the generic hash
    // fake), then host-visible packages (system packages + the
    // user's host-apps.conf pass-through list), then the common
    // list's generic fake, then null/-1.
    // ------------------------------------------------------------------

    /**
     * The built-in default common-packages list (22 packages):
     * the P53 fakes, the Google apps preinstalled on virtually
     * every GMS phone, the Meta social apps, and the other most-
     * installed apps worldwide. Every name below is a real
     * package name (TikTok com.zhiliaoapp.musically, WhatsApp
     * com.whatsapp, Facebook com.facebook.katana and Instagram
     * com.instagram.android verified against APK listings; the
     * rest are the standard Play listings). The list is the same
     * for every user — per-user variation comes from the fake
     * versions/uids, which hash in the profile serial.
     */
    private static final String[] DEFAULT_COMMON_PACKAGES = {
            // P53 fakes — Play Services, Play Store, WebView (their
            // P53 record takes precedence over the generic hash fake).
            "com.google.android.gms",
            "com.android.vending",
            "com.google.android.webview",
            // Google apps preinstalled on virtually every GMS phone.
            "com.android.chrome",
            "com.google.android.youtube",
            "com.google.android.gm",
            "com.google.android.apps.maps",
            "com.google.android.apps.photos",
            "com.google.android.apps.messaging",
            "com.google.android.contacts",
            "com.google.android.calendar",
            "com.google.android.apps.docs",
            "com.google.android.gsf",
            // Meta social apps — among the most-installed apps worldwide.
            "com.facebook.katana",
            "com.instagram.android",
            "com.whatsapp",
            // Other top apps by worldwide installs.
            "com.twitter.android",
            "com.zhiliaoapp.musically",
            "com.spotify.music",
            "com.netflix.mediaclient",
            "com.snapchat.android",
            "com.amazon.mShop.android.shopping",
    };

    /** One defensive copy of the built-in default list. */
    public static List<String> defaultCommonPackages() {
        return new ArrayList<String>(Arrays.asList(DEFAULT_COMMON_PACKAGES));
    }

    /**
     * The stored common-packages list for this process (null =
     * never seeded, or nothing is stored). A defensive copy is
     * stored, so later edits to the caller's list cannot change
     * the holder.
     */
    public static void setCommonPackages(List<String> packages) {
        sCommonPackages = packages == null ? null : new ArrayList<String>(packages);
    }

    public static List<String> getCommonPackages() {
        return sCommonPackages == null ? null : new ArrayList<String>(sCommonPackages);
    }

    /**
     * The list a clone reports as installed: the stored list when
     * it is non-empty, else the built-in default. Never null, never
     * empty — a blank stored value means "use the default" (same
     * rule as the scan networks), so a fresh profile always gets
     * the default 22 packages.
     */
    public static List<String> effectiveCommonPackages() {
        if (sCommonPackages != null && !sCommonPackages.isEmpty()) {
            return new ArrayList<String>(sCommonPackages);
        }
        return defaultCommonPackages();
    }

    /** True when the package is on this user's common-packages list. */
    public static boolean isCommonPackage(String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            return false;
        }
        return effectiveCommonPackages().contains(packageName);
    }

    /**
     * Regenerate this process's list: forget any stored override
     * and go back to the built-in default. The persisted copy is
     * reset by VirtualProfileStore.regenerateCommonPackages (the
     * profile screen's Generate button saves through there); this
     * only resets the holder, for callers that already hold the
     * new list in memory.
     */
    public static void regenerateCommonPackages() {
        sCommonPackages = defaultCommonPackages();
    }

    public static void clear() {
        sLocaleTag = null;
        sCountryCode = null;
        sAndroidId = null;
        // Patch 73: stored Firebase Installation ID.
        sFirebaseId = null;
        // Patch 85: stored GAID.
        sGaid = null;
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
        // Patch 73: per-user common-packages list.
        sCommonPackages = null;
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
        sIdentitySalt = null;
        sEphemeralSalt = null;
        sUserId = 0;
        sHasProfile = false;
        // Patch 114 item 2: a cleared holder is not loaded — a
        // recycled process must re-finish applyUserProfile before
        // hooks serve profile-derived transport WifiInfo again.
        sProfileLoaded = false;
        // Patch 127: a cleared holder is not snapshot seeded
        // either; the loader re-seed must finish first.
        sSnapshotSeeded = false;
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
            // Patch 112 belt: a stored BD number whose prefix is
            // not Grameenphone (013/017) is reported as its
            // deterministic replacement even if the persisted
            // migration in VirtualProfileStore has not run yet.
            String migrated = migratedBdPhoneNumber(sUserId,
                    sCountryCode, sOperatorName, sPhoneNumber);
            return migrated != null ? migrated : sPhoneNumber;
        }
        return derivedLine1Number(sUserId, sCountryCode);
    }

    /**
     * Patch 112 (user-approved auto-regenerate): replacement for
     * a stored BD number whose prefix is not Grameenphone
     * (013/017), or null = keep the stored value. Only the
     * auto-generated shape +8801xxxxxxxxx is touched; a stored
     * operator-name override for another carrier is respected.
     * Deterministic per user, fail-open on any error.
     */
    public static String migratedBdPhoneNumber(int userId,
            String countryCode, String operatorName, String stored) {
        try {
            if (countryCode == null
                    || !"BD".equalsIgnoreCase(countryCode.trim())) {
                return null;
            }
            if (operatorName != null && !operatorName.trim().isEmpty()
                    && !"Grameenphone".equalsIgnoreCase(operatorName.trim())) {
                return null;
            }
            if (stored == null || !stored.matches("\\+8801[0-9]{9}")) {
                return null;
            }
            char second = stored.charAt(5);
            if (second == '3' || second == '7') {
                return null;
            }
            return derivedLine1Number(userId, "BD");
        } catch (Throwable ignored) {
            return null;
        }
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
        // Patch 112: BD operator is Grameenphone (47001), whose
        // prefixes are 013/017 — force the second subscriber
        // digit to 3 or 7 instead of a random 0-9 (014 etc.).
        boolean bd = countryCode != null
                && "BD".equalsIgnoreCase(countryCode.trim());
        if (bd && digits > 1) {
            sb.append((seedDigits.charAt(1) - '0') % 2 == 0 ? '3' : '7');
            for (int i = 2; i < digits; i++) {
                sb.append(seedDigits.charAt(i));
            }
            return sb.toString();
        }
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
     * MD5("scan-ssid:" + userId + ":" + index + ":" + hostPkg
     * + profileSeedSuffixP114()), so two users in the same country
     * still get different SSIDs, and regenerating the profile
     * Android ID (or changing the model) re-rolls the Cafe/Guest
     * suffixes with the rest of the persona (Patch 114 item 1;
     * before it the suffixes were keyed on userId only and survived
     * an identity regeneration unchanged, linking the old and new
     * personas). Never a bare generic constant shared by all users,
     * never a real nearby network.
     */
    public static List<String> fakeScanSsids() {
        List<String> out = new ArrayList<>(3);
        String first = null;
        // Patch 146: a stored value in the old auto pattern
        // ("BD-Home-A1B2" / "BD-HomeWiFi-1234") is not a user
        // choice, it is the old generator — ignore it so the
        // realistic derived name serves instead.
        if (sScanSsids != null && !sScanSsids.isEmpty()
                && sScanSsids.get(0) != null && !sScanSsids.get(0).isEmpty()
                && !isOldAutoSsid(sScanSsids.get(0))) {
            first = sScanSsids.get(0);
        } else if (sSsid != null && !sSsid.isEmpty()
                && !isOldAutoSsid(sSsid)) {
            first = sSsid;
        } else {
            first = derivedScanSsid(0);
        }
        out.add(first);
        out.add(derivedScanSsid(1));
        out.add(derivedScanSsid(2));
        return out;
    }

    // Patch 146: realistic nearby-network names. The old
    // "<CC>-Home-<hex>" pattern was near-identical for every
    // user and matches no real neighbourhood (in Bangladesh
    // SSIDs are people's names, shop names, router defaults
    // like TP-Link_XXXX / Tenda_XXXXXX, ISP names). Shape and
    // name are picked by hash of index + identity salt, so a
    // profile is stable across restarts but no two profiles,
    // users or reinstalls share or nearly share a set, and
    // the three entries use different shape families.
    private static boolean isOldAutoSsid(String ssid) {
        return ssid != null && ssid.matches(
                "[A-Z]{2}-(Home|Cafe|Guest|HomeWiFi|MyWiFi|HomeNetwork)-[0-9A-Fa-f]{4}");
    }

    private static final String[] BD_SSID_NAMES = {
            "Rahim", "Karim", "Sumon", "Arif", "Tanvir", "Shakil",
            "Raju", "Mamun", "Biplob", "Sajib", "Nahid", "Imran",
            "Faisal", "Rakib", "Hasan", "Rubel", "Ashik", "Mehedi",
            "Nayeem", "Sabbir", "Rifat", "Tamim", "Shanto", "Akash",
            "Rana", "Sohel", "Jewel", "Liton", "Ripon", "Ariful",
            "Mahmud", "Shahadat", "Alamin", "Sagor", "Naim", "Fahim",
            "Bismillah Store", "Mayer Doa", "Allah Vorosha",
            "Janata Store", "New Market", "Al Madina", "Rupali",
            "Shapla", "Padma", "Meghna", "Jamuna", "Sonali",
            "Amader Wifi", "Family", "Home", "Dot Internet",
            "Link3", "Amber IT", "Carnival", "GPON", "wifi",
            "Free Wifi", "Guest", "Office", "Shop", "Bari"
    };

    private static String derivedScanSsid(int index) {
        String md5 = Md5Utils.md5("scan-shape:" + sUserId + ":"
                + index + ":" + BlackBoxCore.getHostPkg()
                + profileSeedSuffixP114() + saltSuffix());
        if (md5 == null || md5.length() < 16) {
            md5 = "0123456789abcdef0123456789abcdef";
        }
        long h1 = Long.parseLong(md5.substring(0, 8), 16);
        long h2 = Long.parseLong(md5.substring(8, 16), 16);
        boolean bd = sCountryCode == null || sCountryCode.isEmpty()
                || "BD".equalsIgnoreCase(sCountryCode);
        // Patch 146 audit: base hash WITHOUT index, then offset
        // by index — shape families and names are then distinct
        // across the three entries by construction.
        String baseMd5 = Md5Utils.md5("scan-shape-base:" + sUserId
                + ":" + BlackBoxCore.getHostPkg()
                + profileSeedSuffixP114() + saltSuffix());
        long bh = baseMd5 != null && baseMd5.length() >= 8
                ? Long.parseLong(baseMd5.substring(0, 8), 16) : h1;
        int shape = (int) ((bh + index * 3) % 8);
        int nameIdx = (int) ((bh / 8 + index * 17)
                % BD_SSID_NAMES.length);
        String name = BD_SSID_NAMES[nameIdx];
        String hex4 = md5.substring(16, 20).toUpperCase(Locale.US);
        String hex6 = md5.substring(16, 22).toUpperCase(Locale.US);
        int digits = 100 + (int) (h2 % 9900);
        if (!bd) {
            switch (shape) {
                case 0: return "TP-Link_" + hex4;
                case 1: return "Tenda_" + hex6;
                case 2: return "HomeWiFi-" + digits;
                case 3: return "NETGEAR" + (10 + (int) (h2 % 89));
                case 4: return "Guest-" + digits;
                case 5: return "WiFi-" + hex4;
                case 6: return "Home-" + digits;
                default: return "D-Link-" + hex4;
            }
        }
        switch (shape) {
            case 0: return name;
            case 1: return name + " " + digits;
            case 2: return "TP-Link_" + hex4;
            case 3: return name + " wifi";
            case 4: return "Tenda_" + hex6;
            case 5: return name + digits;
            case 6: return nameIdx < 36
                    ? "Md " + name : name + " " + digits;
            default: return name + "-" + (100 + (int) (h1 % 900));
        }
    }

    /**
     * Patch 114 item 1: per-profile entropy suffix for the scan /
     * Bluetooth derivations below, following the identitySeedP110
     * pattern (profile Android ID + effective model, so an identity
     * regeneration or a model change re-rolls the value while the
     * same profile is stable across restarts).
     *
     * Deliberately NOT identitySeedP110 itself: that seed uses
     * effectiveAndroidId(), which derives an ID from userId+hostPkg
     * when the profile Android ID is unset — appending it here would
     * change every existing unset-profile user's BSSID / bonded-BT
     * address / scan SSIDs for no benefit. Instead, an unset (null
     * or empty — the same test effectiveAndroidId applies) profile
     * Android ID returns "", so the seed string is byte-identical
     * to the pre-Patch-114 seed and those users keep exactly the
     * values they already report. A set Android ID returns
     * ":<androidId>:<effectiveModel>"; callers keep their existing
     * namespace + userId (+ index) + hostPkg seed in front of it, so
     * users who share a hand-typed Android ID still differ by
     * userId, and the three derivations still differ by namespace.
     *
     * Display = delivery: clone processes get sAndroidId/sModel from
     * BlackBoxLoader.applyUserProfile; Diagnostics
     * (LogsActivity.buildIdentityText / buildPersonaCheckText) seeds
     * the same two fields before reading these getters.
     */
    private static String profileSeedSuffixP114() {
        String androidId = sAndroidId;
        if (androidId == null || androidId.isEmpty()) {
            return "";
        }
        String model = effectiveModel();
        return ":" + androidId + ":" + (model == null ? "" : model);
    }

    private static String scanHex(int index) {
        String md5 = Md5Utils.md5("scan-ssid:" + sUserId + ":" + index + ":"
                + BlackBoxCore.getHostPkg() + profileSeedSuffixP114() + saltSuffix());
        if (md5 == null || md5.length() < 4) {
            return "0000";
        }
        return md5.substring(0, 4).toUpperCase(Locale.US);
    }

    /** First 6 bytes of MD5(seed), first byte forced locally-administered unicast. */
    private static byte[] derivedMacBytesForSeed(String seed) {
        byte[] bytes = new byte[6];
        String md5 = Md5Utils.md5(seed + saltSuffix());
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
     * (seed "scan-bssid:" + userId + index + hostPkg
     * + profileSeedSuffixP114(), Patch 114 item 1), so it is stable
     * per user/profile, different for every user and every index,
     * re-rolls when the profile Android ID is regenerated or the
     * model changes, and is never the Wi-Fi MAC (a different seed;
     * equality is checked and the last byte flipped if it ever
     * collides). With no profile Android ID set the seed — and so
     * the BSSID — is exactly the pre-Patch-114 value. Never a real
     * router's BSSID.
     */
    public static String fakeScanBssid(int index) {
        byte[] bytes = derivedMacBytesForSeed("scan-bssid:" + sUserId + ":"
                + index + ":" + BlackBoxCore.getHostPkg()
                + profileSeedSuffixP114());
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
     * "bonded-bt:" + userId + hostPkg + profileSeedSuffixP114(),
     * Patch 114 item 1), stable per user/profile, different for
     * every user, and re-rolled when the profile Android ID is
     * regenerated or the model changes. With no profile Android ID
     * set the seed — and so the address — is exactly the
     * pre-Patch-114 value. It is never the Wi-Fi MAC and never any
     * fake scan BSSID (the last byte is bumped until it differs
     * from all of them). Never a real device's address.
     */
    public static String fakeBondedBtAddress() {
        byte[] bytes = derivedMacBytesForSeed("bonded-bt:" + sUserId + ":"
                + BlackBoxCore.getHostPkg() + profileSeedSuffixP114() + saltSuffix());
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
        if (sSsid != null && !sSsid.isEmpty()
                && !isOldAutoSsid(sSsid)) {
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
                + BlackBoxCore.getHostPkg() + saltSuffix());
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
            String md5 = Md5Utils.md5("system-id:" + userId + ":" + model + saltSuffix());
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
                + BlackBoxCore.getHostPkg() + saltSuffix());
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
                + BlackBoxCore.getHostPkg() + saltSuffix());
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
        {"V2310", "vivo", "V2310", "vivo", "V2310", "13", "TP1A.220905.001", "PD2317F_EX_A_13.0.14.0.W20", "41556", "L1"},
        {"CPH2487", "OnePlus", "OP5961L1", "OnePlus", "CPH2487", "13", "SKQ1.221119.001", "T.R4T3.148cf36-1-a6362", "2147483647", "L1"}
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

    // ------------------------------------------------------------------
    // Patch 36: migration for stored profiles holding the OLD
    // (pre-Patch-36) auto-generated device values.
    //
    // Problem: Patch 36 corrects the DEVICE_TABLE rows for V2310
    // (vivo Y17s, Android 13) and CPH2487 (OnePlus 11R 5G, brand
    // OnePlus) — but a stored profile wins over the table: the
    // effective* getters return the stored value whenever it is
    // non-empty. Users 4 (V2310) and 5 (CPH2487) already hold the
    // old wrong values (brand "OPPO", device "CPH2487", build id
    // "TP1A.220905.001", the ":14/" V2310 fingerprint, the old
    // fingerprints and user agents), so the table fix alone would
    // change nothing for them — clones and Diagnostics would keep
    // reporting the old values.
    //
    // Why not the P23 UI re-roll: P23's re-roll lives in
    // UserProfileActivity and runs ONLY on a country change, and
    // its detector ("is it a CURRENT table entry") goes blind the
    // moment the table is corrected — a stored "OPPO" is no longer
    // a table entry, so regenerateStaleDeviceFields would never
    // touch it. There is no country change in this fix, and the
    // user's test flow (build -> install -> Meto -> Diagnostics)
    // never opens the profile screen, so a UI-only migration
    // would never run before the test.
    //
    // So the same detect-old-auto + regenerate rule is wired at
    // the single choke point BOTH consumers share — these
    // effective* getters, which BlackBoxLoader (clone start) and
    // LogsActivity (Diagnostics) both read after loading the
    // stored profile. The mechanism is the one already in this
    // file: effectiveSystemId() ignores a stored 32-hex value
    // left over from the old buggy hook and derives from the
    // table instead — a stored value in a known-old shape can
    // never surface. Here, a stored value that still equals the
    // OLD row's value for the effective model is treated as
    // unset, and the getter falls through to the CORRECTED
    // table exactly as if the field were blank. Nothing is
    // written back: the stored prefs keep the old value until
    // the user next saves the profile, but nothing reads it.
    // A hand-typed value is never touched — only an exact match
    // to an old auto constant (or the old fingerprint / UA shape
    // below) counts as stale. Known limit, same as P23's: a
    // hand-typed value that happens to equal an old auto value
    // (e.g. typing brand "OPPO" for a CPH2487 by hand) is
    // indistinguishable from a generated one and is re-derived
    // too — the profile screen's Generate buttons put a value
    // back, and the per-field Generate / clear-first rule still
    // applies. The UI detector below (UserProfileActivity)
    // is extended with the same old values, so a country change
    // re-rolls a stale field on screen too.
    //
    // OLD rows (pre-Patch-36 DEVICE_TABLE, columns as above).
    // Only the columns that CHANGED can be stale: V2310's old
    // brand/device/manufacturer/product are identical to the
    // new ones, so its fingerprint is stale (old version "14"
    // + old incremental "V2310_13.1.8.1") and its build id is
    // stale too (old "UP1A.231005.007" — an Android 14 build ID
    // — re-derives to "TP1A.220905.001", the standard AOSP
    // Android 13 build ID); CPH2487 is stale in brand, device,
    // manufacturer, build id and fingerprint. Product never
    // changed for either model, so it has no guard.
    // ------------------------------------------------------------------
    private static final String[][] OLD_DEVICE_TABLE = {
        {"V2310", "vivo", "V2310", "vivo", "V2310", "14", "UP1A.231005.007", "V2310_13.1.8.1"},
        {"CPH2487", "OPPO", "CPH2487", "OPPO", "CPH2487", "13", "TP1A.220905.001", "CPH2487_13.1.0.581"}
    };

    /** The OLD row for a model name (column 0 match), or null. */
    private static String[] oldRowForModel(String model) {
        if (model == null) {
            return null;
        }
        String trimmed = model.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        for (int i = 0; i < OLD_DEVICE_TABLE.length; i++) {
            if (trimmed.equals(OLD_DEVICE_TABLE[i][0])) {
                return OLD_DEVICE_TABLE[i];
            }
        }
        return null;
    }

    /**
     * True when the stored value still equals the OLD table's
     * value for that column of the given model — i.e. it is an
     * auto-generated value from before Patch 36, not a hand-typed
     * one. Only columns whose OLD value differs from the NEW
     * table's value can return true (brand/device/manufacturer/
     * buildId for CPH2487; nothing for V2310, whose old values
     * in these columns are unchanged).
     */
    public static boolean isStaleDeviceValue(String model, int column, String value) {
        if (value == null) {
            return false;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return false;
        }
        String[] oldRow = oldRowForModel(model);
        if (oldRow == null || column < 0 || column >= oldRow.length) {
            return false;
        }
        String[] newRow = deviceRowForModel(model);
        if (newRow == null || column >= newRow.length) {
            return false;
        }
        // Stale only when the old value differs from the new one:
        // an unchanged column (e.g. V2310 brand "vivo") was never
        // wrong and must keep passing through untouched.
        return trimmed.equals(oldRow[column]) && !oldRow[column].equals(newRow[column]);
    }

    /**
     * True when the value equals an OLD table value for that
     * column of ANY old row (no model known — the profile screen's
     * looksLikeAutoDeviceValue uses this, so a country change
     * re-rolls a stale field on screen too).
     */
    public static boolean isOldDeviceValue(int column, String value) {
        if (value == null) {
            return false;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return false;
        }
        for (int i = 0; i < OLD_DEVICE_TABLE.length; i++) {
            String[] oldRow = OLD_DEVICE_TABLE[i];
            if (column < 0 || column >= oldRow.length) {
                return false;
            }
            String[] newRow = deviceRowForModel(oldRow[0]);
            if (newRow == null || column >= newRow.length) {
                continue;
            }
            if (trimmed.equals(oldRow[column]) && !oldRow[column].equals(newRow[column])) {
                return true;
            }
        }
        return false;
    }

    /**
     * True when the fingerprint is exactly what the OLD table
     * made for its model: the old row's brand/product/device/
     * version/buildId prefix + an incremental of the old row's
     * length (the derived value only swaps its last 4 chars for
     * per-user hex, so the length still matches) + the
     * ":user/release-keys" tail. Same shape test as
     * UserProfileActivity.looksLikeAutoFingerprint, but against
     * the OLD rows — the new table's rows never match this.
     */
    public static boolean isOldAutoFingerprint(String value) {
        if (value == null) {
            return false;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return false;
        }
        String suffix = ":user/release-keys";
        for (int i = 0; i < OLD_DEVICE_TABLE.length; i++) {
            String[] oldRow = OLD_DEVICE_TABLE[i];
            String[] newRow = deviceRowForModel(oldRow[0]);
            if (newRow == null) {
                continue;
            }
            // Only a row whose fingerprint actually changed can
            // be stale: compare the full old prefix against the
            // new one (brand/product/device/version/buildId).
            String oldPrefix = oldRow[1] + "/" + oldRow[4] + "/" + oldRow[2] + ":"
                    + oldRow[5] + "/" + oldRow[6] + "/";
            String newPrefix = newRow[1] + "/" + newRow[4] + "/" + newRow[2] + ":"
                    + newRow[5] + "/" + newRow[6] + "/";
            if (oldPrefix.equals(newPrefix) && oldRow[7].length() == newRow[7].length()) {
                continue;
            }
            if (trimmed.startsWith(oldPrefix) && trimmed.endsWith(suffix)
                    && trimmed.length() == oldPrefix.length() + oldRow[7].length()
                            + suffix.length()) {
                return true;
            }
        }
        return false;
    }

    /**
     * True when a stored user agent still holds an OLD
     * auto-generated UA: the V2310 one says "Android 14" (the
     * corrected row is Android 13; its build id is unchanged)
     * and the CPH2487 one carries the old build id
     * "TP1A.220905.001". A hand-typed UA containing one of
     * these exact tokens is indistinguishable (same known limit
     * as the other stale checks).
     *
     * Patch 39: also true when the stored UA is this profile's
     * auto UA in every token except its Android version (see
     * isStaleVersionAutoUserAgent). The two literals above only
     * recognise the pre-Patch-36 shapes — but the generator
     * took the version from the userId-derived row while the
     * model/build id came from the profile, so a regenerated UA
     * pairs the NEW build id with the OLD version ("Android 14;
     * V2310 Build/TP1A.220905.001;" — Diagnostics #17, user 1),
     * which matches neither literal and was returned verbatim.
     */
    public static boolean isOldAutoUserAgent(String value) {
        if (value == null) {
            return false;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return false;
        }
        if (trimmed.contains("Android 14; V2310 Build/UP1A.231005.007;")) {
            return true;
        }
        if (trimmed.contains("CPH2487 Build/TP1A.220905.001;")) {
            return true;
        }
        return isStaleVersionAutoUserAgent(trimmed)
                || isStaleDivergentAutoUserAgent(trimmed)
                || isPre126AutoUserAgent(trimmed);
    }

    /**
     * Patch 126: true when a stored UA is the pre-126 auto
     * shape, with a language token and no wv or Version token.
     * Only the exact auto skeleton counts, and only when its
     * model is a device table model, so a free text hand typed
     * UA is kept. A hand typed UA in the exact old auto shape
     * naming a table model is indistinguishable, the same
     * known limit as the other stale checks.
     */
    public static boolean isPre126AutoUserAgent(String value) {
        if (value == null) {
            return false;
        }
        String trimmed = value.trim();
        if (!trimmed.startsWith("Mozilla/5.0 (Linux; Android ")
                || trimmed.contains("; wv)")
                || trimmed.contains("Version/4.0")
                || !trimmed.contains(" AppleWebKit/537.36"
                        + " (KHTML, like Gecko) Chrome/")
                || !trimmed.endsWith(" Mobile Safari/537.36")) {
            return false;
        }
        int versionEnd = trimmed.indexOf(';',
                "Mozilla/5.0 (Linux; Android ".length());
        int buildMarker = versionEnd < 0 ? -1
                : trimmed.indexOf(" Build/", versionEnd);
        if (buildMarker < 0) {
            return false;
        }
        String uaModel = trimmed.substring(versionEnd + 1, buildMarker).trim();
        if (deviceRowForModel(uaModel) == null) {
            return false;
        }
        int buildEnd = trimmed.indexOf(';', buildMarker);
        int parenEnd = buildEnd < 0 ? -1
                : trimmed.indexOf(')', buildEnd);
        if (parenEnd <= buildEnd) {
            return false;
        }
        String lang = trimmed.substring(buildEnd + 1, parenEnd).trim();
        return lang.matches("[a-z]{2,3}-[A-Z]{2}");
    }

    /**
     * Patch 119: auto-skeleton UA from a DIFFERENT persona than
     * the effective profile — UA model is a device-table model
     * other than the effective model, or UA build id is a table
     * build id other than the effective build id, or the UA
     * language-country token names a country other than the
     * profile country. Diagnostics #22 user 1: stored Redmi
     * Note 12 / TKQ1 / hi-IN UA beside SM-A546B / UP1A / BD —
     * the country-change path re-rolled the device block but
     * never the UA, and the old stale check required model AND
     * build id to already match, so the most divergent UA was
     * the least detected. Free-text / non-table hand UAs are
     * kept; an auto-shape hand UA naming another table device
     * is indistinguishable from a generated one (known limit).
     * User 0 (Pixel 7a / UP1A / en-BD) matches on every token
     * and is untouched.
     */
    public static boolean isStaleDivergentAutoUserAgent(String value) {
        if (value == null) {
            return false;
        }
        String trimmed = value.trim();
        if (!trimmed.startsWith("Mozilla/5.0 (Linux; Android ")
                || !trimmed.contains(" AppleWebKit/537.36")) {
            return false;
        }
        int versionEnd = trimmed.indexOf(';',
                "Mozilla/5.0 (Linux; Android ".length());
        int buildMarker = versionEnd < 0 ? -1
                : trimmed.indexOf(" Build/", versionEnd);
        if (buildMarker < 0) {
            return false;
        }
        String uaModel = trimmed.substring(versionEnd + 1, buildMarker).trim();
        int buildEnd = trimmed.indexOf(';', buildMarker);
        if (buildEnd <= buildMarker) {
            return false;
        }
        String uaBuildId = trimmed.substring(
                buildMarker + " Build/".length(), buildEnd).trim();
        for (int i = 0; i < DEVICE_TABLE.length; i++) {
            if (uaModel.equals(DEVICE_TABLE[i][0])
                    && !uaModel.equals(effectiveModel())) {
                return true;
            }
            if (uaBuildId.equals(DEVICE_TABLE[i][6])
                    && !uaBuildId.equals(effectiveBuildId())) {
                return true;
            }
        }
        // "; <lang>-<CC>)" token after the build id.
        String country = sCountryCode;
        if (country != null && !country.isEmpty()) {
            int langEnd = trimmed.indexOf(')', buildEnd);
            if (langEnd > buildEnd) {
                String lang = trimmed.substring(buildEnd + 1, langEnd).trim();
                int dash = lang.lastIndexOf('-');
                if (dash > 0 && dash + 1 < lang.length()) {
                    String uaCountry = lang.substring(dash + 1).trim();
                    if (uaCountry.length() == 2
                            && !uaCountry.equalsIgnoreCase(country)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Patch 119 cluster auto-repair gate (existing broken
     * profiles): returns the timezone the profile country
     * should have ONLY when the whole stale cluster is present
     * — profile country C set, stored timezone is exactly the
     * table timezone of a DIFFERENT country O, and the stored
     * auto-skeleton UA carries O as its language-country while
     * its model differs from the stored profile model. That
     * cluster proves an earlier country pick was stranded by a
     * country change; a lone timezone difference (deliberate
     * travel persona) returns null and is never touched.
     * Caller rewrites the timezone and removes the stored UA
     * (derived UA is coherent). Language is never touched.
     */
    public static String patch119ClusterRepairedTimezone(
            String country, String timezone, String userAgent,
            String storedModel) {
        if (country == null || country.isEmpty()
                || timezone == null || timezone.isEmpty()
                || userAgent == null
                || storedModel == null || storedModel.isEmpty()) {
            return null;
        }
        // Timezone already matches own country: never repair,
        // even if another country shares the same zone.
        if (timezone.equals(timezoneForCountry(country))) {
            return null;
        }
        String ua = userAgent.trim();
        if (!ua.startsWith("Mozilla/5.0 (Linux; Android ")
                || !ua.contains(" AppleWebKit/537.36")) {
            return null;
        }
        int versionEnd = ua.indexOf(';',
                "Mozilla/5.0 (Linux; Android ".length());
        int buildMarker = versionEnd < 0 ? -1
                : ua.indexOf(" Build/", versionEnd);
        if (buildMarker < 0) {
            return null;
        }
        String uaModel = ua.substring(versionEnd + 1, buildMarker).trim();
        // Proven model mismatch required, and the UA model must
        // be a device-table model (generated shape), not any
        // hand-typed name.
        if (uaModel.equals(storedModel)) {
            return null;
        }
        boolean uaModelInTable = false;
        for (int i = 0; i < DEVICE_TABLE.length; i++) {
            if (uaModel.equals(DEVICE_TABLE[i][0])) {
                uaModelInTable = true;
                break;
            }
        }
        if (!uaModelInTable) {
            return null;
        }
        int buildEnd = ua.indexOf(';', buildMarker);
        int langEnd = buildEnd < 0 ? -1 : ua.indexOf(')', buildEnd);
        if (langEnd <= buildEnd) {
            return null;
        }
        String lang = ua.substring(buildEnd + 1, langEnd).trim();
        int dash = lang.lastIndexOf('-');
        if (dash <= 0 || dash + 1 >= lang.length()) {
            return null;
        }
        String uaCountry = lang.substring(dash + 1).trim();
        if (uaCountry.equalsIgnoreCase(country)) {
            return null;
        }
        // The other country must be BOTH the UA language-country
        // AND a country whose table timezone is the stored one
        // (shared zones: check every candidate, not first match).
        for (int i = 0; i < CAPITAL_TABLE.length; i++) {
            if (uaCountry.equalsIgnoreCase(CAPITAL_TABLE[i][0])
                    && timezone.equals(CAPITAL_TABLE[i][3])) {
                return timezoneForCountry(country);
            }
        }
        return null;
    }

    /**
     * Patch 39: true when the stored UA is this profile's
     * auto-generated UA in every token except its Android
     * version — the auto skeleton ("Mozilla/5.0 (Linux;
     * Android ..." + " AppleWebKit/537.36"), the effective
     * model, and the effective build id all match, but the
     * "Android N" token disagrees with the profile RELEASE
     * (effectiveAndroidVersion(), the Build.VERSION.RELEASE
     * source). That is exactly the shape the pre-Patch-39
     * generator produced for a user whose stored model differs
     * from the userId row (user 1: "Android 14; V2310 Build/
     * TP1A.220905.001;" — model and build id right, version
     * from the Pixel 7a row). A hand-typed UA is never
     * touched: any other model, build id or shape passes
     * through untouched. Known limit, same as the literals
     * above: a hand-typed UA that happens to be exactly this
     * profile's auto UA with a wrong version is
     * indistinguishable from a generated one and re-derives
     * too. False when the profile RELEASE is unknown (null):
     * without an expected version there is nothing to compare
     * against, so the stored value is kept.
     */
    public static boolean isStaleVersionAutoUserAgent(String value) {
        if (value == null) {
            return false;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return false;
        }
        // Auto skeleton only — anything else is hand-typed.
        if (!trimmed.startsWith("Mozilla/5.0 (Linux; Android ")
                || !trimmed.contains(" AppleWebKit/537.36")) {
            return false;
        }
        String release = effectiveAndroidVersion();
        if (release == null || release.isEmpty()) {
            return false;
        }
        // "Android <version>;" — the token right after the prefix.
        int versionStart = "Mozilla/5.0 (Linux; Android ".length();
        int versionEnd = trimmed.indexOf(';', versionStart);
        if (versionEnd <= versionStart) {
            return false;
        }
        String uaVersion = trimmed.substring(versionStart, versionEnd).trim();
        if (uaVersion.isEmpty() || uaVersion.equals(release)) {
            return false;
        }
        // "; <model> Build/<buildId>;" — the tokens after the version.
        int buildMarker = trimmed.indexOf(" Build/", versionEnd);
        if (buildMarker < 0) {
            return false;
        }
        String uaModel = trimmed.substring(versionEnd + 1, buildMarker).trim();
        int buildEnd = trimmed.indexOf(';', buildMarker);
        if (buildEnd <= buildMarker) {
            return false;
        }
        String uaBuildId = trimmed.substring(buildMarker + " Build/".length(),
                buildEnd).trim();
        return uaModel.equals(effectiveModel())
                && uaBuildId.equals(effectiveBuildId());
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
        if (brand != null && !brand.isEmpty()
                && !isStaleDeviceValue(effectiveModel(userId, sModel), 1, brand)) {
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
        if (device != null && !device.isEmpty()
                && !isStaleDeviceValue(effectiveModel(userId, sModel), 2, device)) {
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
        if (manufacturer != null && !manufacturer.isEmpty()
                && !isStaleDeviceValue(effectiveModel(userId, sModel), 3, manufacturer)) {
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
        if (productName != null && !productName.isEmpty()
                && !isStaleDeviceValue(effectiveModel(userId, sModel), 4, productName)) {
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
        if (buildId != null && !buildId.isEmpty()
                && !isStaleDeviceValue(effectiveModel(userId, sModel), 6, buildId)) {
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
        if (fingerprint != null && !fingerprint.isEmpty()
                && !isOldAutoFingerprint(fingerprint)) {
            return fingerprint;
        }
        String[] entry = derivedDeviceEntry(userId);
        String suffix = "0000";
        String md5 = Md5Utils.md5("fingerprint:" + userId + ":"
                + BlackBoxCore.getHostPkg() + saltSuffix());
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
                + BlackBoxCore.getHostPkg() + saltSuffix());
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
     * values above (profile override wins, else the effective
     * model's table row — Patch 39: the version is the effective
     * model's Android version, the same source as
     * Build.VERSION.RELEASE, never the userId row's version);
     * the language is the profile language + country
     * ("bn-BD", "de-DE") or "en-US" when neither is set; the
     * Chrome version is derived per user from MD5("ua:" + userId
     * + ":" + hostPkg) — major 120-135, so two users' UAs differ
     * in the Chrome build too. The "; language" token follows the
     * older Android UA shape (newer Chrome UAs omit it). The
     * WebViewUserAgentHook (Patch 24) returns this same value, so
     * Diagnostics and the wire agree.
     */
    public static String effectiveUserAgent() {
        if (sUserAgent != null && !sUserAgent.isEmpty()
                && !isOldAutoUserAgent(sUserAgent)) {
            return sUserAgent;
        }
        // Patch 36: pass the EFFECTIVE build id, not the raw
        // stored one — a stored old build id ("TP1A.220905.001"
        // for CPH2487) would otherwise leak into a derived UA
        // even though effectiveBuildId() already re-derives it.
        // A hand-typed build id passes through unchanged.
        return effectiveUserAgent(sUserId, sModel, effectiveBuildId(), sLocaleTag, sCountryCode);
    }

    public static void setUserAgent(String userAgent) {
        sUserAgent = userAgent;
    }

    /** Patch 126: capture the real WebView Chrome version. */
    public static void setRealWebViewChromeVersion(String version) {
        if (version != null && version.matches("[0-9]+\\.[0-9]+\\.[0-9]+\\.[0-9]+")) {
            sRealWebViewChromeVersion = version;
        }
    }

    public static String getRealWebViewChromeVersion() {
        return sRealWebViewChromeVersion;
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
        // Patch 39: the Android version comes from the row of the
        // model this UA actually names — the same source as
        // Build.VERSION.RELEASE (effectiveAndroidVersion()), NOT
        // from the userId-derived row. The old code took entry[5]
        // from derivedDeviceEntry(userId): for a user whose stored
        // model differs from the userId row (user 1: stored V2310,
        // version 13, but userId row Pixel 7a, version 14) every
        // regenerated UA mixed the wrong version with the right
        // model/build id — "Android 14; V2310 Build/
        // TP1A.220905.001" (Diagnostics #17). A hand-typed model
        // with no table row keeps the old fallback (the userId
        // row's version): inventing a version for an unknown
        // model would be worse than the row default.
        String version = entry[5];
        String[] modelRow = deviceRowForModel(fakeModel);
        if (modelRow != null && modelRow.length > 5
                && modelRow[5] != null && !modelRow[5].isEmpty()) {
            version = modelRow[5];
        }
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
                + BlackBoxCore.getHostPkg() + saltSuffix());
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
        // Patch 126 item 1.9: real WebView UA shape. The wv and
        // Version tokens are what a WebView on a real phone
        // sends, the language token is gone from modern Chrome
        // UAs, and the Chrome version is the real WebView
        // version captured in this process when there is one,
        // so the UA agrees with the WebView package record.
        // The lang value is still derived above for the stale
        // checks that read stored UAs; it is not served.
        // Patch 163 step 7: derived only, never real
        // WebView Chrome version.
        String chromeVersion = major + ".0." + build + "." + patch;
        return "Mozilla/5.0 (Linux; Android " + version + "; " + fakeModel
                + " Build/" + fakeBuildId + "; wv) AppleWebKit/537.36"
                + " (KHTML, like Gecko) Version/4.0 Chrome/" + chromeVersion
                + " Mobile Safari/537.36";
    }

    // ------------------------------------------------------------------
    // Patch 34: Build.* static-field values (BuildFields.java).
    //
    // The fields below have no stored profile override of their own:
    // they are derived from the SAME device-table row the ro.* hooks
    // and the WebView UA already use, so every channel agrees:
    // Build.MODEL == ro.product.model == the UA model, Build.ID ==
    // ro.build.id, Build.FINGERPRINT == ro.build.fingerprint,
    // Build.VERSION.RELEASE == the table's Android version (column 5)
    // and Build.VERSION.SDK_INT is the SDK level of that version.
    // A hand-typed model override still wins for MODEL/BRAND/etc.
    // (the existing effective* getters above), and the row lookup
    // below follows the EFFECTIVE model — so a hand-typed model
    // that IS a table row gets that row's board/SoC values.
    //
    // BUILD_TABLE columns: 0 model (must equal DEVICE_TABLE
    // column 0), 1 board, 2 hardware, 3 SoC model (chip number),
    // 4 SoC manufacturer, 5 build user, 6 build host.
    //
    // Sources, per column — VERIFIED = published spec, DERIVED =
    // computed from the table, CONSTANT = per-model constant in the
    // public build-server pattern, NOT read from a real device of
    // that model (see NOT_DONE.md Patch 34):
    //   board/hardware: the SoC platform codename (VERIFIED public
    //     spec — Exynos 1380, Tensor G2 = gs201, Snapdragon 685 =
    //     bengal, Snapdragon 8 Gen 2 = kalama, Snapdragon 778G =
    //     lahaina, Snapdragon 8+ Gen 1 = taro, Helio G85 board
    //     k69v1_64_k510 / hardware mt6768). Samsung reports the
    //     platform for both BOARD and HARDWARE; Qualcomm devices
    //     report "qcom" as HARDWARE; MediaTek devices report the
    //     platform (mt6768) as HARDWARE.
    //   socModel: the chip model number (VERIFIED public spec —
    //     Exynos 1380 = S5E8835, Tensor G2 = GS201, SD 685 = SM6225,
    //     SD 8 Gen 2 = SM8550, SD 778G = SM7325, SD 8+ Gen 1 =
    //     SM8475, Helio G85 = MT6769).
    //   socManufacturer: the SoC vendor (VERIFIED public spec).
    //   user/host: CONSTANT — no table column carries them and the
    //     fingerprint format has no slot for them. Samsung builds
    //     use user "dpi" and a "21DJx" build host (the Spoofgalaxy
    //     S24 Ultra example uses "dpi"/"21DJB"); Pixel builds use
    //     "android-build" and an "abfarm-…" host; the other vendors
    //     use "builder" and a vendor build host. These are plausible
    //     constants, never verified against a real device of the
    //     model — a wrong host is itself a tell, so a phone test
    //     that reads USER/HOST on a real device of each model is
    //     still needed (NOT_DONE.md).
    //   DISPLAY / INCREMENTAL / RELEASE / SDK_INT / CODENAME /
    //     TYPE / TAGS: DERIVED — DISPLAY is buildId + "." +
    //     incremental (the AOSP ro.build.display.id shape),
    //     INCREMENTAL is the table build number (column 7), RELEASE
    //     is the table Android version (column 5), SDK_INT is the
    //     SDK level of that version, CODENAME is "REL" (release
    //     builds), TYPE/TAGS are parsed from the effective
    //     fingerprint's ":type/tags" tail ("user"/"release-keys"
    //     for every table row).
    //
    // Unknown model: a hand-typed model outside the table has no
    // BUILD_TABLE row, so the board/SoC/user/host getters return
    // null and BuildFields leaves those fields unwritten (REAL) —
    // inventing a board for an unknown model would be worse than
    // leaving the real one. RELEASE/INCREMENTAL/TYPE/TAGS still
    // derive from the effective fingerprint in that case, so they
    // stay consistent with the fingerprint the clone reports.
    // ------------------------------------------------------------------

    private static final String[][] BUILD_TABLE = {
        // SM-A546B Galaxy A54 — Exynos 1380 (S5E8835).
        {"SM-A546B", "exynos1380", "exynos1380", "S5E8835", "Samsung", "dpi", "21DJF"},
        // Pixel 7a — Google Tensor G2 (GS201).
        {"Pixel 7a", "gs201", "gs201", "GS201", "Google", "android-build", "abfarm-01"},
        // Redmi Note 12 — Snapdragon 685 (SM6225).
        {"Redmi Note 12", "bengal", "qcom", "SM6225", "Qualcomm", "builder", "miui-ota-bd01"},
        // SM-S911B Galaxy S23 — Snapdragon 8 Gen 2 (SM8550).
        {"SM-S911B", "kalama", "qcom", "SM8550", "Qualcomm", "dpi", "21DJG"},
        // V2310 vivo Y17s — MediaTek Helio G85 (MT6769).
        {"V2310", "k69v1_64_k510", "mt6768", "MT6769", "MediaTek", "builder", "vivo-build-01"},
        // CPH2487 OnePlus 11R 5G — Snapdragon 8+ Gen 1 (SM8475).
        {"CPH2487", "taro", "qcom", "SM8475", "Qualcomm", "builder", "oneplus-build-01"}
    };

    /** The BUILD_TABLE row for a model name (column 0 match), or null when the model has no row. */
    public static String[] buildRowForModel(String model) {
        if (model == null) {
            return null;
        }
        String trimmed = model.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        for (int i = 0; i < BUILD_TABLE.length; i++) {
            if (trimmed.equals(BUILD_TABLE[i][0])) {
                return BUILD_TABLE[i].clone();
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Patch 53: per-model CPU / RAM / kernel table (CPU_TABLE).
    //
    // Feeds the Patch 53 fake files in BActivityThread:
    // /sys CPU freq + topology files, /proc/meminfo and the
    // /proc/version fallback (when the real file cannot be read —
    // the second-phone export showed EACCES there, so the old
    // "keep the real kernel token" rule alone left no redirect).
    //
    // CPU_TABLE columns: 0 model (must equal DEVICE_TABLE
    // column 0), 1 per-CPU max freq in kHz, comma-separated in
    // cpu order (one value per core — cluster layout), 2 min
    // freq in kHz (one value, all cores), 3 total RAM in MB,
    // 4 kernel version string for the /proc/version fallback.
    //
    // Sources, per column — VERIFIED = published chipset/device
    // spec, PLAUSIBLE = a plausible constant, NOT read from a
    // real sysfs dump of that model (see NOT_DONE.md Patch 53):
    //   per-CPU max freq: VERIFIED public spec — the chipset's
    //     advertised max clocks per cluster (Exynos 1380 4xA78
    //     2.4 + 4xA55 2.0 GHz; Tensor G2 2xX1 2.85 + 2xA78 2.35 +
    //     4xA55 1.8; Snapdragon 685 4xA73 2.8 + 4xA53 1.9;
    //     Snapdragon 8 Gen 2 1xX3 3.36 + 2xA715 2.8 + 2xA710 2.8
    //     + 3xA510 2.0; Helio G85 2xA75 2.0 + 6xA55 1.8;
    //     Snapdragon 8+ Gen 1 1xX2 3.19 + 3xA710 2.75 + 4xA510
    //     2.0). Every row is 8 cores — the same count the host
    //     phone showed (cpu0..cpu7 in the second-phone export).
    //   min freq: PLAUSIBLE — 400000 kHz (400 MHz) for every
    //     row; no real sysfs dump was read for any model.
    //   total RAM: VERIFIED public spec for the common variant
    //     (A54 8 GB, Pixel 7a 8 GB, Redmi Note 12 8 GB, S23
    //     8 GB, Y17s 4 GB, OnePlus 11R 8 GB). Redmi Note 12,
    //     Y17s and 11R also ship other RAM sizes — the table
    //     picks the common one, so a different-variant profile
    //     reports the table size, not the variant's (NOT_DONE).
    //   kernel: PLAUSIBLE — the chipset-era kernel series with
    //     a typical patch level (5.15 / 5.10 / 4.19); the exact
    //     patch number was NOT read from a real device of the
    //     model. Only used when the real /proc/version cannot
    //     be read at all — when it can, the real kernel token
    //     is kept (redirectProcVersion's old rule).
    //
    // Unknown model: a hand-typed model outside the table has
    // no row, so every getter below returns its fail-open value
    // (0 / -1 / null) and BActivityThread installs NO redirect
    // for these files — inventing CPU data for an unknown model
    // would be worse than leaving the real files.
    // ------------------------------------------------------------------

    private static final String[][] CPU_TABLE = {
        // SM-A546B Galaxy A54 — Exynos 1380.
        {"SM-A546B", "2400000,2400000,2400000,2400000,2000000,2000000,2000000,2000000", "400000", "8192", "5.15.94-android13-8"},
        // Pixel 7a — Google Tensor G2.
        {"Pixel 7a", "2850000,2850000,2350000,2350000,1800000,1800000,1800000,1800000", "400000", "8192", "5.10.157-android13-4"},
        // Redmi Note 12 — Snapdragon 685.
        {"Redmi Note 12", "2800000,2800000,2800000,2800000,1900000,1900000,1900000,1900000", "400000", "8192", "4.19.191-android13-9"},
        // SM-S911B Galaxy S23 — Snapdragon 8 Gen 2.
        {"SM-S911B", "3360000,2800000,2800000,2800000,2800000,2000000,2000000,2000000", "400000", "8192", "5.15.123-android13-8"},
        // V2310 vivo Y17s — MediaTek Helio G85.
        {"V2310", "2000000,2000000,1800000,1800000,1800000,1800000,1800000,1800000", "400000", "4096", "4.19.191-android13-9"},
        // CPH2487 OnePlus 11R 5G — Snapdragon 8+ Gen 1.
        {"CPH2487", "3190000,2750000,2750000,2750000,2000000,2000000,2000000,2000000", "400000", "8192", "5.10.157-android13-4"}
    };

    /** The CPU_TABLE row for a model name (column 0 match), or null when the model has no row. */
    public static String[] cpuTableRowForModel(String model) {
        if (model == null) {
            return null;
        }
        String trimmed = model.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        for (int i = 0; i < CPU_TABLE.length; i++) {
            if (trimmed.equals(CPU_TABLE[i][0])) {
                return CPU_TABLE[i].clone();
            }
        }
        return null;
    }

    /** Core count for the effective model (column 1 length), or 0 when the model has no row. */
    public static int effectiveCpuCount() {
        try {
            String[] row = cpuTableRowForModel(effectiveModel());
            if (row == null || row.length <= 1 || row[1] == null || row[1].isEmpty()) {
                return 0;
            }
            return row[1].split(",").length;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /** Max freq in kHz for one CPU of the effective model (column 1), or -1 when unknown. */
    public static int effectiveCpuMaxFreqKHz(int cpu) {
        try {
            String[] row = cpuTableRowForModel(effectiveModel());
            if (row == null || row.length <= 1 || row[1] == null) {
                return -1;
            }
            String[] parts = row[1].split(",");
            if (cpu < 0 || cpu >= parts.length) {
                return -1;
            }
            return Integer.parseInt(parts[cpu].trim());
        } catch (Throwable ignored) {
            return -1;
        }
    }

    /** Min freq in kHz for the effective model (column 2, all cores), or -1 when unknown. */
    public static int effectiveCpuMinFreqKHz() {
        try {
            String[] row = cpuTableRowForModel(effectiveModel());
            if (row == null || row.length <= 2 || row[2] == null) {
                return -1;
            }
            return Integer.parseInt(row[2].trim());
        } catch (Throwable ignored) {
            return -1;
        }
    }

    /** Total RAM in MB for the effective model (column 3), or 0 when the model has no row. */
    public static int effectiveTotalRamMB() {
        try {
            String[] row = cpuTableRowForModel(effectiveModel());
            if (row == null || row.length <= 3 || row[3] == null) {
                return 0;
            }
            return Integer.parseInt(row[3].trim());
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /** Kernel version string for the effective model (column 4), or null when the model has no row. */
    public static String effectiveKernelVersion() {
        try {
            String[] row = cpuTableRowForModel(effectiveModel());
            if (row == null || row.length <= 4 || row[4] == null || row[4].isEmpty()) {
                return null;
            }
            return row[4];
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** One BUILD_TABLE column for the effective model, or null when the model has no row. */
    private static String buildColumnForEffectiveModel(int column) {
        String[] row = buildRowForModel(effectiveModel());
        if (row == null || row.length <= column) {
            return null;
        }
        return row[column];
    }

    /** Build.BOARD for the effective model (table column 1), or null when the model has no row. */
    public static String effectiveBoard() {
        return buildColumnForEffectiveModel(1);
    }

    /** Build.HARDWARE for the effective model (table column 2), or null when the model has no row. */
    public static String effectiveHardware() {
        return buildColumnForEffectiveModel(2);
    }

    /** Build.SOC_MODEL for the effective model (table column 3 — chip number), or null when the model has no row. */
    public static String effectiveSocModel() {
        return buildColumnForEffectiveModel(3);
    }

    /** Build.SOC_MANUFACTURER for the effective model (table column 4), or null when the model has no row. */
    public static String effectiveSocManufacturer() {
        return buildColumnForEffectiveModel(4);
    }

    /** Build.USER for the effective model (table column 5 — per-model constant), or null when the model has no row. */
    public static String effectiveBuildUser() {
        return buildColumnForEffectiveModel(5);
    }

    /** Build.HOST for the effective model (table column 6 — per-model constant), or null when the model has no row. */
    public static String effectiveBuildHost() {
        return buildColumnForEffectiveModel(6);
    }

    /**
     * The Android version a clone reports (Build.VERSION.RELEASE):
     * the DEVICE_TABLE version (column 5) for the effective model,
     * else the version parsed from the effective fingerprint
     * ("…:14/…" → "14"). Null only when neither yields a version —
     * BuildFields then leaves RELEASE unwritten (REAL).
     */
    public static String effectiveAndroidVersion() {
        String[] row = deviceRowForModel(effectiveModel());
        if (row != null && row.length > 5 && row[5] != null && !row[5].isEmpty()) {
            return row[5];
        }
        String[] parts = fingerprintParts(effectiveFingerprint());
        if (parts != null && parts.length > 2) {
            int colon = parts[2].indexOf(':');
            if (colon >= 0 && colon + 1 < parts[2].length()) {
                return parts[2].substring(colon + 1);
            }
        }
        return null;
    }

    /**
     * The SDK level for the effective Android version: 31 for 12,
     * 32 for 12L, 33 for 13, 34 for 14, 35 for 15, 36 for 16.
     * Null when the version is unknown — BuildFields then leaves
     * SDK_INT unwritten (REAL) instead of guessing a level.
     */
    public static Integer effectiveSdkInt() {
        String version = effectiveAndroidVersion();
        if (version == null) {
            return null;
        }
        if ("12".equals(version)) {
            return Integer.valueOf(31);
        }
        if ("12L".equals(version)) {
            return Integer.valueOf(32);
        }
        if ("13".equals(version)) {
            return Integer.valueOf(33);
        }
        if ("14".equals(version)) {
            return Integer.valueOf(34);
        }
        if ("15".equals(version)) {
            return Integer.valueOf(35);
        }
        if ("16".equals(version)) {
            return Integer.valueOf(36);
        }
        return null;
    }

    /**
     * The build number a clone reports (Build.VERSION.INCREMENTAL):
     * Patch 112 fingerprint-first — the incremental parsed from
     * the effective fingerprint ("…/buildId/buildNumber:type/…"
     * → buildNumber), else the DEVICE_TABLE build number
     * (column 7). Null only when neither yields one.
     */
    public static String effectiveIncremental() {
        // Patch 112: fingerprint-first. fingerprintForEntry swaps
        // the last 4 chars of the table build number for a per-user
        // suffix, so the table value (TQ3A.230901.001) disagreed
        // with the fingerprint segment (TQ3A.23090162EB). The
        // fingerprint itself is unchanged (server-seen value);
        // INCREMENTAL/DISPLAY/ro.* now follow it. Table is only a
        // fallback for an unparseable fingerprint.
        String[] parts = fingerprintParts(effectiveFingerprint());
        if (parts != null && parts.length > 4) {
            int colon = parts[4].indexOf(':');
            String incremental = colon >= 0
                    ? parts[4].substring(0, colon) : parts[4];
            if (!incremental.isEmpty()) {
                return incremental;
            }
        }
        String[] row = deviceRowForModel(effectiveModel());
        if (row != null && row.length > 7 && row[7] != null && !row[7].isEmpty()) {
            return row[7];
        }
        return null;
    }

    /**
     * Build.DISPLAY for the clone: build id + "." + incremental
     * (the AOSP ro.build.display.id shape, e.g.
     * "UP1A.231005.007.A546BXXU8DXA1"). Null when there is no
     * incremental to append — BuildFields then leaves DISPLAY
     * unwritten (REAL).
     */
    public static String effectiveDisplay() {
        String incremental = effectiveIncremental();
        if (incremental == null || incremental.isEmpty()) {
            return null;
        }
        return effectiveBuildId() + "." + incremental;
    }

    /**
     * Build.TYPE for the clone: the type parsed from the effective
     * fingerprint's ":type/tags" tail ("user" for every table row).
     * "user" when the fingerprint has no parseable tail.
     */
    public static String effectiveBuildType() {
        String[] parts = fingerprintParts(effectiveFingerprint());
        if (parts != null && parts.length > 4) {
            int colon = parts[4].indexOf(':');
            if (colon >= 0 && colon + 1 < parts[4].length()) {
                return parts[4].substring(colon + 1);
            }
        }
        return "user";
    }

    /**
     * Build.TAGS for the clone: the tags parsed from the effective
     * fingerprint's ":type/tags" tail ("release-keys" for every
     * table row). "release-keys" when the fingerprint has no
     * parseable tail.
     */
    public static String effectiveBuildTags() {
        String[] parts = fingerprintParts(effectiveFingerprint());
        if (parts != null && parts.length > 5 && !parts[5].isEmpty()) {
            return parts[5];
        }
        return "release-keys";
    }

    /**
     * The effective fingerprint split on '/': [brand, product,
     * "device:version", buildId, "buildNumber:type", tags].
     * Null when the fingerprint is null or has fewer than 3 parts.
     */
    private static String[] fingerprintParts(String fingerprint) {
        if (fingerprint == null || fingerprint.isEmpty()) {
            return null;
        }
        String[] parts = fingerprint.split("/");
        if (parts.length < 3) {
            return null;
        }
        return parts;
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
    // "screen flash" on the Redmi Note 12 / OnePlus 11R is not a flash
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
        // V2310 vivo Y17s: rear 50 MP f/1.8 1/2.45" 8160x6120
        // 4.1 mm no OIS 1080p; front 8 MP f/2.0 1/3.49" 3280x2464
        // 2.5 mm fixed-focus 1080p.
        {"V2310", "50", "1.8", "2.45", "8160", "6120", "4.1", "0", "0",
            "8", "2.0", "3.49", "3280", "2464", "2.5", "0", "0"},
        // CPH2487 OnePlus 11R 5G: rear 50 MP f/1.8 1/1.56" 8160x6120
        // 5.7 mm OIS 4K; front 16 MP f/2.4 1/3.09" 4656x3492
        // 2.9 mm fixed-focus 1080p.
        {"CPH2487", "50", "1.8", "1.56", "8160", "6120", "5.7", "1", "1",
            "16", "2.4", "3.09", "4656", "3492", "2.9", "0", "0"}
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
    // Patch 35: SENSOR_TABLE — the sensor roster each device-table
    // model reports (research:
    // ~/workspace/clonelab-patch35-sensor-research.md, 2026-12-03).
    // CAMERA_TABLE pattern: one String[] row per sensor of one model,
    // keyed by the model name (column 0, must equal DEVICE_TABLE
    // column 0), parsed by sensorSpecForModel(). Unknown model = no
    // rows = null = do not fake (hooks pass the real sensors through).
    //
    // Columns (all strings, parsed by sensorSpecForModel):
    //   0 model
    //   1 sensor type (android.hardware.Sensor.TYPE_* int: 1 accel,
    //     2 magnetic field, 4 gyroscope, 5 light, 6 pressure,
    //     8 proximity, 9 gravity, 10 linear acceleration,
    //     11 rotation vector, 15 game rotation vector,
    //     18 step detector, 19 step counter,
    //     20 geomagnetic rotation vector)
    //   2 name, 3 vendor, 4 version
    //   5 maxRange, 6 resolution, 7 power (mA)
    //   8 minDelay (us), 9 maxDelay (us), 10 reporting mode
    //     (0 continuous, 1 on-change), 11 fifo reserved event
    //     count, 12 fifo max event count
    //  13 virtual "1"/"0" — "1" means the sensor is SOFTWARE /
    //     virtual on this model, not a hardware part (Y17s gyroscope,
    //     A54 proximity).
    //
    // What is VERIFIED and what is NOT (read the research report,
    // do not present the placeholders as measured values):
    // - Presence / absence per model is VERIFIED (GSMArena, official
    //   spec pages, vivo/OnePlus/mi.com): barometer ONLY on Pixel 7a
    //   and Galaxy S23 — NOT on SM-A546B (USA model only), Redmi
    //   Note 12, Y17s, OnePlus 11R. Y17s has NO real gyroscope
    //   (vivo official: "virtual gyroscope"). Hall sensor / IR
    //   blaster / colour spectrum are NOT SensorManager types and
    //   are not in this table.
    // - IMU chip name/vendor is VERIFIED only for SM-A546B
    //   (LSM6DSOTR) and Pixel 7a (LSM6DSV, BumpRecorder device
    //   uploads). S23 (LSM6DSO) and Redmi Note 12 (lsm6dsoq) are
    //   GUESS from sibling models (dm3q / ruby) — labelled GUESS in
    //   the row comments. Y17s and 11R chip names are UNKNOWN: the
    //   rows use the generic name + vendor "Generic", never an
    //   invented chip name. Magnetometer / light / proximity /
    //   pressure names are UNKNOWN on every model: generic name +
    //   vendor "Generic" (A54 proximity vendor "Samsung" is the
    //   one VERIFIED exception — virtual proximity sensing is a
    //   Samsung feature). Composite sensors (gravity, linear
    //   acceleration, rotation vector, game / geomagnetic RV) are
    //   "expected (UNVERIFIED)" from Android HAL rules — they are
    //   in the table because the HAL normally synthesises them from
    //   accel + magneto (+ gyro), NOT because each was measured.
    // - ALL numbers (maxRange / resolution / power / version /
    //   minDelay / maxDelay / fifo) are UNVERIFIED placeholders:
    //   NO public SensorManager dump exists for ANY of the six
    //   models. maxRange uses the conventional Android values from
    //   the research report (accel 39.2266 m/s^2 = +-4 g, gyro
    //   34.9066 rad/s = +-2000 dps, magneto 2000 uT, light
    //   40000 lx, proximity 5 cm, pressure 1100 hPa). minDelay for
    //   accel/gyro is DERIVED from BumpRecorder-observed sampling
    //   rates (A54 500 Hz -> ~2000 us, 7a 476.2 Hz -> ~2100 us,
    //   S23/Note 12 sibling 434.8 Hz -> ~2300 us); every other
    //   minDelay is a generic placeholder (10000 us, or 0 where the
    //   sensor is on-change / rate-undocumented). Resolution /
    //   power / version / fifo are conventional placeholders.
    //   Replace ALL of them from a real `adb shell dumpsys
    //   sensorservice` dump (or a Sensor List app) on the actual
    //   phones — a wrong-but-plausible number is itself a
    //   fingerprint tell (NOT_DONE.md, Patch 35).
    // - Step counter / detector: included ONLY where the IMU chip
    //   family is known to have a hardware pedometer (LSM6DSO
    //   family: A54, 7a, S23, Note 12 — GUESS from the chip
    //   family). OMITTED for Y17s and 11R: "unknown" (budget MTK /
    //   unknown chip) — an unknown sensor is not claimed either
    //   way. Game rotation vector is OMITTED for Y17s (doubtful
    //   without a real gyro — the research flags it).
    // - DEVICE_TABLE was corrected by Patch 36 (V2310 = vivo Y17s,
    //   Android 13; CPH2487 = OnePlus 11R 5G, brand "OnePlus") —
    //   the SENSOR_TABLE rows below already used the CORRECT
    //   identities. The table correction is done; see the Patch 36
    //   migration note above effectiveBrand() for how stored
    //   profiles holding the OLD auto values re-roll.
    // ------------------------------------------------------------------

    /** One sensor of one device-table model. */
    public static final class SensorSpec {
        public final String model;
        public final int type;
        public final String name;
        public final String vendor;
        public final int version;
        public final float maxRange;
        public final float resolution;
        public final float power;
        public final int minDelay;
        public final int maxDelay;
        public final int reportingMode;
        public final int fifoReservedEventCount;
        public final int fifoMaxEventCount;
        public final boolean isVirtual;

        SensorSpec(String model, int type, String name, String vendor,
                int version, float maxRange, float resolution,
                float power, int minDelay, int maxDelay,
                int reportingMode, int fifoReservedEventCount,
                int fifoMaxEventCount, boolean isVirtual) {
            this.model = model;
            this.type = type;
            this.name = name;
            this.vendor = vendor;
            this.version = version;
            this.maxRange = maxRange;
            this.resolution = resolution;
            this.power = power;
            this.minDelay = minDelay;
            this.maxDelay = maxDelay;
            this.reportingMode = reportingMode;
            this.fifoReservedEventCount = fifoReservedEventCount;
            this.fifoMaxEventCount = fifoMaxEventCount;
            this.isVirtual = isVirtual;
        }
    }

    private static final String[][] SENSOR_TABLE = {
        // SM-A546B Galaxy A54 (12 sensors, NO barometer — USA only).
        // Accel/gyro LSM6DSOTR VERIFIED; minDelay 2000 us DERIVED
        // (500 Hz observed). Proximity VIRTUAL (Samsung).
        {"SM-A546B", "1", "LSM6DSOTR Accelerometer", "STMicroelectronics", "1", "39.2266", "0.01", "0.5", "2000", "0", "0", "0", "0", "0"},
        {"SM-A546B", "4", "LSM6DSOTR Gyroscope", "STMicroelectronics", "1", "34.9066", "0.001", "0.5", "2000", "0", "0", "0", "0", "0"},
        {"SM-A546B", "2", "Magnetic Field", "Generic", "1", "2000", "0.15", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"SM-A546B", "5", "Light Sensor", "Generic", "1", "40000", "1.0", "0.1", "0", "0", "0", "0", "0", "0"},
        {"SM-A546B", "8", "Proximity Sensor", "Samsung", "1", "5.0", "1.0", "0.1", "0", "0", "0", "0", "0", "1"},
        {"SM-A546B", "9", "Gravity", "AOSP", "1", "39.2266", "0.01", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"SM-A546B", "10", "Linear Acceleration", "AOSP", "1", "39.2266", "0.01", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"SM-A546B", "11", "Rotation Vector", "AOSP", "1", "1.0", "0.0001", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"SM-A546B", "15", "Game Rotation Vector", "AOSP", "1", "1.0", "0.0001", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"SM-A546B", "20", "Geomagnetic Rotation Vector", "AOSP", "1", "1.0", "0.0001", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"SM-A546B", "19", "Step Counter", "STMicroelectronics", "1", "100000.0", "1.0", "0.1", "0", "0", "1", "0", "0", "0"},
        {"SM-A546B", "18", "Step Detector", "STMicroelectronics", "1", "1.0", "1.0", "0.1", "0", "0", "1", "0", "0", "0"},
        // Pixel 7a (13 sensors — the A54 roster + barometer).
        // Accel/gyro LSM6DSV VERIFIED; minDelay 2100 us DERIVED
        // (476.2 Hz observed).
        {"Pixel 7a", "1", "LSM6DSV Accelerometer", "STMicroelectronics", "1", "39.2266", "0.01", "0.5", "2100", "0", "0", "0", "0", "0"},
        {"Pixel 7a", "4", "LSM6DSV Gyroscope", "STMicroelectronics", "1", "34.9066", "0.001", "0.5", "2100", "0", "0", "0", "0", "0"},
        {"Pixel 7a", "2", "Magnetic Field", "Generic", "1", "2000", "0.15", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"Pixel 7a", "5", "Light Sensor", "Generic", "1", "40000", "1.0", "0.1", "0", "0", "0", "0", "0", "0"},
        {"Pixel 7a", "8", "Proximity Sensor", "Generic", "1", "5.0", "1.0", "0.1", "0", "0", "0", "0", "0", "0"},
        {"Pixel 7a", "6", "Pressure Sensor", "Generic", "1", "1100.0", "0.01", "0.1", "0", "0", "0", "0", "0", "0"},
        {"Pixel 7a", "9", "Gravity", "AOSP", "1", "39.2266", "0.01", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"Pixel 7a", "10", "Linear Acceleration", "AOSP", "1", "39.2266", "0.01", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"Pixel 7a", "11", "Rotation Vector", "AOSP", "1", "1.0", "0.0001", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"Pixel 7a", "15", "Game Rotation Vector", "AOSP", "1", "1.0", "0.0001", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"Pixel 7a", "20", "Geomagnetic Rotation Vector", "AOSP", "1", "1.0", "0.0001", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"Pixel 7a", "19", "Step Counter", "STMicroelectronics", "1", "100000.0", "1.0", "0.1", "0", "0", "1", "0", "0", "0"},
        {"Pixel 7a", "18", "Step Detector", "STMicroelectronics", "1", "1.0", "1.0", "0.1", "0", "0", "1", "0", "0", "0"},
        // Redmi Note 12 (12 sensors, NO barometer). Accel/gyro chip
        // GUESS from sibling Note 12 Pro (ruby, lsm6dsoq); minDelay
        // 2300 us DERIVED from the sibling's 434.8 Hz.
        {"Redmi Note 12", "1", "lsm6dsoq_acc", "STMicroelectronics", "1", "39.2266", "0.01", "0.5", "2300", "0", "0", "0", "0", "0"},
        {"Redmi Note 12", "4", "lsm6dsoq_gyro", "STMicroelectronics", "1", "34.9066", "0.001", "0.5", "2300", "0", "0", "0", "0", "0"},
        {"Redmi Note 12", "2", "Magnetic Field", "Generic", "1", "2000", "0.15", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"Redmi Note 12", "5", "Light Sensor", "Generic", "1", "40000", "1.0", "0.1", "0", "0", "0", "0", "0", "0"},
        {"Redmi Note 12", "8", "Proximity Sensor", "Generic", "1", "5.0", "1.0", "0.1", "0", "0", "0", "0", "0", "0"},
        {"Redmi Note 12", "9", "Gravity", "AOSP", "1", "39.2266", "0.01", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"Redmi Note 12", "10", "Linear Acceleration", "AOSP", "1", "39.2266", "0.01", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"Redmi Note 12", "11", "Rotation Vector", "AOSP", "1", "1.0", "0.0001", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"Redmi Note 12", "15", "Game Rotation Vector", "AOSP", "1", "1.0", "0.0001", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"Redmi Note 12", "20", "Geomagnetic Rotation Vector", "AOSP", "1", "1.0", "0.0001", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"Redmi Note 12", "19", "Step Counter", "STMicroelectronics", "1", "100000.0", "1.0", "0.1", "0", "0", "1", "0", "0", "0"},
        {"Redmi Note 12", "18", "Step Detector", "STMicroelectronics", "1", "1.0", "1.0", "0.1", "0", "0", "1", "0", "0", "0"},
        // SM-S911B Galaxy S23 (13 sensors — A54 roster + barometer).
        // Accel/gyro chip GUESS from sibling S23 Ultra (dm3q,
        // LSM6DSO); minDelay 2300 us DERIVED from the sibling.
        {"SM-S911B", "1", "LSM6DSO Accelerometer", "STMicroelectronics", "1", "39.2266", "0.01", "0.5", "2300", "0", "0", "0", "0", "0"},
        {"SM-S911B", "4", "LSM6DSO Gyroscope", "STMicroelectronics", "1", "34.9066", "0.001", "0.5", "2300", "0", "0", "0", "0", "0"},
        {"SM-S911B", "2", "Magnetic Field", "Generic", "1", "2000", "0.15", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"SM-S911B", "5", "Light Sensor", "Generic", "1", "40000", "1.0", "0.1", "0", "0", "0", "0", "0", "0"},
        {"SM-S911B", "8", "Proximity Sensor", "Generic", "1", "5.0", "1.0", "0.1", "0", "0", "0", "0", "0", "0"},
        {"SM-S911B", "6", "Pressure Sensor", "Generic", "1", "1100.0", "0.01", "0.1", "0", "0", "0", "0", "0", "0"},
        {"SM-S911B", "9", "Gravity", "AOSP", "1", "39.2266", "0.01", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"SM-S911B", "10", "Linear Acceleration", "AOSP", "1", "39.2266", "0.01", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"SM-S911B", "11", "Rotation Vector", "AOSP", "1", "1.0", "0.0001", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"SM-S911B", "15", "Game Rotation Vector", "AOSP", "1", "1.0", "0.0001", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"SM-S911B", "20", "Geomagnetic Rotation Vector", "AOSP", "1", "1.0", "0.0001", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"SM-S911B", "19", "Step Counter", "STMicroelectronics", "1", "100000.0", "1.0", "0.1", "0", "0", "1", "0", "0", "0"},
        {"SM-S911B", "18", "Step Detector", "STMicroelectronics", "1", "1.0", "1.0", "0.1", "0", "0", "1", "0", "0", "0"},
        // V2310 vivo Y17s (9 sensors, NO barometer, NO step counter /
        // detector — VERIFIED absent: neither appears in the
        // specdeviceinfo self-reported sensor list (accel, pseudo-
        // gyro, magnetometer, ALSPS, fingerprint only) — and NO game
        // rotation vector: doubtful without a real gyro).
        // Gyroscope is VIRTUAL (vivo official spec + pseudo-gyro
        // in the self-reported list). Chip names now known
        // (lis2hh12_acc, mmc5603/af6133e, stk33532_light) but the
        // rows keep generic names — the magnetometer chip varies
        // by unit. minDelay UNVERIFIED placeholder (no observed
        // sampling rate for this model).
        {"V2310", "1", "Accelerometer", "Generic", "1", "39.2266", "0.01", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"V2310", "4", "Virtual Gyroscope", "vivo", "1", "34.9066", "0.001", "0.5", "10000", "0", "0", "0", "0", "1"},
        {"V2310", "2", "Magnetic Field", "Generic", "1", "2000", "0.15", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"V2310", "5", "Light Sensor", "Generic", "1", "40000", "1.0", "0.1", "0", "0", "0", "0", "0", "0"},
        {"V2310", "8", "Proximity Sensor", "Generic", "1", "5.0", "1.0", "0.1", "0", "0", "0", "0", "0", "0"},
        {"V2310", "9", "Gravity", "AOSP", "1", "39.2266", "0.01", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"V2310", "10", "Linear Acceleration", "AOSP", "1", "39.2266", "0.01", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"V2310", "11", "Rotation Vector", "AOSP", "1", "1.0", "0.0001", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"V2310", "20", "Geomagnetic Rotation Vector", "AOSP", "1", "1.0", "0.0001", "0.5", "10000", "0", "0", "0", "0", "0"},
        // CPH2487 OnePlus 11R 5G (10 sensors, NO barometer —
        // VERIFIED absent: no barometer in the specdeviceinfo
        // self-reported sensor list or the GSMArena sensor list —
        // and NO step counter / detector: VERIFIED absent the
        // same way. Real gyroscope (bmi26x, not virtual).
        // Chip unknown: generic names. minDelay UNVERIFIED
        // placeholder.
        {"CPH2487", "1", "Accelerometer", "Generic", "1", "39.2266", "0.01", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"CPH2487", "4", "Gyroscope", "Generic", "1", "34.9066", "0.001", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"CPH2487", "2", "Magnetic Field", "Generic", "1", "2000", "0.15", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"CPH2487", "5", "Light Sensor", "Generic", "1", "40000", "1.0", "0.1", "0", "0", "0", "0", "0", "0"},
        {"CPH2487", "8", "Proximity Sensor", "Generic", "1", "5.0", "1.0", "0.1", "0", "0", "0", "0", "0", "0"},
        {"CPH2487", "9", "Gravity", "AOSP", "1", "39.2266", "0.01", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"CPH2487", "10", "Linear Acceleration", "AOSP", "1", "39.2266", "0.01", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"CPH2487", "11", "Rotation Vector", "AOSP", "1", "1.0", "0.0001", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"CPH2487", "15", "Game Rotation Vector", "AOSP", "1", "1.0", "0.0001", "0.5", "10000", "0", "0", "0", "0", "0"},
        {"CPH2487", "20", "Geomagnetic Rotation Vector", "AOSP", "1", "1.0", "0.0001", "0.5", "10000", "0", "0", "0", "0", "0"}
    };

    /**
     * The sensor roster for the model a clone reports
     * (effectiveModel), or null when that model has no sensor row
     * (e.g. a hand-typed model override that matches no table row).
     * Null means "do not fake": the hooks pass the real sensors
     * through rather than presenting another model's roster.
     * All six device-table models have rows.
     */
    public static List<SensorSpec> sensorSpecs() {
        return sensorSpecsForModel(effectiveModel());
    }

    /** The sensor roster for the given model, or null. */
    public static List<SensorSpec> sensorSpecsForModel(String model) {
        if (model == null || model.isEmpty()) {
            return null;
        }
        List<SensorSpec> out = null;
        for (int i = 0; i < SENSOR_TABLE.length; i++) {
            String[] row = SENSOR_TABLE[i];
            if (!model.equals(row[0])) {
                continue;
            }
            SensorSpec spec = parseSensorRow(model, row);
            if (spec == null) {
                continue;
            }
            if (out == null) {
                out = new ArrayList<SensorSpec>();
            }
            out.add(spec);
        }
        // Patch189: unknown model gets a generic basic roster
        // instead of the real host list.
        return out != null ? out : genericSensorSpecs189(model);
    }

    /** The spec for one sensor type of the given model, or null. */
    public static SensorSpec sensorSpecForModel(String model, int type) {
        if (model == null || model.isEmpty()) {
            return null;
        }
        for (int i = 0; i < SENSOR_TABLE.length; i++) {
            String[] row = SENSOR_TABLE[i];
            if (!model.equals(row[0])) {
                continue;
            }
            SensorSpec spec = parseSensorRow(model, row);
            if (spec != null && spec.type == type) {
                return spec;
            }
        }
        // Patch189: unknown model only (no table row at all);
        // a known model lacking this type stays lacking it.
        boolean hasRow189 = false;
        for (int i = 0; i < SENSOR_TABLE.length; i++) {
            if (model.equals(SENSOR_TABLE[i][0])) {
                hasRow189 = true;
                break;
            }
        }
        if (!hasRow189) {
            java.util.List<SensorSpec> generic =
                    genericSensorSpecs189(model);
            for (int i = 0; i < generic.size(); i++) {
                if (generic.get(i).type == type) {
                    return generic.get(i);
                }
            }
        }
        return null;
    }

    // Patch189: near-universal basic types only, generic
    // names/vendors, through the existing fabrication path.
    private static java.util.List<SensorSpec>
            genericSensorSpecs189(String model) {
        String[][] rows189 = {
            {"1", "Accelerometer", "Generic", "39.2266", "0.01"},
            {"4", "Gyroscope", "Generic", "34.9066", "0.001"},
            {"2", "Magnetic Field", "Generic", "2000", "0.15"},
            {"5", "Light Sensor", "Generic", "40000", "1.0"},
            {"8", "Proximity Sensor", "Generic", "5.0", "1.0"},
            {"9", "Gravity", "AOSP", "39.2266", "0.01"},
            {"10", "Linear Acceleration", "AOSP", "39.2266", "0.01"},
            {"11", "Rotation Vector", "AOSP", "1.0", "0.0001"},
        };
        java.util.List<SensorSpec> out189 =
                new ArrayList<SensorSpec>();
        for (int i = 0; i < rows189.length; i++) {
            String[] r = rows189[i];
            out189.add(new SensorSpec(model,
                    Integer.parseInt(r[0]), r[1], r[2], 1,
                    Float.parseFloat(r[3]),
                    Float.parseFloat(r[4]),
                    0.5f, 10000, 0, 0, 0, 0, false));
        }
        return out189;
    }

    private static SensorSpec parseSensorRow(String model, String[] row) {
        try {
            return new SensorSpec(model,
                    Integer.parseInt(row[1]),
                    row[2], row[3],
                    Integer.parseInt(row[4]),
                    Float.parseFloat(row[5]),
                    Float.parseFloat(row[6]),
                    Float.parseFloat(row[7]),
                    Integer.parseInt(row[8]),
                    Integer.parseInt(row[9]),
                    Integer.parseInt(row[10]),
                    Integer.parseInt(row[11]),
                    Integer.parseInt(row[12]),
                    "1".equals(row[13]));
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Short display name for a Sensor.TYPE_* constant. */
    public static String sensorTypeShortName(int type) {
        switch (type) {
            case Sensor.TYPE_ACCELEROMETER:
                return "accel";
            case Sensor.TYPE_MAGNETIC_FIELD:
                return "magneto";
            case Sensor.TYPE_GYROSCOPE:
                return "gyro";
            case Sensor.TYPE_LIGHT:
                return "light";
            case Sensor.TYPE_PRESSURE:
                return "barometer";
            case Sensor.TYPE_PROXIMITY:
                return "proximity";
            case Sensor.TYPE_GRAVITY:
                return "gravity";
            case Sensor.TYPE_LINEAR_ACCELERATION:
                return "linear accel";
            case Sensor.TYPE_ROTATION_VECTOR:
                return "rotation vector";
            case Sensor.TYPE_GAME_ROTATION_VECTOR:
                return "game RV";
            case Sensor.TYPE_STEP_DETECTOR:
                return "step detector";
            case Sensor.TYPE_STEP_COUNTER:
                return "step counter";
            case Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR:
                return "geomagnetic RV";
            default:
                return "type " + type;
        }
    }

    /** The android.sensor.* string type for a Sensor.TYPE_* constant. */
    public static String sensorStringType(int type) {
        switch (type) {
            case Sensor.TYPE_ACCELEROMETER:
                return Sensor.STRING_TYPE_ACCELEROMETER;
            case Sensor.TYPE_MAGNETIC_FIELD:
                return Sensor.STRING_TYPE_MAGNETIC_FIELD;
            case Sensor.TYPE_GYROSCOPE:
                return Sensor.STRING_TYPE_GYROSCOPE;
            case Sensor.TYPE_LIGHT:
                return Sensor.STRING_TYPE_LIGHT;
            case Sensor.TYPE_PRESSURE:
                return Sensor.STRING_TYPE_PRESSURE;
            case Sensor.TYPE_PROXIMITY:
                return Sensor.STRING_TYPE_PROXIMITY;
            case Sensor.TYPE_GRAVITY:
                return Sensor.STRING_TYPE_GRAVITY;
            case Sensor.TYPE_LINEAR_ACCELERATION:
                return Sensor.STRING_TYPE_LINEAR_ACCELERATION;
            case Sensor.TYPE_ROTATION_VECTOR:
                return Sensor.STRING_TYPE_ROTATION_VECTOR;
            case Sensor.TYPE_GAME_ROTATION_VECTOR:
                return Sensor.STRING_TYPE_GAME_ROTATION_VECTOR;
            case Sensor.TYPE_STEP_DETECTOR:
                return Sensor.STRING_TYPE_STEP_DETECTOR;
            case Sensor.TYPE_STEP_COUNTER:
                return Sensor.STRING_TYPE_STEP_COUNTER;
            case Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR:
                return Sensor.STRING_TYPE_GEOMAGNETIC_ROTATION_VECTOR;
            default:
                return null;
        }
    }

    /**
     * One Diagnostics line for the sensors a clone reports: model +
     * roster (short names, virtual sensors flagged, barometer
     * presence stated explicitly), or the honest pass-through note
     * when the model has no row.
     */
    public static String sensorSummary() {
        String model = effectiveModel();
        List<SensorSpec> specs = sensorSpecsForModel(model);
        if (specs == null || specs.isEmpty()) {
            return model + " — no sensor row (unknown model: "
                    + "sensors pass through real)";
        }
        StringBuilder out = new StringBuilder();
        out.append(model).append(" — ").append(specs.size())
                .append(" sensors (");
        boolean hasBarometer = false;
        for (int i = 0; i < specs.size(); i++) {
            SensorSpec spec = specs.get(i);
            if (i > 0) {
                out.append(", ");
            }
            out.append(sensorTypeShortName(spec.type));
            if (spec.isVirtual) {
                out.append(" virtual");
            }
            if (spec.type == Sensor.TYPE_PRESSURE) {
                hasBarometer = true;
            }
        }
        out.append("; barometer ").append(hasBarometer ? "yes" : "no")
                .append(") — inventory + values faked");
        return out.toString();
    }

    // ------------------------------------------------------------------
    // Patch 35 (b): seeded sensor VALUES — the motion model the
    // SensorHook listener wrapper applies to SensorEvent.values in
    // flight. Seeded, NEVER fixed constants: the research (GyroEmu /
    // XDA Frida fixed triples like accel [0, 9.8, 0]) is explicit
    // that a fixed triple shared by every user is a SHARED
    // fingerprint — more linkable, not less. So every value below
    // is derived at call time from a seed that mixes the virtual
    // user id, the profile model and the sensor type
    // (sensorSeed), plus wall-clock time for slow drift and noise.
    // Two users therefore get different static offsets, different
    // drift phases and different noise; the same user gets the
    // SAME static offsets on every call (stable per user — a real
    // phone's resting tilt does not jump between reads) while the
    // noise varies with time. No literal constant array is
    // returned anywhere: every array is computed element by
    // element below (grep for it — a "[0, 9.8, 0]"-style literal
    // must never appear in this file).
    //
    // Model (a resting phone — the only state this patch models):
    // - Accelerometer: a per-user resting tilt (ax0/ay0 within
    //   +-0.35 m/s^2 of flat) + slow sinusoidal drift + Gaussian
    //   noise (sigma 0.02); az is solved so |a| stays ~9.80665.
    // - Gravity: the SAME tilt as the accelerometer (same seed),
    //   magnitude exactly g — so gravity + linear acceleration
    //   agree with the accelerometer instead of contradicting it.
    // - Linear acceleration: the residual — near zero, noise only.
    // - Rotation vector / game RV / geomagnetic RV: a quaternion
    //   from the same tilt (pitch/roll) plus a per-user yaw with
    //   slow drift. The three RV sensors share one orientation:
    //   an approximation (a gyro-only game RV and a mag-only
    //   geomagnetic RV would differ slightly on real hardware),
    //   labelled as such — do not present it as measured.
    // - Gyroscope: small varying values near zero (slow sines +
    //   noise, |w| well under 0.5 rad/s).
    // - Magnetometer: a per-user base vector (|B| ~30-60 uT) +
    //   slow drift + noise.
    // - Light: a per-user indoor base (60-400 lx) wandering
    //   +-25% slowly. Proximity: far (maxRange) — a discrete
    //   state, not a motion value. Pressure: a per-user base
    //   (1008-1018 hPa) + slow drift.
    // - Step counter / detector: NOT rewritten (null) — their
    //   values are cumulative counts, and inventing steps would
    //   be a lie the app can check against time; the real count
    //   passes through (NOT_DONE.md).
    // - Any type not in this model's roster: null (do not rewrite).
    // Output is quantised to the roster's claimed resolution, so a
    // value never claims finer precision than the fake sensor
    // advertises. Calibration-fingerprint synthesis (per-axis
    // gain/offset/bias matching a real device of the model) is
    // NOT done here — no open-source method exists for it
    // (research report §2.3) — and is NOT_DONE, not approximated.
    // ------------------------------------------------------------------

    /** Deterministic seed for (current user, profile model, type). */
    private static long sensorSeed(int sensorType) {
        // Patch 146 audit: salt in the seed, else every profile
        // with the same model shares sensor offsets/noise.
        long seed = ((long) sUserId * 1000003L)
                ^ ((long) effectiveModel().hashCode() * 31L)
                ^ ((long) sensorType * 9176L)
                ^ ((long) saltSuffix().hashCode() * 2654435761L)
                ^ 0x5DEECE66DL;
        return seed;
    }

    /**
     * Seeded fake values for one sensor event, or null when this
     * type must NOT be rewritten (step counter/detector, or a type
     * outside this model's roster). nowMs is elapsed-realtime
     * milliseconds (SensorHook passes SystemClock.elapsedRealtime):
     * drift and noise depend on it, static offsets do not.
     * Never returns a literal constant array.
     */
    public static float[] fakeSensorValues(int sensorType, long nowMs) {
        SensorSpec spec = sensorSpecForModel(effectiveModel(), sensorType);
        if (spec == null) {
            return null;
        }
        if (sensorType == Sensor.TYPE_STEP_COUNTER
                || sensorType == Sensor.TYPE_STEP_DETECTOR) {
            return null;
        }
        double tSec = nowMs / 1000.0;
        float[] out;
        switch (sensorType) {
            case Sensor.TYPE_ACCELEROMETER: {
                float[] tilt = accelTilt(nowMs);
                out = new float[3];
                out[0] = tilt[0];
                out[1] = tilt[1];
                out[2] = tilt[2];
                break;
            }
            case Sensor.TYPE_GRAVITY: {
                // Same tilt as the accelerometer, magnitude exactly g.
                float[] tilt = accelTilt(nowMs);
                double mag = Math.sqrt(tilt[0] * tilt[0]
                        + tilt[1] * tilt[1] + tilt[2] * tilt[2]);
                double scale = 9.80665 / (mag > 0.0 ? mag : 9.80665);
                out = new float[3];
                out[0] = (float) (tilt[0] * scale);
                out[1] = (float) (tilt[1] * scale);
                out[2] = (float) (tilt[2] * scale);
                break;
            }
            case Sensor.TYPE_LINEAR_ACCELERATION: {
                // Residual after gravity is removed: near zero.
                Random noise = new Random(sensorSeed(sensorType)
                        ^ (nowMs / 200L));
                out = new float[3];
                out[0] = (float) noise.nextGaussian() * 0.02f;
                out[1] = (float) noise.nextGaussian() * 0.02f;
                out[2] = (float) noise.nextGaussian() * 0.02f;
                break;
            }
            case Sensor.TYPE_GYROSCOPE: {
                long seed = sensorSeed(sensorType);
                Random stat = new Random(seed);
                float freq = 0.1f + stat.nextFloat() * 0.25f;
                float phase = stat.nextFloat() * 6.2831855f;
                float amp = 0.02f + stat.nextFloat() * 0.03f;
                Random noise = new Random(seed ^ (nowMs / 200L));
                out = new float[3];
                out[0] = amp * (float) Math.sin(tSec * freq * 6.2831855
                        + phase) + (float) noise.nextGaussian() * 0.005f;
                out[1] = amp * (float) Math.sin(tSec * freq * 6.2831855
                        + phase * 1.7) + (float) noise.nextGaussian()
                        * 0.005f;
                out[2] = amp * (float) Math.sin(tSec * freq * 6.2831855
                        + phase * 2.3) + (float) noise.nextGaussian()
                        * 0.005f;
                break;
            }
            case Sensor.TYPE_MAGNETIC_FIELD: {
                long seed = sensorSeed(sensorType);
                Random stat = new Random(seed);
                float bx0 = (stat.nextFloat() * 2.0f - 1.0f) * 30.0f;
                float by0 = (stat.nextFloat() * 2.0f - 1.0f) * 30.0f;
                float bz0 = 20.0f + stat.nextFloat() * 20.0f;
                float freq = 0.03f + stat.nextFloat() * 0.05f;
                float phase = stat.nextFloat() * 6.2831855f;
                Random noise = new Random(seed ^ (nowMs / 200L));
                out = new float[3];
                out[0] = bx0 + 0.8f * (float) Math.sin(tSec * freq
                        * 6.2831855 + phase)
                        + (float) noise.nextGaussian() * 0.3f;
                out[1] = by0 + 0.8f * (float) Math.sin(tSec * freq
                        * 6.2831855 + phase * 1.7)
                        + (float) noise.nextGaussian() * 0.3f;
                out[2] = bz0 + 0.8f * (float) Math.sin(tSec * freq
                        * 6.2831855 + phase * 2.3)
                        + (float) noise.nextGaussian() * 0.3f;
                break;
            }
            case Sensor.TYPE_ROTATION_VECTOR:
            case Sensor.TYPE_GAME_ROTATION_VECTOR:
            case Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR: {
                // One shared orientation from the accelerometer tilt
                // (pitch/roll) + a per-user yaw with slow drift.
                float[] tilt = accelTilt(nowMs);
                double roll = Math.atan2(tilt[1], tilt[2]);
                double pitch = Math.atan2(-tilt[0],
                        Math.sqrt(tilt[1] * tilt[1] + tilt[2] * tilt[2]));
                long seed = sensorSeed(sensorType);
                Random stat = new Random(seed);
                double yaw0 = stat.nextDouble() * 6.2831855;
                double yawDrift = 0.02 * Math.sin(tSec * 0.05
                        * 6.2831855 + stat.nextFloat() * 6.2831855);
                double yaw = yaw0 + yawDrift;
                double cy = Math.cos(yaw / 2.0);
                double sy = Math.sin(yaw / 2.0);
                double cp = Math.cos(pitch / 2.0);
                double sp = Math.sin(pitch / 2.0);
                double cr = Math.cos(roll / 2.0);
                double sr = Math.sin(roll / 2.0);
                out = new float[4];
                out[0] = (float) (sr * cp * cy - cr * sp * sy);
                out[1] = (float) (cr * sp * cy + sr * cp * sy);
                out[2] = (float) (cr * cp * sy - sr * sp * cy);
                out[3] = (float) (cr * cp * cy + sr * sp * sy);
                break;
            }
            case Sensor.TYPE_LIGHT: {
                long seed = sensorSeed(sensorType);
                Random stat = new Random(seed);
                float base = 60.0f + stat.nextFloat() * 340.0f;
                float freq = 0.02f + stat.nextFloat() * 0.05f;
                float phase = stat.nextFloat() * 6.2831855f;
                Random noise = new Random(seed ^ (nowMs / 200L));
                float value = base * (1.0f + 0.25f * (float) Math.sin(
                        tSec * freq * 6.2831855 + phase))
                        + (float) noise.nextGaussian() * 2.0f;
                if (value < 1.0f) {
                    value = 1.0f;
                }
                out = new float[1];
                out[0] = value;
                break;
            }
            case Sensor.TYPE_PROXIMITY: {
                // Discrete state (far), not a motion value: the
                // roster's maxRange. A resting phone is "far".
                out = new float[1];
                out[0] = spec.maxRange;
                break;
            }
            case Sensor.TYPE_PRESSURE: {
                long seed = sensorSeed(sensorType);
                Random stat = new Random(seed);
                float base = 1008.0f + stat.nextFloat() * 10.0f;
                float phase = stat.nextFloat() * 6.2831855f;
                Random noise = new Random(seed ^ (nowMs / 200L));
                out = new float[1];
                out[0] = base + 0.5f * (float) Math.sin(tSec * 0.01
                        * 6.2831855 + phase)
                        + (float) noise.nextGaussian() * 0.05f;
                break;
            }
            default:
                return null;
        }
        // Quantise to the roster's claimed resolution, so a value
        // never claims finer precision than the fake sensor
        // advertises. (Resolution is always > 0 in the table.)
        if (spec.resolution > 0.0f) {
            for (int i = 0; i < out.length; i++) {
                out[i] = Math.round(out[i] / spec.resolution)
                        * spec.resolution;
            }
        }
        return out;
    }

    /**
     * The accelerometer's resting tilt vector (ax, ay, az) for this
     * user at this moment: per-user static offsets (stable across
     * calls — same Random(seed) sequence every time) + slow drift
     * + noise, with |a| ~ 9.80665. Shared by the accelerometer,
     * gravity and rotation-vector paths so the fused sensors agree
     * with each other instead of contradicting each other.
     */
    private static float[] accelTilt(long nowMs) {
        long seed = sensorSeed(Sensor.TYPE_ACCELEROMETER);
        Random stat = new Random(seed);
        float ax0 = (stat.nextFloat() * 2.0f - 1.0f) * 0.35f;
        float ay0 = (stat.nextFloat() * 2.0f - 1.0f) * 0.35f;
        float driftFreq = 0.05f + stat.nextFloat() * 0.15f;
        float phase = stat.nextFloat() * 6.2831855f;
        double tSec = nowMs / 1000.0;
        Random noise = new Random(seed ^ (nowMs / 200L));
        float ax = ax0 + 0.06f * (float) Math.sin(tSec * driftFreq
                * 6.2831855 + phase)
                + (float) noise.nextGaussian() * 0.02f;
        float ay = ay0 + 0.06f * (float) Math.sin(tSec * driftFreq
                * 6.2831855 + phase * 1.7)
                + (float) noise.nextGaussian() * 0.02f;
        double g = 9.80665;
        double az2 = g * g - ax * ax - ay * ay;
        float az = (float) Math.sqrt(az2 > 0.0 ? az2 : 0.0)
                + (float) noise.nextGaussian() * 0.02f;
        float[] out = new float[3];
        out[0] = ax;
        out[1] = ay;
        out[2] = az;
        return out;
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
    // ------------------------------------------------------------------
    // Patch 110: safe fingerprint consistency tables + getters.
    //
    // One row per DEVICE_TABLE model, keyed by model name (column 0).
    // Values labelled VERIFIED are published panel/camera specs;
    // density buckets, bootloader strings and security-patch dates
    // are PLAUSIBLE constants (not read from a real device of the
    // model) — a wrong constant is itself a tell, so they are kept
    // internally consistent with the build id / incremental the
    // clone already reports instead of inventing a second story.
    // Unknown (hand-typed) model: every getter below returns its
    // fail-open value (null / 0) and callers pass the real value
    // through — inventing data for an unknown model would be a
    // third-model mismatch, worse than the honest pass-through.
    // ------------------------------------------------------------------

    // Screen table columns: 0 model, 1 panel width px, 2 panel
    // height px, 3 densityDpi bucket. Panel sizes VERIFIED
    // (A54/S23 1080x2340, Pixel 7a/Redmi Note 12 1080x2400,
    // Y17s 720x1612, OnePlus 11R 1240x2772); density buckets
    // PLAUSIBLE (the standard bucket nearest the panel ppi).
    private static final String[][] SCREEN_TABLE_P110 = {
        {"SM-A546B", "1080", "2340", "420"},
        {"Pixel 7a", "1080", "2400", "420"},
        {"Redmi Note 12", "1080", "2400", "440"},
        {"SM-S911B", "1080", "2340", "420"},
        {"V2310", "720", "1612", "320"},
        {"CPH2487", "1240", "2772", "480"}
    };

    private static String[] screenRowP110() {
        String model = effectiveModel();
        if (model == null) {
            return null;
        }
        String trimmed = model.trim();
        for (int i = 0; i < SCREEN_TABLE_P110.length; i++) {
            if (trimmed.equals(SCREEN_TABLE_P110[i][0])) {
                return SCREEN_TABLE_P110[i];
            }
        }
        return null;
    }

    /**
     * Patch 110 item 1: the screen a clone reports, model-corrected.
     * Rule: no preset set (System default) -> nulls, the real screen
     * stands (the user's opt-out is preserved). A preset set AND the
     * effective model has a panel row -> the MODEL panel values win
     * over the preset, so a 1440x3200 preset can never contradict a
     * Pixel 7a (1080x2400) identity. A preset set with an unknown
     * model -> the preset fields as stored (previous behaviour).
     * Every read path (IDisplayManagerProxy, Resources, Display,
     * Configuration, WindowMetrics) must use these three getters,
     * never the raw getScreen* holders, so all paths agree.
     */
    public static Integer effectiveScreenWidth() {
        if (sScreenWidth == null && sScreenHeight == null
                && sScreenDensityDpi == null) {
            return null;
        }
        String[] row = screenRowP110();
        if (row != null) {
            return Integer.valueOf(row[1]);
        }
        return sScreenWidth;
    }

    public static Integer effectiveScreenHeight() {
        if (sScreenWidth == null && sScreenHeight == null
                && sScreenDensityDpi == null) {
            return null;
        }
        String[] row = screenRowP110();
        if (row != null) {
            return Integer.valueOf(row[2]);
        }
        return sScreenHeight;
    }

    public static Integer effectiveScreenDensityDpi() {
        if (sScreenWidth == null && sScreenHeight == null
                && sScreenDensityDpi == null) {
            return null;
        }
        String[] row = screenRowP110();
        if (row != null) {
            return Integer.valueOf(row[3]);
        }
        return sScreenDensityDpi;
    }

    // Build-extra table columns: 0 model, 1 BOOTLOADER,
    // 2 SECURITY_PATCH (yyyy-MM-dd). PLAUSIBLE constants kept
    // consistent with the DEVICE_TABLE build id/incremental
    // (Samsung bootloader == incremental; Xiaomi/vivo/OnePlus
    // report "unknown" on retail builds; Pixel carries the
    // lynx-<ver>-<build> shape). Not verified on real devices.
    private static final String[][] BUILD_EXTRA_TABLE_P110 = {
        {"SM-A546B", "A546BXXU8DXA1", "2024-01-01"},
        {"Pixel 7a", "lynx-14.5-11246673", "2023-09-05"},
        {"Redmi Note 12", "unknown", "2023-01-01"},
        {"SM-S911B", "S911BXXU3BWKC", "2023-11-01"},
        {"V2310", "unknown", "2023-08-01"},
        {"CPH2487", "unknown", "2023-01-05"}
    };

    private static String[] buildExtraRowP110() {
        String model = effectiveModel();
        if (model == null) {
            return null;
        }
        String trimmed = model.trim();
        for (int i = 0; i < BUILD_EXTRA_TABLE_P110.length; i++) {
            if (trimmed.equals(BUILD_EXTRA_TABLE_P110[i][0])) {
                return BUILD_EXTRA_TABLE_P110[i];
            }
        }
        return null;
    }

    /** Build.BOOTLOADER for the effective model, or null (unknown model: skip, never invent). */
    public static String effectiveBootloader() {
        String[] row = buildExtraRowP110();
        if (row == null) {
            return null;
        }
        // Patch 112: Samsung bootloader == incremental; since
        // effectiveIncremental() now follows the fingerprint
        // suffix, derive it there too instead of the raw table
        // value, or the two disagree again.
        String[] deviceRow = deviceRowForModel(effectiveModel());
        if (deviceRow != null && deviceRow.length > 7
                && row[1] != null && row[1].equals(deviceRow[7])) {
            String incremental = effectiveIncremental();
            if (incremental != null && !incremental.isEmpty()) {
                return incremental;
            }
        }
        return row[1];
    }

    /**
     * Build.VERSION.SECURITY_PATCH: table value for a known model;
     * for an unknown model, derived from the build id date token
     * (e.g. UP1A.231005.007 -> 2023-10-05) when one parses, else
     * null (field skipped, real value stands).
     */
    public static String effectiveSecurityPatch() {
        String[] row = buildExtraRowP110();
        if (row != null) {
            return row[2];
        }
        try {
            String buildId = effectiveBuildId();
            if (buildId == null) {
                return null;
            }
            String[] parts = buildId.split("\\.");
            for (int i = 0; i < parts.length; i++) {
                String token = parts[i];
                if (token.length() == 6 && isAllDigitsP110(token)) {
                    int yy = Integer.parseInt(token.substring(0, 2));
                    int mm = Integer.parseInt(token.substring(2, 4));
                    int dd = Integer.parseInt(token.substring(4, 6));
                    if (yy >= 20 && yy <= 30 && mm >= 1 && mm <= 12
                            && dd >= 1 && dd <= 28) {
                        return "20" + token.substring(0, 2) + "-"
                                + token.substring(2, 4) + "-"
                                + token.substring(4, 6);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static boolean isAllDigitsP110(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return s.length() > 0;
    }

    /** Build.VERSION.BASE_OS: empty on every retail build in the table. */
    public static String effectiveBaseOs() {
        return "";
    }

    /**
     * Build.TIME (epoch millis): derived from the security-patch
     * date at 00:00 UTC, so TIME / SECURITY_PATCH / build id can
     * never contradict each other. Null when no patch date derives
     * (field skipped).
     */
    public static Long effectiveBuildTime() {
        String patch = effectiveSecurityPatch();
        if (patch == null || patch.length() != 10) {
            return null;
        }
        try {
            int year = Integer.parseInt(patch.substring(0, 4));
            int month = Integer.parseInt(patch.substring(5, 7));
            int day = Integer.parseInt(patch.substring(8, 10));
            java.util.Calendar cal = java.util.Calendar.getInstance(
                    java.util.TimeZone.getTimeZone("UTC"));
            cal.clear();
            cal.set(year, month - 1, day, 0, 0, 0);
            return Long.valueOf(cal.getTimeInMillis());
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Build.SUPPORTED_ABIS: every table model is arm64 with 32-bit compat. */
    public static String[] effectiveSupportedAbis() {
        return new String[]{"arm64-v8a", "armeabi-v7a", "armeabi"};
    }

    public static String[] effectiveSupported32BitAbis() {
        return new String[]{"armeabi-v7a", "armeabi"};
    }

    public static String[] effectiveSupported64BitAbis() {
        return new String[]{"arm64-v8a"};
    }

    // Camera-count table: 0 model, 1 total cameras the model
    // reports via getCameraIdList (rear + front, VERIFIED spec
    // counts: A54 3+1, Pixel 7a 1+1, Redmi Note 12 3+1,
    // S23 3+1, Y17s 2+1, OnePlus 11R 3+1). The hook caps this
    // at the real camera count and only ever returns REAL ids,
    // so opening a returned id always works (see
    // CameraCharacteristicsHook Patch 110 note).
    private static final String[][] CAMERA_COUNT_TABLE_P110 = {
        {"SM-A546B", "4"},
        {"Pixel 7a", "2"},
        {"Redmi Note 12", "4"},
        {"SM-S911B", "4"},
        {"V2310", "3"},
        {"CPH2487", "4"}
    };

    /** Profile camera count, or 0 for an unknown model (pass real list through). */
    public static int effectiveCameraCount() {
        String model = effectiveModel();
        if (model == null) {
            return 0;
        }
        String trimmed = model.trim();
        for (int i = 0; i < CAMERA_COUNT_TABLE_P110.length; i++) {
            if (trimmed.equals(CAMERA_COUNT_TABLE_P110[i][0])) {
                try {
                    return Integer.parseInt(CAMERA_COUNT_TABLE_P110[i][1]);
                } catch (Throwable ignored) {
                    return 0;
                }
            }
        }
        return 0;
    }

    // System-feature table: only MODEL-DISCRIMINATING features are
    // overridden; every other feature passes through real (faking
    // the full list would need a verified per-model dump). Row =
    // model + comma-separated PRESENT features from the
    // discriminating set below; a set member not in the row is
    // reported ABSENT for that model. PLAUSIBLE from spec sheets
    // (NFC: all but Y17s and the Redmi Note 12 4G global variant;
    // IR blaster: Redmi only; barometer: Pixel 7a + S23, matching
    // the sensor roster; CDMA telephony: Pixel + S23; Camera2
    // FULL level: Pixel/S23/A54/11R, LIMITED on Redmi/Y17s;
    // fingerprint: all six).
    private static final String[] DISCRIMINATING_FEATURES_P110 = {
        "android.hardware.nfc",
        "android.hardware.nfc.hce",
        "android.hardware.consumerir",
        "android.hardware.sensor.barometer",
        "android.hardware.telephony.cdma",
        "android.hardware.camera.level.full",
        "android.hardware.fingerprint"
    };

    private static final String[][] FEATURE_TABLE_P110 = {
        {"SM-A546B", "android.hardware.nfc,android.hardware.nfc.hce,android.hardware.camera.level.full,android.hardware.fingerprint"},
        {"Pixel 7a", "android.hardware.nfc,android.hardware.nfc.hce,android.hardware.sensor.barometer,android.hardware.telephony.cdma,android.hardware.camera.level.full,android.hardware.fingerprint"},
        {"Redmi Note 12", "android.hardware.consumerir,android.hardware.fingerprint"},
        {"SM-S911B", "android.hardware.nfc,android.hardware.nfc.hce,android.hardware.sensor.barometer,android.hardware.telephony.cdma,android.hardware.camera.level.full,android.hardware.fingerprint"},
        {"V2310", "android.hardware.fingerprint"},
        {"CPH2487", "android.hardware.nfc,android.hardware.nfc.hce,android.hardware.camera.level.full,android.hardware.fingerprint"}
    };

    /**
     * Patch 110 item 4: profile answer for one system feature —
     * Boolean.TRUE/FALSE for a discriminating feature on a known
     * model, null = no opinion (caller passes the real answer
     * through). Unknown model always null.
     */
    public static Boolean systemFeatureOverride(String feature) {
        if (feature == null) {
            return null;
        }
        boolean discriminating = false;
        for (int i = 0; i < DISCRIMINATING_FEATURES_P110.length; i++) {
            if (feature.equals(DISCRIMINATING_FEATURES_P110[i])) {
                discriminating = true;
                break;
            }
        }
        if (!discriminating) {
            return null;
        }
        String model = effectiveModel();
        if (model == null) {
            return null;
        }
        String trimmed = model.trim();
        for (int i = 0; i < FEATURE_TABLE_P110.length; i++) {
            if (trimmed.equals(FEATURE_TABLE_P110[i][0])) {
                String present = "," + FEATURE_TABLE_P110[i][1] + ",";
                return Boolean.valueOf(present.contains("," + feature + ","));
            }
        }
        return null;
    }

    /** Discriminating feature names (copy) for the feature-list rebuild. */
    public static String[] discriminatingFeatures() {
        return DISCRIMINATING_FEATURES_P110.clone();
    }

    // ------------------------------------------------------------------
    // Patch 110 item 3: App Set ID / FCM token / Analytics
    // app_instance_id derivations. Same pattern as GAID (P71) and
    // FID (P72): deterministic function of the profile Android ID
    // (+ effective model, so a profile/model change re-rolls the
    // value while the same profile is stable across restarts).
    // Format-valid shapes only; no server ever issued these, so
    // they identify the persona consistently but cannot receive
    // real FCM pushes (see delivery note NOT_DONE/risk).
    // ------------------------------------------------------------------

    private static String identitySeedP110(String namespace) {
        String androidId = effectiveAndroidId();
        if (androidId == null || androidId.isEmpty()) {
            androidId = "0000000000000000";
        }
        String model = effectiveModel();
        return namespace + ":" + androidId + ":"
                + (model == null ? "" : model);
    }

    /** App Set ID: a UUID string (the real format). */
    public static String effectiveAppSetId() {
        UUID uuid = UUID.nameUUIDFromBytes((identitySeedP110("appset") + saltSuffix())
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return uuid.toString();
    }

    /** Analytics app_instance_id: 32 lowercase hex chars (the real shape). */
    public static String effectiveAnalyticsAppInstanceId() {
        String md5 = Md5Utils.md5(identitySeedP110("analytics-instance") + saltSuffix());
        if (md5 == null || md5.length() < 32) {
            return "00000000000000000000000000000000";
        }
        return md5.substring(0, 32).toLowerCase(Locale.US);
    }

    /**
     * FCM registration token shape: 22 base64url chars, ":APA91b",
     * then 134 base64url chars (total 163, inside the real
     * 152-163 range). Deterministic per profile.
     */
    public static String effectiveFcmToken() {
        String head = base64UrlP110(identitySeedP110("fcm-head"), 22);
        StringBuilder tail = new StringBuilder();
        int round = 0;
        while (tail.length() < 134) {
            tail.append(base64UrlP110(
                    identitySeedP110("fcm-tail-" + round), 64));
            round++;
        }
        return head + ":APA91b" + tail.substring(0, 134);
    }

    /** Deterministic base64url string of exactly {@code length} chars from a seed. */
    private static String base64UrlP110(String seed, int length) {
        final String alphabet =
                "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
        StringBuilder out = new StringBuilder();
        int round = 0;
        while (out.length() < length) {
            String md5 = Md5Utils.md5(seed + ":" + round + saltSuffix());
            if (md5 == null) {
                md5 = "00000000000000000000000000000000";
            }
            for (int i = 0; i + 1 < md5.length() && out.length() < length; i += 2) {
                int v = Integer.parseInt(md5.substring(i, i + 2), 16);
                out.append(alphabet.charAt(v % 64));
            }
            round++;
        }
        return out.toString();
    }

    // ------------------------------------------------------------------
    // Patch 111 item 2: Wi-Fi signal values (link speed / frequency /
    // RSSI) for WifiInfo. Deterministic per profile (same seed style
    // as Patch 110 item 3): the same profile always reports the same
    // connected-AP values, a profile/model change re-rolls them.
    // The connected frequency/RSSI are also what scan result [0]
    // reports (IWifiManagerProxy), so getConnectionInfo, transport
    // WifiInfo and the scan list can never contradict each other.
    // Values are plausible consumer-router numbers only; nothing
    // here touches routing, DNS or the real radio.
    // ------------------------------------------------------------------

    private static int wifiSignalByteP111(int index) {
        String md5 = Md5Utils.md5(identitySeedP110("wifi-signal") + saltSuffix());
        if (md5 == null || md5.length() < 8) {
            return 0;
        }
        int off = (index % 4) * 2;
        try {
            return Integer.parseInt(md5.substring(off, off + 2), 16);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /** Connected AP frequency in MHz (2.4 GHz or 5 GHz channel). */
    public static int effectiveWifiFrequencyMhz() {
        int[] channels = {2412, 2437, 2462, 5180, 5200, 5220, 5240,
                5745, 5765, 5785};
        return channels[wifiSignalByteP111(0) % channels.length];
    }

    /** Connected AP RSSI in dBm, -45..-65 (strong indoor signal). */
    public static int effectiveWifiRssiDbm() {
        return -45 - (wifiSignalByteP111(1) % 21);
    }

    /** Link speed in Mbps, plausible for the reported band. */
    public static int effectiveWifiLinkSpeedMbps() {
        if (effectiveWifiFrequencyMhz() > 3000) {
            int[] speeds = {433, 780, 866, 1200};
            return speeds[wifiSignalByteP111(2) % speeds.length];
        }
        int[] speeds = {72, 144, 150, 300};
        return speeds[wifiSignalByteP111(2) % speeds.length];
    }

    /** TX link speed: the link speed, or one step below it. */
    public static int effectiveWifiTxLinkSpeedMbps() {
        int speed = effectiveWifiLinkSpeedMbps();
        return wifiSignalByteP111(3) % 2 == 0 ? speed
                : Math.max(54, speed * 3 / 4);
    }

    /** RX link speed: the link speed itself. */
    public static int effectiveWifiRxLinkSpeedMbps() {
        return effectiveWifiLinkSpeedMbps();
    }

    // ------------------------------------------------------------------
    // Patch 111 item 3: cellular data network type for the one fake
    // SIM. 5G-capable table models report NR (20), the rest LTE
    // (13) — TelephonyManager.NETWORK_TYPE_NR / _LTE values, spelled
    // as literals so no API-level constant is needed. Every
    // telephony scalar path (ITelephonyManagerProxy) reads this one
    // getter, so data/voice/service-state can never disagree.
    // ------------------------------------------------------------------

    public static int effectiveDataNetworkType() {
        String model = effectiveModel();
        if (model != null) {
            String trimmed = model.trim();
            if ("Pixel 7a".equals(trimmed)
                    || "SM-S911B".equals(trimmed)
                    || "SM-A546B".equals(trimmed)
                    || "CPH2487".equals(trimmed)) {
                return 20; // NETWORK_TYPE_NR
            }
        }
        return 13; // NETWORK_TYPE_LTE
    }

}
