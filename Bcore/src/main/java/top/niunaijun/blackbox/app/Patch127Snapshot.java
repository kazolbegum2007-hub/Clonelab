package top.niunaijun.blackbox.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Process;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TimeZone;
import java.util.TreeMap;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.fake.hook.Patch127Marker;
import top.niunaijun.blackbox.fake.hook.Patch131Marker;

/**
 * Patch 127 early profile snapshot.
 *
 * Problem it closes: hooks install in handleBindApplication
 * BEFORE BlackBoxLoader.applyUserProfile seeds
 * VirtualUserSettings (that runs inside
 * onBeforeCreateApplication), and some framework and guest
 * reads happen even earlier. In that window the holder is
 * empty, so timezone reads fell back to the host zone (the
 * fallback marker counted past 50 in one launch), WifiInfo
 * had to be nulled, and derived values came from the empty
 * user-0 holder instead of the profile.
 *
 * Design, deliberately narrow:
 * - The HOST process writes one plain snapshot file per
 *   virtual user on launch (BlackBoxCore.startActivity, the
 *   one Bcore point every host launch passes through; the
 *   profile-save screen lives in the app tree, which this
 *   patch does not touch, and a save is always followed by
 *   that launch write before any guest starts). The values
 *   are read from the same profile prefs the loader reads.
 * - The GUEST process, in BActivityThread.initProcess (the
 *   first moment the user identity is known, before bind and
 *   before any hook installs), reads that plain file only:
 *   no WebView, no user agent, no PackageManager, no binder
 *   call inside the load. It seeds the holder and the
 *   timezone and locale snapshot, nothing else. Side effects
 *   (native MAC push, /proc and /sys redirects, location IPC
 *   seed, proxy install) stay exactly where the loader does
 *   them, at the current time.
 * - After the loader finishes and captureDefaults ran, the
 *   guest refreshes the snapshot from the authoritative
 *   holder, so a launch path that bypassed the host write
 *   still leaves a current snapshot for the next start.
 *   captureDefaults takes the timezone from the loader
 *   profile prefs, not from this snapshot, so a timezone
 *   changed to the host zone or cleared after the snapshot
 *   was written is corrected at capture and the refresh
 *   writes the corrected value (or no timezone), never the
 *   stale one back.
 * - A process re-initialised before bind (recycled for
 *   another user, or the same user after a profile change)
 *   re-seeds holder, timezone and locale from the new
 *   snapshot; a bound or loader-finished process is never
 *   overwritten mid-flight, and when that skip leaves a
 *   prior user values standing the marker says so as a
 *   fallback instead of claiming the requested user.
 * - Missing, corrupt, wrong-user, wrong-version or checksum
 *   mismatch snapshot: nothing is seeded, the current path
 *   runs unchanged, and a fallback marker names the reason.
 *   Nothing here ever throws into bind or launch.
 * - The loader still clears and re-seeds the holder from
 *   the profile store, so the snapshot can only ever affect
 *   the early window; it is never a second profile store.
 *   Proxy credentials, camera and mic media settings and the
 *   backup profileId are deliberately NOT in the snapshot.
 *
 * File: blackbox/system/profile-snapshot-<userId>.txt, a
 * plain java.util.Properties text file. The blackbox tree is
 * exempt from IOCore redirection, so the guest refresh write
 * after redirect lands in the same real file the host wrote.
 * Writes go to a temp file in the same directory and rename
 * over the target, so a reader never sees a half file; the
 * checksum catches any torn or edited content anyway.
 */
public final class Patch127Snapshot {
    private static final int VERSION = 1;
    private static final long MAX_FILE_BYTES = 65536L;
    private static final int MAX_VALUE_CHARS = 8192;
    private static final String PREFS_NAME = "virtual_profile_store";

    // Snapshot key -> profile prefs key suffix. The prefs key
    // is "user_<id>_<suffix>", exactly as VirtualProfileStore
    // writes it. String fields only; the int and boolean
    // fields are listed separately below.
    private static final String[][] STRING_FIELDS = {
            {"language", "language"},
            {"timezone", "timezone"},
            {"country", "country"},
            {"loc_lat", "loc_lat"},
            {"loc_lng", "loc_lng"},
            {"android_id", "android_id"},
            {"identity_salt", "identity_salt"},
            {"firebase_id", "firebase_id"},
            {"gaid", "gaid"},
            {"wifi_mac", "wifi_mac"},
            {"imei", "imei"},
            {"meid", "meid"},
            {"imsi", "imsi"},
            {"phone", "phone"},
            {"wifi_ssid", "wifi_ssid"},
            {"widevine_id", "widevine_id"},
            {"device_name", "device_name"},
            {"local_ip", "local_ip"},
            {"operator_name", "operator_name"},
            {"scan_ssids", "scan_ssids"},
            {"common_packages", "common_packages"},
            {"device_model", "device_model"},
            {"device_brand", "device_brand"},
            {"device_codename", "device_codename"},
            {"device_manufacturer", "device_manufacturer"},
            {"device_product", "device_product"},
            {"device_build_id", "device_build_id"},
            {"device_fingerprint", "device_fingerprint"},
            {"device_serial", "device_serial"},
            {"device_user_agent", "device_user_agent"},
            {"widevine_system_id", "widevine_system_id"},
            {"widevine_provisioning_id", "widevine_provisioning_id"},
            {"widevine_service_cert", "widevine_service_cert"},
            {"widevine_security_level", "widevine_security_level"},
    };
    private static final String[][] INT_FIELDS = {
            {"screen_w", "screen_w"},
            {"screen_h", "screen_h"},
            {"screen_dpi", "screen_dpi"},
    };

    private static volatile int sSeededUserId = -1;

    private Patch127Snapshot() {
    }

    private static File snapshotFile(int userId) {
        return new File(BEnvironment.getSystemDir(),
                "profile-snapshot-" + userId + ".txt");
    }

    // ------------------------------------------------------------------
    // Host write (launch) and guest refresh (after loader)
    // ------------------------------------------------------------------

    /**
     * Host process, on launch: rewrite this user snapshot
     * from the profile prefs before the guest process starts,
     * so a profile saved moments earlier is what the early
     * window serves. Never throws; a failure leaves the
     * previous snapshot (or none) and the guest falls back.
     */
    public static boolean writeFromHostPrefs(Context context, int userId) {
        return writeFromHostPrefs(context, userId, "host-launch");
    }

    /**
     * Patch 131: same host write with a named source. The
     * profile-save screen calls this with "profile-save" right
     * after the prefs commit, so the snapshot on disk already
     * carries the saved profile before that user clones are
     * stopped and long before the next launch write. Returns
     * true only when the snapshot file was actually written;
     * never throws.
     */
    public static boolean writeFromHostPrefs(Context context, int userId,
                                             String source) {
        String safeSource = source == null || source.trim().isEmpty()
                ? "host-launch" : source.trim();
        try {
            if (context == null || userId < 0) {
                Patch127Marker.mark("Snapshot.write.fallback", "REAL",
                        "host write no context user=" + userId);
                if ("profile-save".equals(safeSource)) {
                    Patch131Marker.mark("ProfileSave.snapshot.fallback",
                            "REAL", "no context user=" + userId);
                }
                return false;
            }
            SharedPreferences prefs = top.niunaijun.blackbox.utils.GuestSafePrefs.get(
                    context, PREFS_NAME);
            String prefix = "user_" + userId + "_";
            // Patch 146: host creates the identity salt before
            // the guest starts, so guest processes never race
            // to create different salts.
            if (prefs.getString(prefix + "identity_salt", null) == null) {
                byte[] saltBytes = new byte[32];
                new java.security.SecureRandom().nextBytes(saltBytes);
                StringBuilder saltHex = new StringBuilder(64);
                for (byte b : saltBytes) {
                    saltHex.append(String.format(
                            java.util.Locale.US, "%02x", b & 0xff));
                }
                prefs.edit().putString(prefix + "identity_salt",
                        saltHex.toString()).commit();
            }
            Map<String, String> values = new TreeMap<String, String>();
            for (String[] field : STRING_FIELDS) {
                String value = prefs.getString(prefix + field[1], null);
                if (value != null && !value.trim().isEmpty()) {
                    values.put(field[0], value);
                }
            }
            for (String[] field : INT_FIELDS) {
                int value = prefs.getInt(prefix + field[1], -1);
                if (value > 0) {
                    values.put(field[0], String.valueOf(value));
                }
            }
            values.put("configured", String.valueOf(
                    prefs.getBoolean(prefix + "configured", false)));
            boolean ok = writeSnapshot(userId, values, safeSource);
            Patch127Marker.mark(
                    ok ? "Snapshot.write.served" : "Snapshot.write.fallback",
                    ok ? "PROFILE" : "REAL",
                    safeSource + " user=" + userId
                            + " tz=" + values.get("timezone")
                            + " fields=" + values.size());
            if ("profile-save".equals(safeSource)) {
                Patch131Marker.mark(
                        ok ? "ProfileSave.snapshot.served"
                                : "ProfileSave.snapshot.fallback",
                        ok ? "PROFILE" : "REAL",
                        "user=" + userId
                                + " tz=" + values.get("timezone")
                                + " fields=" + values.size());
            }
            return ok;
        } catch (Throwable e) {
            Patch127Marker.mark("Snapshot.write.fallback", "REAL",
                    safeSource + " " + e.getClass().getSimpleName());
            if ("profile-save".equals(safeSource)) {
                Patch131Marker.mark("ProfileSave.snapshot.fallback",
                        "REAL", "user=" + userId + " "
                                + e.getClass().getSimpleName());
            }
            return false;
        }
    }

    /**
     * Patch 131: delete this user early snapshot (and any
     * orphan temp file from an interrupted write of it).
     * Called from BUserManagerService.deleteUser, the single
     * user-deletion point: the snapshot lives in the system
     * dir, not the user dir, so deleting the user dirs alone
     * left it behind and a reused user id would preload the
     * deleted user profile. Only this user files are touched
     * (exact name, plus the writer temp shape
     * "<name>.<pid>.tmp"); a missing file is already the
     * wanted state and counts as served. Never throws;
     * returns false only when a file that exists could not
     * be deleted, so the caller marker can say so instead of
     * claiming a clean delete.
     */
    public static boolean deleteSnapshot(int userId) {
        try {
            if (userId < 0) {
                Patch131Marker.mark("SnapshotDelete.fallback", "REAL",
                        "bad user id=" + userId);
                return false;
            }
            if (BlackBoxCore.getContext() == null) {
                // BEnvironment static init needs the host
                // context; without it, do not touch the class
                // at all (same guard as preloadGuest).
                Patch131Marker.mark("SnapshotDelete.fallback", "REAL",
                        "no host context user=" + userId);
                return false;
            }
            File target = snapshotFile(userId);
            boolean existed = target.exists();
            boolean ok = !existed || target.delete();
            int tmpDeleted = 0;
            File dir = target.getParentFile();
            File[] siblings = dir == null ? null : dir.listFiles();
            if (siblings != null) {
                String tmpPrefix = target.getName() + ".";
                for (File sibling : siblings) {
                    String name = sibling.getName();
                    if (name.startsWith(tmpPrefix)
                            && name.endsWith(".tmp")
                            && sibling.isFile()
                            && sibling.delete()) {
                        tmpDeleted++;
                    }
                }
            }
            Patch131Marker.mark(
                    ok ? "SnapshotDelete.served"
                            : "SnapshotDelete.fallback",
                    ok ? "BY_DESIGN" : "ERROR",
                    "user=" + userId + " existed=" + existed
                            + " tmpDeleted=" + tmpDeleted);
            return ok;
        } catch (Throwable e) {
            Patch131Marker.mark("SnapshotDelete.fallback", "ERROR",
                    "user=" + userId + " "
                            + e.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * Guest process, after applyUserProfile finished and
     * captureDefaults ran: refresh the snapshot from the
     * authoritative holder (stored values only, never the
     * derived effective values, plus the captured timezone).
     * Refuses to write from a half-seeded holder.
     */
    public static void refreshFromHolder(int userId) {
        try {
            if (userId < 0 || !VirtualUserSettings.isProfileLoaded()) {
                Patch127Marker.mark("Snapshot.write.fallback", "REAL",
                        "guest refresh profile not loaded user=" + userId);
                return;
            }
            Map<String, String> values = new TreeMap<String, String>();
            put(values, "language", VirtualUserSettings.getLocaleTag());
            put(values, "timezone", Patch126Profile.timezoneId());
            put(values, "country", VirtualUserSettings.getCountryCode());
            putDouble(values, "loc_lat",
                    VirtualUserSettings.getLocationLatitude());
            putDouble(values, "loc_lng",
                    VirtualUserSettings.getLocationLongitude());
            put(values, "android_id", VirtualUserSettings.getAndroidId());
            put(values, "identity_salt",
                    VirtualUserSettings.getIdentitySalt());
            put(values, "firebase_id", VirtualUserSettings.getFirebaseId());
            put(values, "gaid", VirtualUserSettings.getGaid());
            put(values, "wifi_mac", VirtualUserSettings.getMacAddress());
            put(values, "imei", VirtualUserSettings.getImei());
            put(values, "meid", VirtualUserSettings.getMeid());
            put(values, "imsi", VirtualUserSettings.getImsi());
            put(values, "phone", VirtualUserSettings.getPhoneNumber());
            put(values, "wifi_ssid", VirtualUserSettings.getSsid());
            put(values, "widevine_id", VirtualUserSettings.getWidevineId());
            put(values, "device_name", VirtualUserSettings.getDeviceName());
            put(values, "local_ip", VirtualUserSettings.getLocalIp());
            putInt(values, "screen_w", VirtualUserSettings.getScreenWidth());
            putInt(values, "screen_h", VirtualUserSettings.getScreenHeight());
            putInt(values, "screen_dpi",
                    VirtualUserSettings.getScreenDensityDpi());
            put(values, "operator_name",
                    VirtualUserSettings.getOperatorName());
            putList(values, "scan_ssids",
                    VirtualUserSettings.getScanSsids());
            putList(values, "common_packages",
                    VirtualUserSettings.getCommonPackages());
            put(values, "device_model", VirtualUserSettings.getModel());
            put(values, "device_brand", VirtualUserSettings.getBrand());
            put(values, "device_codename", VirtualUserSettings.getDevice());
            put(values, "device_manufacturer",
                    VirtualUserSettings.getManufacturer());
            put(values, "device_product",
                    VirtualUserSettings.getProductName());
            put(values, "device_build_id", VirtualUserSettings.getBuildId());
            put(values, "device_fingerprint",
                    VirtualUserSettings.getFingerprint());
            put(values, "device_serial", VirtualUserSettings.getSerial());
            put(values, "device_user_agent",
                    VirtualUserSettings.getUserAgent());
            put(values, "widevine_system_id",
                    VirtualUserSettings.getSystemId());
            put(values, "widevine_provisioning_id",
                    VirtualUserSettings.getProvisioningId());
            put(values, "widevine_service_cert",
                    VirtualUserSettings.getServiceCertificate());
            put(values, "widevine_security_level",
                    VirtualUserSettings.getSecurityLevel());
            values.put("configured",
                    String.valueOf(VirtualUserSettings.hasProfile()));
            boolean ok = writeSnapshot(userId, values, "guest-refresh");
            Patch127Marker.mark(
                    ok ? "Snapshot.write.served" : "Snapshot.write.fallback",
                    ok ? "PROFILE" : "REAL",
                    "guest-refresh user=" + userId
                            + " tz=" + values.get("timezone")
                            + " fields=" + values.size());
        } catch (Throwable e) {
            Patch127Marker.mark("Snapshot.write.fallback", "REAL",
                    "guest-refresh " + e.getClass().getSimpleName());
        }
    }

    private static void put(Map<String, String> values, String key,
                            String value) {
        if (value != null && !value.trim().isEmpty()) {
            values.put(key, value);
        }
    }

    private static void putInt(Map<String, String> values, String key,
                               Integer value) {
        if (value != null && value.intValue() > 0) {
            values.put(key, String.valueOf(value.intValue()));
        }
    }

    private static void putDouble(Map<String, String> values, String key,
                                  Double value) {
        if (value != null && !value.isNaN() && !value.isInfinite()) {
            values.put(key, String.valueOf(value.doubleValue()));
        }
    }

    private static void putList(Map<String, String> values, String key,
                                List<String> list) {
        if (list == null || list.isEmpty()) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (String item : list) {
            if (item == null || item.trim().isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(item.trim());
        }
        if (sb.length() > 0) {
            values.put(key, sb.toString());
        }
    }

    private static boolean writeSnapshot(int userId,
                                         Map<String, String> values,
                                         String source) {
        File tmp = null;
        try {
            if (BlackBoxCore.getContext() == null) {
                return false;
            }
            Map<String, String> all = new TreeMap<String, String>(values);
            all.put("version", String.valueOf(VERSION));
            all.put("user_id", String.valueOf(userId));
            all.put("source", source);
            all.put("written_at",
                    String.valueOf(System.currentTimeMillis()));
            all.put("checksum", checksum(all));
            Properties props = new Properties();
            for (Map.Entry<String, String> entry : all.entrySet()) {
                props.setProperty(entry.getKey(), entry.getValue());
            }
            File target = snapshotFile(userId);
            File dir = target.getParentFile();
            if (dir != null && !dir.exists()) {
                dir.mkdirs();
            }
            tmp = new File(dir, target.getName() + "."
                    + Process.myPid() + ".tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            try {
                props.store(out, "CloneLab Patch127 profile snapshot");
                out.flush();
            } finally {
                out.close();
            }
            if (tmp.renameTo(target)) {
                return true;
            }
            // Rename over an existing file can fail on some
            // filesystems; one delete and retry, still atomic
            // enough with the checksum as the guard.
            if (target.exists()) {
                target.delete();
            }
            return tmp.renameTo(target);
        } catch (Throwable ignored) {
            try {
                if (tmp != null && tmp.exists()) {
                    tmp.delete();
                }
            } catch (Throwable ignoredAgain) {
            }
            return false;
        }
    }

    private static String checksum(Map<String, String> values)
            throws Exception {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry
                : new TreeMap<String, String>(values).entrySet()) {
            if ("checksum".equals(entry.getKey())) {
                continue;
            }
            sb.append(entry.getKey()).append('=')
                    .append(entry.getValue()).append('\n');
        }
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(
                sb.toString().getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder();
        for (byte b : digest) {
            hex.append(String.format("%02x", b & 0xff));
        }
        return hex.toString();
    }

    // ------------------------------------------------------------------
    // Guest preload (initProcess, before bind and hooks)
    // ------------------------------------------------------------------

    /**
     * Seed the holder from the snapshot for this user.
     * Plain file read only. Any mismatch or corruption seeds
     * nothing and returns false; the current path then runs
     * exactly as before. Never throws.
     */
    public static boolean preloadGuest(int userId, boolean alreadyBound) {
        try {
            if (userId < 0) {
                fallback("bad user id");
                return false;
            }
            int priorSeedUserId = sSeededUserId;
            if (alreadyBound || VirtualUserSettings.isProfileLoaded()) {
                // A running clone keeps its live holder; the
                // snapshot must never overwrite it mid-flight.
                // Audit fix: when the live holder belongs to a
                // prior user (recycled bound process), that is
                // not a clean skip: the prior user holder,
                // timezone and locale remain standing, and the
                // marker must say so instead of BY_DESIGN.
                int holderUserId =
                        VirtualUserSettings.getCurrentUserId();
                if (holderUserId != userId
                        || (priorSeedUserId >= 0
                                && priorSeedUserId != userId)) {
                    Patch127Marker.mark("Snapshot.preload.fallback",
                            "REAL",
                            "recycled bound process requested user="
                                    + userId + " holderUser="
                                    + holderUserId
                                    + " priorSeedUser="
                                    + priorSeedUserId
                                    + " prior holder tz locale retained");
                } else {
                    Patch127Marker.mark("Snapshot.preload.skipped",
                            "BY_DESIGN",
                            "already bound or loaded user=" + userId);
                }
                return false;
            }
            // Not bound and the loader has not finished: a
            // prior seed (another user, or this user before a
            // profile change) is re-seeded below, holder and
            // timezone and locale together, never left as the
            // prior values under a new user marker.
            if (BlackBoxCore.getContext() == null) {
                // BEnvironment static init needs the host
                // context; without it, do not touch the class
                // at all (a failed class init would poison it
                // for the whole process).
                fallback("no host context");
                return false;
            }
            File file = snapshotFile(userId);
            if (!file.isFile()) {
                fallback("missing user=" + userId);
                return false;
            }
            if (file.length() <= 0 || file.length() > MAX_FILE_BYTES) {
                fallback("bad size user=" + userId);
                return false;
            }
            Properties props = new Properties();
            InputStream in = new FileInputStream(file);
            try {
                props.load(in);
            } finally {
                in.close();
            }
            Map<String, String> values =
                    new HashMap<String, String>();
            Set<String> allowed = allowedKeys();
            for (String key : props.stringPropertyNames()) {
                if (!allowed.contains(key)) {
                    fallback("unknown key " + key);
                    return false;
                }
                String value = props.getProperty(key);
                if (value == null || value.length() > MAX_VALUE_CHARS) {
                    fallback("bad value " + key);
                    return false;
                }
                values.put(key, value);
            }
            if (!String.valueOf(VERSION).equals(values.get("version"))) {
                fallback("version mismatch user=" + userId);
                return false;
            }
            if (!String.valueOf(userId).equals(values.get("user_id"))) {
                fallback("user mismatch user=" + userId);
                return false;
            }
            // Patch164 step6: stale snapshot (previous
            // profile generation) must not seed early.
            try {
                long writtenAt = Long.parseLong(
                        values.get("written_at"));
                long age = System.currentTimeMillis() - writtenAt;
                if (age > 7L * 24 * 3600 * 1000
                        || age < -24L * 3600 * 1000) {
                    fallback("stale snapshot user=" + userId);
                    return false;
                }
            } catch (Throwable e) {
                fallback("written_at bad user=" + userId);
                return false;
            }
            String storedChecksum = values.get("checksum");
            if (storedChecksum == null
                    || !storedChecksum.equals(checksum(values))) {
                fallback("checksum mismatch user=" + userId);
                return false;
            }
            // Validate the typed fields before seeding
            // anything. The checksum already proved the file
            // is the one the writer wrote, so a field this
            // device cannot use (a timezone name its tzdb
            // predates, for example) drops only that field
            // instead of rejecting the whole snapshot.
            Integer screenW = parsePositiveInt(values.get("screen_w"));
            Integer screenH = parsePositiveInt(values.get("screen_h"));
            Integer screenDpi = parsePositiveInt(values.get("screen_dpi"));
            Double lat = parseFiniteDouble(values.get("loc_lat"));
            Double lng = parseFiniteDouble(values.get("loc_lng"));
            if (lat == null || lng == null) {
                lat = null;
                lng = null;
            }
            String timezone = blankToNull(values.get("timezone"));
            if (timezone != null && !isKnownTimezone(timezone)) {
                Patch127Marker.mark("Snapshot.preload.fallback",
                        "REAL", "unknown timezone dropped " + timezone);
                timezone = null;
            }
            String language = blankToNull(values.get("language"));
            if (language != null && !isLanguageTagShape(language)) {
                Patch127Marker.mark("Snapshot.preload.fallback",
                        "REAL", "bad language dropped");
                language = null;
            }
            String country = blankToNull(values.get("country"));
            if (country != null && country.length() != 2) {
                country = null;
            }

            // Timezone and locale snapshot first, before the
            // holder seed and long before the loader, so the
            // first timezone or locale read in bind already
            // answers the profile value.
            String seedZone = timezone;
            if (seedZone == null && country != null) {
                seedZone = VirtualUserSettings.timezoneForCountry(country);
            }
            boolean tzLocaleVerified = Patch126Profile.seedSnapshot(
                    seedZone, language, country);

            VirtualUserSettings.clear();
            VirtualUserSettings.setCurrentUserId(userId);
            VirtualUserSettings.setHasProfile(
                    "true".equals(values.get("configured")));
            VirtualUserSettings.setLocaleTag(language);
            VirtualUserSettings.setCountryCode(country);
            VirtualUserSettings.setLocationLatitude(lat);
            VirtualUserSettings.setLocationLongitude(lng);
            VirtualUserSettings.setIdentitySalt(
                    blankToNull(values.get("identity_salt")));
            VirtualUserSettings.setAndroidId(
                    blankToNull(values.get("android_id")));
            VirtualUserSettings.setFirebaseId(
                    blankToNull(values.get("firebase_id")));
            VirtualUserSettings.setGaid(blankToNull(values.get("gaid")));
            VirtualUserSettings.setMacAddress(
                    blankToNull(values.get("wifi_mac")));
            VirtualUserSettings.setImei(blankToNull(values.get("imei")));
            VirtualUserSettings.setMeid(blankToNull(values.get("meid")));
            VirtualUserSettings.setImsi(blankToNull(values.get("imsi")));
            VirtualUserSettings.setPhoneNumber(
                    blankToNull(values.get("phone")));
            VirtualUserSettings.setSsid(
                    blankToNull(values.get("wifi_ssid")));
            VirtualUserSettings.setWidevineId(
                    blankToNull(values.get("widevine_id")));
            VirtualUserSettings.setDeviceName(
                    blankToNull(values.get("device_name")));
            VirtualUserSettings.setLocalIp(
                    blankToNull(values.get("local_ip")));
            VirtualUserSettings.setScreenWidth(screenW);
            VirtualUserSettings.setScreenHeight(screenH);
            VirtualUserSettings.setScreenDensityDpi(screenDpi);
            VirtualUserSettings.setOperatorName(
                    blankToNull(values.get("operator_name")));
            VirtualUserSettings.setScanSsids(
                    parseList(values.get("scan_ssids")));
            VirtualUserSettings.setCommonPackages(
                    parseList(values.get("common_packages")));
            VirtualUserSettings.setModel(
                    blankToNull(values.get("device_model")));
            VirtualUserSettings.setBrand(
                    blankToNull(values.get("device_brand")));
            VirtualUserSettings.setDevice(
                    blankToNull(values.get("device_codename")));
            VirtualUserSettings.setManufacturer(
                    blankToNull(values.get("device_manufacturer")));
            VirtualUserSettings.setProductName(
                    blankToNull(values.get("device_product")));
            VirtualUserSettings.setBuildId(
                    blankToNull(values.get("device_build_id")));
            VirtualUserSettings.setFingerprint(
                    blankToNull(values.get("device_fingerprint")));
            VirtualUserSettings.setSerial(
                    blankToNull(values.get("device_serial")));
            VirtualUserSettings.setUserAgent(
                    blankToNull(values.get("device_user_agent")));
            VirtualUserSettings.setSystemId(
                    blankToNull(values.get("widevine_system_id")));
            VirtualUserSettings.setProvisioningId(
                    blankToNull(values.get("widevine_provisioning_id")));
            VirtualUserSettings.setServiceCertificate(
                    blankToNull(values.get("widevine_service_cert")));
            VirtualUserSettings.setSecurityLevel(
                    blankToNull(values.get("widevine_security_level")));
            // Publish last: hooks that see the flag see the
            // fully seeded holder.
            VirtualUserSettings.setSnapshotSeeded(true);
            sSeededUserId = userId;
            String detail = "user=" + userId + " tz=" + seedZone
                    + " locale=" + language
                    + " country=" + country
                    + " source=" + values.get("source")
                    + " reseeded=" + (priorSeedUserId >= 0)
                    + " priorSeedUser=" + priorSeedUserId
                    + " tzLocaleVerified=" + tzLocaleVerified;
            if (tzLocaleVerified) {
                Patch127Marker.mark("Snapshot.preload.served",
                        "PROFILE", detail);
            } else {
                // Holder seeded, but the timezone or locale
                // channel did not read back as requested:
                // never claim a clean profile seed.
                Patch127Marker.mark("Snapshot.preload.fallback",
                        "REAL", "holder seeded tz locale unverified "
                                + detail);
            }
            return true;
        } catch (Throwable e) {
            fallback("exception " + e.getClass().getSimpleName());
            return false;
        }
    }

    private static void fallback(String reason) {
        // A failed re-seed leaves the prior seed standing;
        // name it so the marker never reads as a clean
        // no-seed fallback for the requested user.
        if (sSeededUserId >= 0) {
            reason = reason + " priorSeedUser=" + sSeededUserId
                    + " retained";
        }
        Patch127Marker.mark("Snapshot.preload.fallback", "REAL", reason);
    }

    private static Set<String> allowedKeys() {
        Set<String> allowed = new HashSet<String>();
        for (String[] field : STRING_FIELDS) {
            allowed.add(field[0]);
        }
        for (String[] field : INT_FIELDS) {
            allowed.add(field[0]);
        }
        allowed.add("configured");
        allowed.add("version");
        allowed.add("user_id");
        allowed.add("source");
        allowed.add("written_at");
        allowed.add("checksum");
        return allowed;
    }

    private static String blankToNull(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        return value;
    }

    private static Integer parsePositiveInt(String value) {
        if (value == null) {
            return null;
        }
        try {
            int parsed = Integer.parseInt(value.trim());
            return parsed > 0 ? Integer.valueOf(parsed) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Double parseFiniteDouble(String value) {
        if (value == null) {
            return null;
        }
        try {
            double parsed = Double.parseDouble(value.trim());
            if (Double.isNaN(parsed) || Double.isInfinite(parsed)) {
                return null;
            }
            return Double.valueOf(parsed);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isKnownTimezone(String zone) {
        try {
            return Arrays.asList(TimeZone.getAvailableIDs()).contains(zone);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isLanguageTagShape(String tag) {
        // Same loose shape the profile screen stores, e.g.
        // en, en-US, bn-BD, zh-Hans-CN. Anything else is a
        // corrupt snapshot, not a locale to seed.
        if (tag.length() < 2 || tag.length() > 35) {
            return false;
        }
        String[] parts = tag.split("-");
        if (parts.length == 0 || parts[0].length() < 2
                || parts[0].length() > 3) {
            return false;
        }
        for (String part : parts) {
            if (part.isEmpty() || part.length() > 8) {
                return false;
            }
            for (int i = 0; i < part.length(); i++) {
                char c = part.charAt(i);
                boolean ok = (c >= 'a' && c <= 'z')
                        || (c >= 'A' && c <= 'Z')
                        || (c >= '0' && c <= '9');
                if (!ok) {
                    return false;
                }
            }
        }
        return true;
    }

    private static List<String> parseList(String raw) {
        List<String> out = new ArrayList<String>();
        if (raw == null || raw.trim().isEmpty()) {
            return out;
        }
        for (String part : raw.split(",")) {
            String item = part.trim();
            if (!item.isEmpty() && !out.contains(item)) {
                out.add(item);
            }
        }
        return out;
    }
}
