package top.niunaijun.blackbox.app;

import android.accounts.Account;
import android.content.pm.PackageInfo;
import android.hardware.Sensor;
import android.os.Build;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.core.system.accounts.BAccountManagerService;
import top.niunaijun.blackbox.entity.pm.InstalledPackage;

/**
 * Persona-consistency check (Patch 33 — Diagnostics + persona check,
 * last patch of the 26-33 plan; Patch 34 — Build.* static-field block
 * below).
 *
 * The research's core principle: "fake in ALL channels or in none — one
 * channel fake + another real is worse than both real (cross-check
 * mismatch = Tampered Request)". Patches 19-32 built the fakes channel
 * by channel. This class makes the cross-check VISIBLE: for one virtual
 * user it compares every channel against the ONE persona — the profile's
 * device-table row + profile country — and reports MATCH / MISMATCH per
 * channel, plus the still-real channels honestly as REAL, and the
 * channels that cannot be read back at all as UNVERIFIED.
 *
 * READ-ONLY: this class only READS and REPORTS. It changes no hook, no
 * fake value, no stored profile value. It must never run at clone start
 * (it would slow launches); Diagnostics calls it on demand, from the
 * "Persona check" button, and the export includes its output.
 *
 * Precondition: the VirtualUserSettings holder is seeded for this user
 * (exactly what BlackBoxLoader.applyUserProfile does per clone process
 * and what LogsActivity does per user before reading Identity lines).
 * Every value below is then read through the SAME effective*() getter
 * the hook uses — or, for the ro.* keys, through
 * BActivityThread.fakeSystemProperty(), the SAME resolver the Pine hook
 * and the native property hook both call — so the checker shows what
 * the APP would receive, not a second copy of the stored value.
 *
 * Honesty limits (do not remove from the report):
 * <ul>
 * <li>A MATCH proves the channels AGREE with each other. It does NOT
 * prove a server accepts them (public IP, server-side fingerprinting
 * and account history are outside what Diagnostics can see).</li>
 * <li>Values recomputed here are what the hooks SHOULD report. Whether
 * a redirect / override is actually installed in a clone process is
 * proven only by the Hook audit lines at clone runtime — those
 * channels are marked UNVERIFIED here, never MATCH.</li>
 * <li>Build.* static fields are written per clone process by
 * BuildFields (Patch 34) and are compared field by field below
 * against the same effective* getters BuildFields writes — but
 * only in a process where BuildFields.apply() has run. Diagnostics
 * runs in the host process, where apply() never runs, so the block
 * reports NOT APPLIED there (expected, not a failure). The Firebase
 * Installation ID and the GAID are faked per user inside clones
 * (Patch 71/72/73/85) but cannot be read back from this host
 * process, so they are UNVERIFIED here, never passes; the public
 * IP is still REAL and is reported as REAL with its reason.</li>
 * </ul>
 *
 * No hidden framework APIs: only public SDK (android.os.Build fields,
 * android.accounts.Account, android.content.pm.PackageInfo), the public
 * VirtualUserSettings getters, BActivityThread's public
 * fakeSystemProperty resolver, the public Bcore entry points
 * BlackBoxCore.getBPackageManager()/getHostPkg(),
 * BAccountManagerService.getAccounts() and
 * BEnvironment.getAccountsConf() (all callable from Bcore — the same
 * calls LogsActivity already makes from the host Diagnostics process),
 * plain java.io file reads, and java.util.regex. Never throws into
 * the caller: any failure becomes an ERROR line.
 */
public final class PersonaConsistency {

    private static final Pattern UA_ANDROID_VERSION =
            Pattern.compile("Android ([0-9]+(?:\\.[0-9]+)*);");
    private static final Pattern UA_CHROME_VERSION =
            Pattern.compile("Chrome/([0-9]+)\\.0\\.([0-9]+)\\.([0-9]+)");
    private static final Pattern UA_MODEL =
            Pattern.compile("; ([^;]+) Build/");
    private static final Pattern UA_BUILD_ID =
            Pattern.compile("Build/([^;/]+)");
    private static final Pattern UA_LANGUAGE =
            Pattern.compile("Build/[^;]+; ([^)]+)\\)");

    private PersonaConsistency() {
    }

    private static boolean eq(String a, String b) {
        if (a == null) {
            return b == null;
        }
        return a.equals(b);
    }

    private static boolean eqIgnoreCase(String a, String b) {
        if (a == null) {
            return b == null;
        }
        return a.equalsIgnoreCase(b);
    }

    private static String upper(String value) {
        if (value == null) {
            return null;
        }
        return value.toUpperCase(Locale.US);
    }

    private static String lower(String value) {
        if (value == null) {
            return null;
        }
        return value.toLowerCase(Locale.US);
    }

    private static String trunc(String value, int max) {
        if (value == null) {
            return "(null)";
        }
        if (value.length() <= max) {
            return value;
        }
        return value.substring(0, max) + "...";
    }

    private static boolean isDecimal(String value) {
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

    /** True when value is exactly len hex chars (any case). */
    private static boolean isHex(String value, int len) {
        if (value == null || value.length() != len) {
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

    /** True when value is a "XX:XX:XX:XX:XX:XX" MAC address. */
    private static boolean isMac(String value) {
        if (value == null || value.length() != 17) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (i % 3 == 2) {
                if (c != ':') {
                    return false;
                }
            } else {
                boolean hex = (c >= '0' && c <= '9')
                        || (c >= 'a' && c <= 'f')
                        || (c >= 'A' && c <= 'F');
                if (!hex) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * First line of a small file, or null when it cannot be read.
     * Patch 60: Java IO does NOT bypass the native GOT hooks — OsStub
     * rewrites libcore Os path args through IOCore.redirectPath(), so
     * Java IO goes through the same rule table as native. Reading
     * /proc/version here sees the real host file only because no
     * rule matching it exists yet at this point (same pattern as
     * BActivityThread.readSmallFile, which is private to that class).
     */
    private static String readFirstLine(File file) {
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new InputStreamReader(
                    new FileInputStream(file), "UTF-8"));
            return reader.readLine();
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (Throwable ignored) {
                    // Best effort only.
                }
            }
        }
    }

    /**
     * Kernel token of a "Linux version <kernel> ..." line, or null
     * when the line does not parse. Same rule redirectProcVersion
     * uses: the token after "Linux version " up to the first space.
     */
    private static String procVersionKernel(String realVersion) {
        if (realVersion == null) {
            return null;
        }
        String version = realVersion.trim();
        if (!version.startsWith("Linux version ")) {
            return null;
        }
        String rest = version.substring("Linux version ".length());
        int space = rest.indexOf(' ');
        return space < 0 ? rest : rest.substring(0, space);
    }

    /**
     * Internal-consistency problem of one CameraSpec row, or null when
     * the row is self-consistent: pixel array ~= MP x 10^6 (+-5%,
     * 4:3 derived), physical size 0.8/0.6 ratio, focal &gt; 0,
     * aperture &gt; 0, minFocus &gt;= 0. This checks the table row
     * against itself — NOT a read-back of CameraCharacteristics.get()
     * (no read-back path exists from Diagnostics).
     */
    private static String cameraSpecProblem(
            VirtualUserSettings.CameraSpec spec) {
        if (spec == null) {
            return "no spec";
        }
        long pixels = (long) spec.pixelW * (long) spec.pixelH;
        long expected = (long) spec.mp * 1000000L;
        if (expected <= 0) {
            return "mp <= 0";
        }
        long diff = pixels > expected ? pixels - expected : expected - pixels;
        if (diff * 100 > expected * 5) {
            return "pixelW x pixelH (" + spec.pixelW + "x" + spec.pixelH
                    + ") != mp x 10^6 (" + spec.mp + " MP)";
        }
        float[] size = spec.physicalSizeMm();
        if (size == null || size.length < 2 || size[0] <= 0 || size[1] <= 0
                || Math.abs(size[1] / size[0] - 0.75f) > 0.01f) {
            return "physicalSizeMm ratio != 0.8/0.6";
        }
        if (spec.focalMm <= 0) {
            return "focalMm <= 0";
        }
        if (spec.aperture <= 0) {
            return "aperture <= 0";
        }
        if (spec.minFocus < 0) {
            return "minFocus < 0";
        }
        return null;
    }

    /**
     * Internal-consistency problem of the fake microphone identity,
     * or null when it is coherent: the description and the output
     * sample rate are the hook's own named constants, read back by
     * reflection from MicrophoneCharacteristicsHook
     * (FAKE_DESCRIPTION / FAKE_OUTPUT_SAMPLE_RATE) and compared
     * against the expected generic builtin-mic values. The other
     * three fields have no named constant to read — address "",
     * type TYPE_BUILTIN_MIC and location LOCATION_MAINBODY are
     * inline literals in the hook's install() — so they are asserted
     * in the Microphone block's MATCH text, not re-verified here.
     * This checks the fake identity against itself — NOT a read-back
     * of MicrophoneInfo.get() (no read-back path exists from
     * Diagnostics: AudioManager.getMicrophones() here would return
     * the HOST's real mics, not the clone's faked getters). A
     * reflection failure is a problem, not a pass (fail closed —
     * the hook's constants probably moved or were renamed).
     */
    private static String microphoneIdentityProblem() {
        try {
            Class<?> hook = Class.forName(
                    "top.niunaijun.blackbox.fake.hook.MicrophoneCharacteristicsHook");
            String description = readHookStringConstant(hook, "FAKE_DESCRIPTION");
            if (description == null) {
                return "cannot read FAKE_DESCRIPTION (hook changed?)";
            }
            if (!"Built-in Microphone".equals(description)) {
                return "FAKE_DESCRIPTION is \"" + description
                        + "\", not \"Built-in Microphone\"";
            }
            String sampleRate = readHookStringConstant(hook, "FAKE_OUTPUT_SAMPLE_RATE");
            if (sampleRate == null) {
                return "cannot read FAKE_OUTPUT_SAMPLE_RATE (hook changed?)";
            }
            int rate;
            try {
                rate = Integer.parseInt(sampleRate);
            } catch (NumberFormatException e) {
                return "FAKE_OUTPUT_SAMPLE_RATE is not numeric: \"" + sampleRate + "\"";
            }
            if (rate != 48000) {
                return "FAKE_OUTPUT_SAMPLE_RATE is " + rate + ", not 48000";
            }
            return null;
        } catch (Throwable e) {
            return "cannot read microphone hook constants: " + e;
        }
    }

    /** One private static String constant of a hook class, or null. */
    private static String readHookStringConstant(Class<?> hook, String name) {
        try {
            Field field = hook.getDeclaredField(name);
            field.setAccessible(true);
            Object value = field.get(null);
            return value instanceof String ? (String) value : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Roster-rule problem of one model's SENSOR_TABLE rows, or null
     * when every rule holds: barometer only on Pixel 7a / SM-S911B;
     * V2310 gyroscope virtual, no barometer, no game rotation
     * vector, no step counter/detector; CPH2487 no step
     * counter/detector; no duplicate types; every row maxRange
     * &gt; 0, resolution &gt; 0, power &gt;= 0, minDelay &gt;= 0.
     * Table-internal consistency only — NOT a read-back of what a
     * clone's SensorManager returns.
     */
    private static String sensorRosterProblem(
            List<VirtualUserSettings.SensorSpec> specs, String model) {
        boolean hasBarometer = false;
        boolean hasGameRv = false;
        boolean hasStep = false;
        Set<Integer> seen = new HashSet<Integer>();
        for (int i = 0; i < specs.size(); i++) {
            VirtualUserSettings.SensorSpec spec = specs.get(i);
            if (!seen.add(Integer.valueOf(spec.type))) {
                return "duplicate type " + spec.type;
            }
            if (spec.maxRange <= 0.0f) {
                return VirtualUserSettings.sensorTypeShortName(spec.type)
                        + " maxRange <= 0";
            }
            if (spec.resolution <= 0.0f) {
                return VirtualUserSettings.sensorTypeShortName(spec.type)
                        + " resolution <= 0";
            }
            if (spec.power < 0.0f) {
                return VirtualUserSettings.sensorTypeShortName(spec.type)
                        + " power < 0";
            }
            if (spec.minDelay < 0) {
                return VirtualUserSettings.sensorTypeShortName(spec.type)
                        + " minDelay < 0";
            }
            if (spec.type == Sensor.TYPE_PRESSURE) {
                hasBarometer = true;
            }
            if (spec.type == Sensor.TYPE_GAME_ROTATION_VECTOR) {
                hasGameRv = true;
            }
            if (spec.type == Sensor.TYPE_STEP_COUNTER
                    || spec.type == Sensor.TYPE_STEP_DETECTOR) {
                hasStep = true;
            }
            if ("V2310".equals(model)
                    && spec.type == Sensor.TYPE_GYROSCOPE
                    && !spec.isVirtual) {
                return "V2310 gyroscope must be virtual";
            }
        }
        boolean barometerAllowed = "Pixel 7a".equals(model)
                || "SM-S911B".equals(model);
        if (hasBarometer && !barometerAllowed) {
            return "barometer on " + model
                    + " (only Pixel 7a / S23 have one)";
        }
        if ("V2310".equals(model)) {
            if (hasGameRv) {
                return "Y17s game rotation vector is doubtful "
                        + "without a real gyro";
            }
            if (hasStep) {
                return "Y17s step counter/detector is unknown, "
                        + "must not be claimed";
            }
        }
        if ("CPH2487".equals(model) && hasStep) {
            return "11R step counter/detector is unknown, "
                    + "must not be claimed";
        }
        return null;
    }

    /**
     * Seeded motion-model plausibility at one fixed timestamp
     * (60000 ms): the same (user, type, time) twice gives
     * identical values (deterministic per user); |accel| within
     * 9.8 +- 0.1; |gyro| under 0.5 rad/s; rotation-vector
     * quaternion norm within 1 +- 0.01; light inside the indoor
     * band; step-counter values are null by design (pass
     * through). Returns null when every check holds, else the
     * first problem. Proves the model is deterministic and
     * plausible — NOT that a clone's SensorManager returns these
     * values (no read-back path from this process).
     */
    private static String sensorValuesProblem() {
        long nowMs = 60000L;
        float[] accel1 = VirtualUserSettings.fakeSensorValues(
                Sensor.TYPE_ACCELEROMETER, nowMs);
        float[] accel2 = VirtualUserSettings.fakeSensorValues(
                Sensor.TYPE_ACCELEROMETER, nowMs);
        if (accel1 == null || accel2 == null || accel1.length != 3
                || accel2.length != 3) {
            return "no accelerometer values for this model";
        }
        for (int i = 0; i < 3; i++) {
            if (accel1[i] != accel2[i]) {
                return "accelerometer values not deterministic";
            }
        }
        double accelMag = Math.sqrt(accel1[0] * accel1[0]
                + accel1[1] * accel1[1] + accel1[2] * accel1[2]);
        if (Math.abs(accelMag - 9.80665) > 0.1) {
            return "|accel| = " + accelMag + " (expected ~9.8)";
        }
        float[] gyro = VirtualUserSettings.fakeSensorValues(
                Sensor.TYPE_GYROSCOPE, nowMs);
        if (gyro == null || gyro.length != 3) {
            return "no gyroscope values for this model";
        }
        double gyroMag = Math.sqrt(gyro[0] * gyro[0]
                + gyro[1] * gyro[1] + gyro[2] * gyro[2]);
        if (gyroMag >= 0.5) {
            return "|gyro| = " + gyroMag + " (expected < 0.5)";
        }
        float[] rv = VirtualUserSettings.fakeSensorValues(
                Sensor.TYPE_ROTATION_VECTOR, nowMs);
        if (rv == null || rv.length != 4) {
            return "no rotation-vector values for this model";
        }
        double rvNorm = Math.sqrt(rv[0] * rv[0] + rv[1] * rv[1]
                + rv[2] * rv[2] + rv[3] * rv[3]);
        if (Math.abs(rvNorm - 1.0) > 0.01) {
            return "|rotation-vector quaternion| = " + rvNorm
                    + " (expected ~1)";
        }
        float[] light = VirtualUserSettings.fakeSensorValues(
                Sensor.TYPE_LIGHT, nowMs);
        if (light == null || light.length != 1) {
            return "no light values for this model";
        }
        if (light[0] < 1.0f || light[0] > 40000.0f) {
            return "light = " + light[0] + " lx (expected indoor band)";
        }
        if (VirtualUserSettings.fakeSensorValues(
                Sensor.TYPE_STEP_COUNTER, nowMs) != null) {
            return "step counter values must pass through (null)";
        }
        return null;
    }

    /**
     * SIM serial recomputed from the IMSI with the same rule
     * effectiveSimSerial(int, String, String) uses: "89" + the first
     * 15 IMSI digits + "01"; a short/missing IMSI falls back to the
     * derived IMSI. Null when even the derived IMSI is unusable.
     */
    private static String recomputeSimSerial(int userId, String imsi,
            String countryCode) {
        if (imsi != null && imsi.length() >= 15) {
            return "89" + imsi.substring(0, 15) + "01";
        }
        String derived = VirtualUserSettings.effectiveImsi(userId, null,
                countryCode);
        if (derived == null || derived.length() < 15) {
            return null;
        }
        return "89" + derived.substring(0, 15) + "01";
    }

    private static String parseUaModel(String ua) {
        if (ua == null) {
            return null;
        }
        Matcher m = UA_MODEL.matcher(ua);
        if (!m.find()) {
            return null;
        }
        return m.group(1);
    }

    private static String parseUaAndroid(String ua) {
        if (ua == null) {
            return null;
        }
        Matcher m = UA_ANDROID_VERSION.matcher(ua);
        if (!m.find()) {
            return null;
        }
        return m.group(1);
    }

    private static String parseUaChromeFull(String ua) {
        if (ua == null) {
            return null;
        }
        Matcher m = UA_CHROME_VERSION.matcher(ua);
        if (!m.find()) {
            return null;
        }
        return m.group(1) + ".0." + m.group(2) + "." + m.group(3);
    }

    private static String parseUaChromeMajor(String ua) {
        if (ua == null) {
            return null;
        }
        Matcher m = UA_CHROME_VERSION.matcher(ua);
        if (!m.find()) {
            return null;
        }
        return m.group(1);
    }

    private static String parseUaBuildId(String ua) {
        if (ua == null) {
            return null;
        }
        Matcher m = UA_BUILD_ID.matcher(ua);
        if (!m.find()) {
            return null;
        }
        return m.group(1);
    }

    /** Country part of the UA language token ("es-ES" -> "ES"), or null. */
    private static String parseUaLangCountry(String ua) {
        if (ua == null) {
            return null;
        }
        Matcher m = UA_LANGUAGE.matcher(ua);
        if (!m.find()) {
            return null;
        }
        String lang = m.group(1);
        int dash = lang.indexOf('-');
        if (dash < 0 || dash + 1 >= lang.length()) {
            return null;
        }
        return lang.substring(dash + 1);
    }

    // ---- Patch 34: Build.* static-field block helpers. ----
    //
    // BuildFields is reached by reflection (Class.forName), not by a
    // direct reference: this class must keep compiling and loading
    // even in a build where the Patch 34 module file is absent — then
    // the block reports NOT APPLIED instead of breaking Diagnostics.
    // The SOC_* fields do not exist in the SDK 28 stubs, so they are
    // read by name only, inside try/catch, like BuildFields does.

    /** The BuildFields class, or null when the Patch 34 module is absent. */
    private static Class<?> buildFieldsClass() {
        try {
            return Class.forName("top.niunaijun.blackbox.app.BuildFields");
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** BuildFields.isApplied() in this process, false on any failure. */
    private static boolean buildFieldsIsApplied(Class<?> buildFields) {
        try {
            Method isApplied = buildFields.getMethod("isApplied");
            Object result = isApplied.invoke(null);
            return result instanceof Boolean && ((Boolean) result).booleanValue();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** BuildFields.getFieldResults() in this process, or null on any failure. */
    @SuppressWarnings("unchecked")
    private static Map<String, String> buildFieldsResults(Class<?> buildFields) {
        try {
            Method getResults = buildFields.getMethod("getFieldResults");
            Object result = getResults.invoke(null);
            if (result instanceof Map) {
                return (Map<String, String>) result;
            }
        } catch (Throwable ignored) {
            // No results — treated as not applied by the caller.
        }
        return null;
    }

    /**
     * One Build.* String field read by name (SOC_MODEL /
     * SOC_MANUFACTURER only — the fields the SDK 28 stubs do not
     * have). Null when the field does not exist on this runtime or
     * cannot be read.
     */
    private static String readBuildStringFieldByName(String name) {
        try {
            Field field = Build.class.getDeclaredField(name);
            field.setAccessible(true);
            Object value = field.get(null);
            return value == null ? null : String.valueOf(value);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Patch 111: comma-joined ABI list, or null for a null array. */
    private static String joinAbis(String[] abis) {
        if (abis == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < abis.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(abis[i]);
        }
        return sb.toString();
    }

    private static String readVersionStringFieldByName(String name) {
        try {
            java.lang.reflect.Field field =
                    Build.VERSION.class.getField(name);
            Object value = field.get(null);
            return value instanceof String ? (String) value : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Long readBuildLongFieldByName(String name) {
        try {
            java.lang.reflect.Field field = Build.class.getField(name);
            return Long.valueOf(field.getLong(null));
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String[] readBuildStringArrayFieldByName(String name) {
        try {
            java.lang.reflect.Field field = Build.class.getField(name);
            Object value = field.get(null);
            return value instanceof String[] ? (String[]) value : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * The profile value BuildFields writes for every Build.* field it
     * covers, in BuildFields.specs() order — the SAME effective*
     * getters BuildFields resolves in specs(), so the two can never
     * drift apart. A null value means the persona table has no value
     * for that field (unknown model: BOARD / HARDWARE / SOC_* /
     * USER / HOST; unknown version: RELEASE / INCREMENTAL / SDK_INT)
     * — BuildFields leaves such a field unwritten (REAL) and this
     * block reports it as no-source INFO, never as a MATCH and never
     * as a failed write.
     */
    private static LinkedHashMap<String, String> expectedBuildFields() {
        LinkedHashMap<String, String> expected =
                new LinkedHashMap<String, String>();
        expected.put("BRAND", VirtualUserSettings.effectiveBrand());
        expected.put("MANUFACTURER", VirtualUserSettings.effectiveManufacturer());
        expected.put("DEVICE", VirtualUserSettings.effectiveDevice());
        expected.put("PRODUCT", VirtualUserSettings.effectiveProductName());
        expected.put("MODEL", VirtualUserSettings.effectiveModel());
        expected.put("FINGERPRINT", VirtualUserSettings.effectiveFingerprint());
        expected.put("BOARD", VirtualUserSettings.effectiveBoard());
        expected.put("HARDWARE", VirtualUserSettings.effectiveHardware());
        expected.put("DISPLAY", VirtualUserSettings.effectiveDisplay());
        expected.put("ID", VirtualUserSettings.effectiveBuildId());
        expected.put("TAGS", VirtualUserSettings.effectiveBuildTags());
        expected.put("TYPE", VirtualUserSettings.effectiveBuildType());
        expected.put("USER", VirtualUserSettings.effectiveBuildUser());
        expected.put("HOST", VirtualUserSettings.effectiveBuildHost());
        expected.put("RELEASE", VirtualUserSettings.effectiveAndroidVersion());
        expected.put("INCREMENTAL", VirtualUserSettings.effectiveIncremental());
        Integer sdk = VirtualUserSettings.effectiveSdkInt();
        expected.put("SDK_INT", sdk == null ? null : String.valueOf(sdk.intValue()));
        expected.put("CODENAME", "REL");
        expected.put("SOC_MODEL", VirtualUserSettings.effectiveSocModel());
        expected.put("SOC_MANUFACTURER", VirtualUserSettings.effectiveSocManufacturer());
        // Patch 111 item 7: Patch 110 Build fields were missing
        // from the expected set, so the persona check never
        // compared them. Same sources BuildFields writes.
        expected.put("BOOTLOADER", VirtualUserSettings.effectiveBootloader());
        expected.put("CPU_ABI", "arm64-v8a");
        expected.put("CPU_ABI2", "armeabi-v7a");
        expected.put("SECURITY_PATCH",
                VirtualUserSettings.effectiveSecurityPatch());
        expected.put("BASE_OS", VirtualUserSettings.effectiveBaseOs());
        Long buildTime = VirtualUserSettings.effectiveBuildTime();
        expected.put("TIME", buildTime == null ? null
                : String.valueOf(buildTime.longValue()));
        expected.put("SUPPORTED_ABIS",
                joinAbis(VirtualUserSettings.effectiveSupportedAbis()));
        expected.put("SUPPORTED_32_BIT_ABIS",
                joinAbis(VirtualUserSettings.effectiveSupported32BitAbis()));
        expected.put("SUPPORTED_64_BIT_ABIS",
                joinAbis(VirtualUserSettings.effectiveSupported64BitAbis()));
        return expected;
    }

    /**
     * The live value of one Build.* field in THIS process, by name.
     * Direct reads for the public SDK fields; reflection by name for
     * SOC_MODEL / SOC_MANUFACTURER (not in the SDK 28 stubs).
     * "(unreadable on this runtime)" when the field cannot be read
     * at all — the caller then reports it as no-source INFO, never
     * as a MATCH and never as a failed write.
     */
    private static String liveBuildField(String name) {
        if ("BRAND".equals(name)) {
            return Build.BRAND;
        }
        if ("MANUFACTURER".equals(name)) {
            return Build.MANUFACTURER;
        }
        if ("DEVICE".equals(name)) {
            return Build.DEVICE;
        }
        if ("PRODUCT".equals(name)) {
            return Build.PRODUCT;
        }
        if ("MODEL".equals(name)) {
            return Build.MODEL;
        }
        if ("FINGERPRINT".equals(name)) {
            return Build.FINGERPRINT;
        }
        if ("BOARD".equals(name)) {
            return Build.BOARD;
        }
        if ("HARDWARE".equals(name)) {
            return Build.HARDWARE;
        }
        if ("DISPLAY".equals(name)) {
            return Build.DISPLAY;
        }
        if ("ID".equals(name)) {
            return Build.ID;
        }
        if ("TAGS".equals(name)) {
            return Build.TAGS;
        }
        if ("TYPE".equals(name)) {
            return Build.TYPE;
        }
        if ("USER".equals(name)) {
            return Build.USER;
        }
        if ("HOST".equals(name)) {
            return Build.HOST;
        }
        if ("RELEASE".equals(name)) {
            return Build.VERSION.RELEASE;
        }
        if ("INCREMENTAL".equals(name)) {
            return Build.VERSION.INCREMENTAL;
        }
        if ("SDK_INT".equals(name)) {
            return String.valueOf(Build.VERSION.SDK_INT);
        }
        if ("CODENAME".equals(name)) {
            return Build.VERSION.CODENAME;
        }
        if ("SOC_MODEL".equals(name) || "SOC_MANUFACTURER".equals(name)) {
            String value = readBuildStringFieldByName(name);
            return value == null ? "(unreadable on this runtime)" : value;
        }
        // Patch 111 item 7: Patch 110 fields, read by reflection
        // (SECURITY_PATCH/BASE_OS live on Build.VERSION, TIME is a
        // long, SUPPORTED_* are String[] — joined the same way
        // joinAbis joins the expected value).
        if ("BOOTLOADER".equals(name) || "CPU_ABI".equals(name)
                || "CPU_ABI2".equals(name)) {
            String value = readBuildStringFieldByName(name);
            return value == null ? "(unreadable on this runtime)" : value;
        }
        if ("SECURITY_PATCH".equals(name) || "BASE_OS".equals(name)) {
            String value = readVersionStringFieldByName(name);
            return value == null ? "(unreadable on this runtime)" : value;
        }
        if ("TIME".equals(name)) {
            Long value = readBuildLongFieldByName(name);
            return value == null ? "(unreadable on this runtime)"
                    : String.valueOf(value.longValue());
        }
        if ("SUPPORTED_ABIS".equals(name)
                || "SUPPORTED_32_BIT_ABIS".equals(name)
                || "SUPPORTED_64_BIT_ABIS".equals(name)) {
            String[] value = readBuildStringArrayFieldByName(name);
            return value == null ? "(unreadable on this runtime)"
                    : joinAbis(value);
        }
        return "(unknown field)";
    }

    /**
     * The persona check for one virtual user. The holder must already be
     * seeded for {@code userId}; {@code timezoneId} is the profile
     * timezone (it lives in the profile store, not in the holder).
     * Returns the full multi-line block, ending with the per-user
     * summary line ("Persona: N/N MATCH" or "MISMATCH in: ...").
     */
    public static String checkForUser(int userId, String timezoneId) {
        StringBuilder out = new StringBuilder();
        out.append("--- Persona check — User ").append(userId).append(" ---\n");
        out.append("Every channel below is compared against the ONE persona (profile device-table row + profile country), recomputed in Diagnostics with the same effective*() getters the hooks use. MATCH proves the channels agree with each other — it does NOT prove a server accepts them. REAL / UNVERIFIED are never passes.\n");
        try {
            checkForUserInner(userId, timezoneId, out);
        } catch (Throwable e) {
            out.append("Persona check: ERROR — check failed: ").append(e).append("\n");
        }
        return out.toString();
    }

    private static void checkForUserInner(int userId, String timezoneId,
            StringBuilder out) {
        // Channel verdict tallies. Only MATCH / MISMATCH channels count
        // towards "N/M MATCH"; REAL / UNVERIFIED / SKIP channels are
        // listed separately in the summary so they can never hide as
        // passes — and never inflate the denominator either.
        int matchCount = 0;
        int totalCount = 0;
        StringBuilder mismatchNames = new StringBuilder();
        StringBuilder skipNames = new StringBuilder();
        StringBuilder realNames = new StringBuilder();
        StringBuilder unverifiedNames = new StringBuilder();

        String profileCountry = VirtualUserSettings.getCountryCode();
        String model = VirtualUserSettings.effectiveModel();
        String ua = VirtualUserSettings.effectiveUserAgent();
        String uaModel = parseUaModel(ua);
        String uaAndroid = parseUaAndroid(ua);
        String uaChromeFull = parseUaChromeFull(ua);
        String uaChromeMajor = parseUaChromeMajor(ua);
        String uaBuildId = parseUaBuildId(ua);

        // ---- Model: effectiveModel vs ro.product.model (the real hook
        // resolver) vs UA model vs Client Hints MODEL vs /proc/cpuinfo
        // Hardware (manufacturer + model, the exact string the fake
        // cpuinfo file writes). ----
        String roModel = BActivityThread.fakeSystemProperty("ro.product.model");
        String cpuinfoHardware = VirtualUserSettings.effectiveManufacturer()
                + " " + model;
        boolean modelMatch = eq(roModel, model)
                && eq(uaModel, model);
        // Client Hints MODEL is built from effectiveModel() itself, so it
        // agrees by construction; the application to a real WebView is
        // UNVERIFIED (see below), not counted here.
        out.append("Model: ").append(modelMatch ? "MATCH" : "MISMATCH")
                .append(" — ro.product.model=").append(roModel)
                .append(" | UA model=").append(uaModel == null
                        ? "(UA does not parse — hand-typed override?)" : uaModel)
                .append(" | Client Hints MODEL=").append(model)
                .append(" (same getter; application UNVERIFIED, see below)")
                .append(" | /proc/cpuinfo Hardware=").append(cpuinfoHardware)
                .append(" (same getter; redirect install UNVERIFIED)")
                .append("\n");
        if (modelMatch) {
            matchCount++;
        } else {
            appendName(mismatchNames, "Model");
        }
        totalCount++;

        // ---- Build: build id + fingerprint — effective* vs the ro.*
        // hook resolver vs the UA Build id. ----
        String buildId = VirtualUserSettings.effectiveBuildId();
        String fingerprint = VirtualUserSettings.effectiveFingerprint();
        String roBuildId = BActivityThread.fakeSystemProperty("ro.build.id");
        String roFingerprint =
                BActivityThread.fakeSystemProperty("ro.build.fingerprint");
        boolean buildMatch = eq(roBuildId, buildId)
                && eq(roFingerprint, fingerprint)
                && eq(uaBuildId, buildId);
        out.append("Build: ").append(buildMatch ? "MATCH" : "MISMATCH")
                .append(" — ro.build.id=").append(roBuildId)
                .append(" | UA Build id=").append(uaBuildId == null
                        ? "(UA does not parse)" : uaBuildId)
                .append(" | ro.build.fingerprint=").append(trunc(roFingerprint, 30))
                .append("\n");
        if (buildMatch) {
            matchCount++;
        } else {
            appendName(mismatchNames, "Build");
        }
        totalCount++;

        // ---- ro.* identity (remaining 4 keys): the hook resolver vs
        // the effective* getters — same pattern as Model/Build above.
        // The native property hook calls the same resolver
        // (BActivityThread.fakeSystemProperty), so no separate check.
        String roBrand = BActivityThread.fakeSystemProperty("ro.product.brand");
        String roDevice = BActivityThread.fakeSystemProperty("ro.product.device");
        String roManufacturer =
                BActivityThread.fakeSystemProperty("ro.product.manufacturer");
        String roName = BActivityThread.fakeSystemProperty("ro.product.name");
        boolean roMatch = eq(roBrand, VirtualUserSettings.effectiveBrand())
                && eq(roDevice, VirtualUserSettings.effectiveDevice())
                && eq(roManufacturer, VirtualUserSettings.effectiveManufacturer())
                && eq(roName, VirtualUserSettings.effectiveProductName());
        out.append("ro.* identity: ").append(roMatch ? "MATCH" : "MISMATCH")
                .append(" — ro.product.brand=").append(roBrand)
                .append(" | ro.product.device=").append(roDevice)
                .append(" | ro.product.manufacturer=").append(roManufacturer)
                .append(" | ro.product.name=").append(roName)
                .append("\n");
        if (roMatch) {
            matchCount++;
        } else {
            appendName(mismatchNames, "ro.* identity");
        }
        totalCount++;

        // ---- ro.* version (Patch 60): the seven keys added to the
        // hook resolver — the property channel vs the effective*
        // getters, same pattern as Model/Build above. The resolver
        // maps a null getter to "" (never the real value), so the
        // expected side is normalised the same way; otherwise a
        // model with no table row (effectiveHardware() null) would
        // MISMATCH even though the hook is working as designed.
        // The native property hook calls the same resolver
        // (BActivityThread.fakeSystemProperty), so no separate
        // check. This is the check the review asked for: before
        // Patch 60 these keys returned REAL host values while
        // Build.* said profile values.
        String roRelease = BActivityThread.fakeSystemProperty("ro.build.version.release");
        String roSdk = BActivityThread.fakeSystemProperty("ro.build.version.sdk");
        String roIncremental =
                BActivityThread.fakeSystemProperty("ro.build.version.incremental");
        String roTags = BActivityThread.fakeSystemProperty("ro.build.tags");
        String roType = BActivityThread.fakeSystemProperty("ro.build.type");
        String roHardware = BActivityThread.fakeSystemProperty("ro.hardware");
        String roBootSerial = BActivityThread.fakeSystemProperty("ro.boot.serialno");
        String expRelease = VirtualUserSettings.effectiveAndroidVersion();
        Integer expSdkInt = VirtualUserSettings.effectiveSdkInt();
        String expSdk = expSdkInt == null ? "" : String.valueOf(expSdkInt.intValue());
        String expIncremental = VirtualUserSettings.effectiveIncremental();
        String expTags = VirtualUserSettings.effectiveBuildTags();
        String expType = VirtualUserSettings.effectiveBuildType();
        String expHardware = VirtualUserSettings.effectiveHardware();
        String expBootSerial = VirtualUserSettings.effectiveSerial();
        boolean roVersionMatch = eq(roRelease, expRelease == null ? "" : expRelease)
                && eq(roSdk, expSdk)
                && eq(roIncremental, expIncremental == null ? "" : expIncremental)
                && eq(roTags, expTags == null ? "" : expTags)
                && eq(roType, expType == null ? "" : expType)
                && eq(roHardware, expHardware == null ? "" : expHardware)
                && eq(roBootSerial, expBootSerial == null ? "" : expBootSerial);
        out.append("ro.* version: ").append(roVersionMatch ? "MATCH" : "MISMATCH")
                .append(" — ro.build.version.release=").append(roRelease)
                .append(" | ro.build.version.sdk=").append(roSdk)
                .append(" | ro.build.version.incremental=").append(roIncremental)
                .append(" | ro.build.tags=").append(roTags)
                .append(" | ro.build.type=").append(roType)
                .append(" | ro.hardware=").append(roHardware)
                .append(" | ro.boot.serialno=").append(roBootSerial)
                .append("\n");
        if (roVersionMatch) {
            matchCount++;
        } else {
            appendName(mismatchNames, "ro.* version");
        }
        totalCount++;

        // ---- Serial: effectiveSerial vs ro.serialno (hook resolver) vs
        // /proc/cpuinfo Serial vs /sys serial vs getSerialForPackage.
        // The cpuinfo / sys / getSerialForPackage channels are all built
        // from the same effectiveSerial() getter at clone start, so they
        // agree with it by construction; the resolver read-back below is
        // the live check, and the redirect install itself is UNVERIFIED
        // here (proven only by the Hook audit at clone runtime). ----
        String serial = VirtualUserSettings.effectiveSerial();
        String roSerial = BActivityThread.fakeSystemProperty("ro.serialno");
        boolean serialMatch = eq(roSerial, serial);
        String revision = serial != null && serial.length() >= 4
                ? serial.substring(0, 4) : "0000";
        out.append("Serial: ").append(serialMatch ? "MATCH" : "MISMATCH")
                .append(" — ro.serialno=").append(roSerial)
                .append(" = /proc/cpuinfo Serial = /sys serial")
                .append(" = getSerialForPackage (all read effectiveSerial()")
                .append("; same getter; redirect install UNVERIFIED)")
                .append(" | /proc/cpuinfo Revision=").append(revision)
                .append(" (first 4 of serial — by-construction rule)")
                .append("\n");
        if (serialMatch) {
            matchCount++;
        } else {
            appendName(mismatchNames, "Serial");
        }
        totalCount++;

        // ---- /proc/version: recomputed, NOT read back (Patch 113:
        // UNVERIFIED, never MATCH, in BOTH branches). Diagnostics
        // only recomputes the expected fake string — from the host
        // kernel token when the host file is readable (Java IO sees
        // the real file only because no rule matching /proc/version
        // exists yet at this point — OsStub sends Java IO through
        // the same rule table as native), or from the table kernel
        // redirectProcVersion serves when it is not (Patch 112
        // fallback). A recomputed expectation is not a read-back:
        // whether the redirect is installed in a clone process and
        // what a clone actually reads is proven only at clone
        // runtime (Hook audit IOCore.addRedirect line /
        // ProfileFakeCheck / NATIVE-REDIRECTED LiveTrace reads).
        // Counting this as MATCH inflated the N/M tally with a
        // channel that was never verified, so it follows the other
        // UNVERIFIED channels: listed in the summary, counted in
        // neither matchCount nor totalCount. The expected string is
        // still shown for information. The kernel token stays REAL
        // by design (same for every phone of the same model/build;
        // native code checks it for feature support) — that is
        // never a MISMATCH either.
        String realVersion = readFirstLine(new File("/proc/version"));
        String versionKernel = realVersion == null
                ? null : procVersionKernel(realVersion);
        out.append("/proc/version: ");
        if (versionKernel == null) {
            String tableKernel = VirtualUserSettings.effectiveKernelVersion();
            if (tableKernel != null && !tableKernel.isEmpty()) {
                out.append("UNVERIFIED — expected fake=\"Linux version ")
                        .append(tableKernel)
                        .append(" (builder@buildhost) #1 SMP PREEMPT\" (table fallback; host /proc/version unreadable; recomputed expectation only, not read back from a clone; redirect install proof in Hook audit/ProfileFakeCheck)");
            } else {
                out.append("UNVERIFIED — host /proc/version unreadable and no table kernel for this model");
            }
        } else {
            String expectedVersion = "Linux version " + versionKernel
                    + " (builder@buildhost) #1 SMP PREEMPT";
            out.append("UNVERIFIED — expected fake=\"").append(expectedVersion)
                    .append("\" (recomputed from host kernel token \"")
                    .append(versionKernel)
                    .append("\"; kernel token stays real by design, never a mismatch; recomputed expectation only, not read back from a clone; redirect install UNVERIFIED)");
        }
        appendName(unverifiedNames, "/proc/version");
        out.append("\n");

        // ---- Android version: profile RELEASE (Build.VERSION.RELEASE —
        // the DEVICE_TABLE version for the EFFECTIVE model) vs UA
        // Android version vs Client Hints PLATFORM_VERSION (built
        // from the same parsed UA version). Patch 39: the old code
        // compared against deviceTableEntry(userId)[5] — the
        // userId-derived row, the SAME wrong source the UA
        // generator used. For a user whose stored model differs
        // from the userId row (user 1: stored V2310, RELEASE 13,
        // but userId row Pixel 7a, version 14) both sides were
        // the same wrong "14", so Diagnostics #17 reported a
        // false MATCH ("table=14 | UA Android=14") while the
        // profile was Android 13 everywhere else. The generator
        // now takes the UA version from the effective model's row
        // too, so this check and the generator finally share one
        // source of truth — a stored UA that still carries the
        // wrong token now reports MISMATCH here instead of
        // hiding inside 17/17 MATCH. ----
        String releaseVersion = null;
        try {
            releaseVersion = VirtualUserSettings.effectiveAndroidVersion();
        } catch (Throwable ignored) {
            releaseVersion = null;
        }
        boolean versionMatch = releaseVersion != null
                && eq(uaAndroid, releaseVersion);
        out.append("Android version: ").append(versionMatch ? "MATCH" : "MISMATCH")
                .append(" — RELEASE=").append(releaseVersion == null
                        ? "(unknown)" : releaseVersion)
                .append(" | UA Android=").append(uaAndroid == null
                        ? "(UA does not parse)" : uaAndroid)
                .append(" | Client Hints PLATFORM_VERSION=").append(uaAndroid == null
                        ? "(UA does not parse)" : uaAndroid)
                .append(" (same parsed UA; application UNVERIFIED, see below)")
                .append("\n");
        if (versionMatch) {
            matchCount++;
        } else {
            appendName(mismatchNames, "Android version");
        }
        totalCount++;

        // ---- Chrome version: UA Chrome major/full vs Client Hints
        // BRAND_VERSION_LIST / FULL_VERSION (built from the same parsed
        // UA values — derivation MATCH; application UNVERIFIED). ----
        boolean chromeMatch = uaChromeFull != null && uaChromeMajor != null;
        out.append("Chrome version: ").append(chromeMatch ? "MATCH" : "MISMATCH")
                .append(" — UA Chrome=").append(uaChromeFull == null
                        ? "(UA does not parse)" : uaChromeFull)
                .append(" | Client Hints FULL_VERSION=").append(uaChromeFull == null
                        ? "(UA does not parse)" : uaChromeFull)
                .append(" | BRAND_VERSION_LIST major=").append(uaChromeMajor == null
                        ? "(UA does not parse)" : uaChromeMajor)
                .append(" (same parsed UA; application UNVERIFIED, see below; UA parses — no independent expected Chrome version; MATCH means UA ↔ hints agree)")
                .append("\n");
        if (chromeMatch) {
            matchCount++;
        } else {
            appendName(mismatchNames, "Chrome version");
        }
        totalCount++;

        // ---- MediaDrm: systemId + securityLevel vs the device-table
        // row for the effective model. A stored profile value wins, so
        // it is the expected value when set and valid; a model with no
        // table row cannot be checked against the table (SKIP). ----
        String storedSystemId = VirtualUserSettings.getSystemId();
        String tableSystemId = VirtualUserSettings.systemIdForModel(model);
        String expectedSystemId = null;
        String systemIdNote = "";
        if (storedSystemId != null && isDecimal(storedSystemId.trim())) {
            expectedSystemId = storedSystemId.trim();
            systemIdNote = " (from profile)";
        } else if (tableSystemId != null) {
            expectedSystemId = tableSystemId;
            systemIdNote = " (table)";
        }
        String actualSystemId = VirtualUserSettings.effectiveSystemId();
        String storedLevel = VirtualUserSettings.getSecurityLevel();
        String tableLevel = VirtualUserSettings.securityLevelForModel(model);
        String expectedLevel = null;
        String levelNote = "";
        if (storedLevel != null) {
            String trimmed = storedLevel.trim();
            if ("L1".equals(trimmed) || "L3".equals(trimmed)) {
                expectedLevel = trimmed;
                levelNote = " (from profile)";
            }
        }
        if (expectedLevel == null && tableLevel != null) {
            expectedLevel = tableLevel;
            levelNote = " (table)";
        }
        String actualLevel = VirtualUserSettings.effectiveSecurityLevel();
        boolean systemIdChecked = expectedSystemId != null;
        boolean levelChecked = expectedLevel != null;
        boolean mediaMatch = (!systemIdChecked || eq(actualSystemId, expectedSystemId))
                && (!levelChecked || eq(actualLevel, expectedLevel));
        boolean mediaSkipped = !systemIdChecked && !levelChecked;
        out.append("MediaDrm: ");
        if (mediaSkipped) {
            out.append("SKIP");
            appendName(skipNames, "MediaDrm");
        } else if (mediaMatch) {
            out.append("MATCH");
            matchCount++;
            totalCount++;
        } else {
            out.append("MISMATCH");
            appendName(mismatchNames, "MediaDrm");
            totalCount++;
        }
        out.append(" — systemId=").append(actualSystemId);
        if (systemIdChecked) {
            out.append(" (expected ").append(expectedSystemId).append(systemIdNote).append(")");
        } else {
            out.append(" (no table row for model ").append(model)
                    .append(" — MD5 fallback, not table-checked)");
        }
        out.append(" | securityLevel=").append(actualLevel);
        if (levelChecked) {
            out.append(" (expected ").append(expectedLevel).append(levelNote).append(")");
        } else {
            out.append(" (no table row for model ").append(model)
                    .append(" — not table-checked)");
        }
        out.append("\n");

        // ---- MediaDrm byte[] ids: deviceUniqueId and
        // provisioningUniqueId are 32 hex chars each and must never
        // coincide (different salts, Patch 27). Patch 126: the
        // serviceCertificate hex below is only the derivation
        // seed; the served value is a DER shaped byte array of
        // about a kilobyte, not 16 bytes and not a valid
        // certificate. Within one user these are derived values,
        // the real cross-user proof is the cross-user block in
        // Diagnostics.
        String widevineHex = VirtualUserSettings.effectiveWidevineHex();
        String provisioningHex = VirtualUserSettings.effectiveProvisioningHex();
        String serviceCertHex =
                VirtualUserSettings.effectiveServiceCertificateHex();
        boolean hexOk = VirtualUserSettings.isWidevineHex(widevineHex)
                && VirtualUserSettings.isWidevineHex(provisioningHex)
                && VirtualUserSettings.isWidevineHex(serviceCertHex);
        boolean distinctIds = widevineHex != null && provisioningHex != null
                && serviceCertHex != null
                && !widevineHex.equalsIgnoreCase(provisioningHex)
                && !widevineHex.equalsIgnoreCase(serviceCertHex)
                && !provisioningHex.equalsIgnoreCase(serviceCertHex);
        boolean mediaBytesMatch = hexOk && distinctIds;
        out.append("MediaDrm byte[]: ").append(mediaBytesMatch ? "MATCH" : "MISMATCH")
                .append(" — deviceUniqueId=").append(trunc(widevineHex, 16))
                .append(" | provisioningUniqueId=").append(trunc(provisioningHex, 16))
                .append(" | serviceCertificateSeed=").append(trunc(serviceCertHex, 16))
                .append(" (ids 32 hex, cert seed 32 hex: ").append(hexOk ? "yes" : "NO")
                .append("; all three distinct: ").append(distinctIds ? "yes" : "NO")
                .append("; derived per user — cross-user distinctness in Diagnostics)")
                .append("\n");
        if (mediaBytesMatch) {
            matchCount++;
        } else {
            appendName(mismatchNames, "MediaDrm byte[]");
        }
        totalCount++;

        // ---- Country: profile country vs operator MCC-MNC country vs
        // SIM country iso vs locale vs timezone country vs GPS location
        // country vs proxy country (proxy only when a proxy is set).
        // One line, sub-results separated by " | ". A channel verdict of
        // MATCH needs every applicable sub-check to match; any MISMATCH
        // fails the channel; all-SKIP means SKIP. ----
        StringBuilder countryLine = new StringBuilder();
        boolean countryAnyMatch = false;
        boolean countryAnyMismatch = false;
        // Operator iso-country (gsm.* hook resolver).
        if (profileCountry == null) {
            countryLine.append("operator iso skipped (no profile country)");
        } else {
            String opIso = BActivityThread.fakeSystemProperty(
                    "gsm.operator.iso-country");
            if (eqIgnoreCase(opIso, profileCountry)) {
                countryLine.append("operator iso=").append(lower(opIso));
                countryAnyMatch = true;
            } else {
                countryLine.append("operator iso=").append(opIso == null
                        ? "(null)" : opIso).append(" (DIFFERS from profile ")
                        .append(profileCountry).append(")");
                countryAnyMismatch = true;
            }
        }
        // SIM operator iso-country (same resolver, W7).
        countryLine.append(" | sim operator iso ");
        if (profileCountry == null) {
            countryLine.append("skipped (no profile country)");
        } else {
            String simOpIso = BActivityThread.fakeSystemProperty(
                    "gsm.sim.operator.iso-country");
            if (eqIgnoreCase(simOpIso, profileCountry)) {
                countryLine.append("=").append(lower(simOpIso));
                countryAnyMatch = true;
            } else {
                countryLine.append("=").append(simOpIso == null
                        ? "(null)" : simOpIso).append(" (DIFFERS from profile ")
                        .append(profileCountry).append(")");
                countryAnyMismatch = true;
            }
        }
        // Operator numeric: the FULL code (MCC + "01"), not just the
        // prefix — and the resolver value against effectiveOperatorCode().
        // Both come from the same resolver, so this checks MCC + suffix,
        // not the hook install.
        countryLine.append(" | operator numeric ");
        if (profileCountry == null) {
            countryLine.append("skipped (no profile country)");
        } else {
            String mcc = VirtualUserSettings.mccForCountry(upper(profileCountry));
            String opCode = VirtualUserSettings.effectiveOperatorCode();
            String resolverNumeric = BActivityThread.fakeSystemProperty(
                    "gsm.operator.numeric");
            if (mcc == null) {
                countryLine.append("skipped (country outside MCC table)");
            } else if (opCode != null && opCode.equals(mcc + "01")
                    && eq(resolverNumeric, opCode)) {
                countryLine.append("=").append(opCode).append(" (MCC ").append(mcc)
                        .append(" + \"01\"; resolver == effectiveOperatorCode — same resolver, checks MCC + suffix only)");
                countryAnyMatch = true;
            } else {
                countryLine.append("=").append(opCode == null ? "(null)" : opCode)
                        .append(" (DIFFERS — expected ").append(mcc).append("01 for ")
                        .append(profileCountry)
                        .append("; resolver=")
                        .append(resolverNumeric == null ? "(null)" : resolverNumeric)
                        .append(")");
                countryAnyMismatch = true;
            }
        }
        // Operator alpha name (same resolver, same getter behind it).
        countryLine.append(" | operator alpha ");
        String alphaName = VirtualUserSettings.operatorAlphaName();
        if (alphaName == null || alphaName.isEmpty()) {
            countryLine.append("skipped (no operator name for this country)");
        } else {
            String opAlpha = BActivityThread.fakeSystemProperty("gsm.operator.alpha");
            if (eq(opAlpha, alphaName)) {
                countryLine.append("=").append(opAlpha)
                        .append(" (same getter via resolver)");
                countryAnyMatch = true;
            } else {
                countryLine.append("=").append(opAlpha == null ? "(null)" : opAlpha)
                        .append(" (DIFFERS from profile name ").append(alphaName).append(")");
                countryAnyMismatch = true;
            }
        }
        // SIM country iso.
        countryLine.append(" | SIM iso ");
        if (profileCountry == null) {
            countryLine.append("skipped (no profile country)");
        } else {
            String simIso = VirtualUserSettings.effectiveCountryIso();
            if (eqIgnoreCase(simIso, profileCountry)) {
                countryLine.append("=").append(lower(simIso));
                countryAnyMatch = true;
            } else {
                countryLine.append("=").append(simIso == null ? "(null)" : simIso)
                        .append(" (DIFFERS from profile ").append(profileCountry).append(")");
                countryAnyMismatch = true;
            }
        }
        // Locale (country part of the UA language token).
        countryLine.append(" | locale ");
        if (profileCountry == null) {
            countryLine.append("skipped (no profile country)");
        } else {
            String langCountry = parseUaLangCountry(ua);
            if (langCountry == null) {
                countryLine.append("skipped (UA language carries no country)");
            } else if (eqIgnoreCase(langCountry, profileCountry)) {
                countryLine.append("=").append(langCountry);
                countryAnyMatch = true;
            } else {
                countryLine.append("=").append(langCountry)
                        .append(" (DIFFERS from profile ").append(profileCountry).append(")");
                countryAnyMismatch = true;
            }
        }
        // Timezone country.
        countryLine.append(" | timezone ");
        if (profileCountry == null || timezoneId == null) {
            countryLine.append("skipped (no profile country / timezone)");
        } else if (VirtualUserSettings.timezoneMatchesCountry(
                timezoneId, profileCountry)) {
            countryLine.append("=").append(timezoneId).append(" (matches country)");
            countryAnyMatch = true;
        } else {
            countryLine.append("=").append(timezoneId)
                    .append(" (DIFFERS from country ").append(profileCountry).append(")");
            countryAnyMismatch = true;
        }
        // GPS location country (Patch 32 rule: CUSTOM is not a mismatch).
        countryLine.append(" | GPS ");
        if (profileCountry == null) {
            countryLine.append("skipped (no profile country)");
        } else {
            Double lat = VirtualUserSettings.effectiveLocationLatitude();
            Double lon = VirtualUserSettings.effectiveLocationLongitude();
            if (lat == null || lon == null) {
                countryLine.append("NO LOCATION (clone reports real GPS) — DIFFERS");
                countryAnyMismatch = true;
            } else {
                String locCountry = VirtualUserSettings.effectiveLocationCountry();
                if (locCountry == null) {
                    countryLine.append("CUSTOM (map-picked point — country unverifiable offline)");
                } else if (eqIgnoreCase(locCountry, profileCountry)) {
                    countryLine.append("=").append(locCountry);
                    countryAnyMatch = true;
                } else {
                    countryLine.append("=").append(locCountry)
                            .append(" (DIFFERS from profile ").append(profileCountry).append(")");
                    countryAnyMismatch = true;
                }
            }
        }
        // Proxy country — only when a proxy is set.
        countryLine.append(" | proxy ");
        if (!VirtualUserSettings.hasProxy()) {
            countryLine.append("skipped (no proxy set — public IP is real, see REAL line)");
        } else {
            String proxyCountry = VirtualUserSettings.effectiveProxyCountry();
            if (proxyCountry == null) {
                countryLine.append("skipped (proxy set, no proxy country recorded)");
            } else if (profileCountry == null) {
                countryLine.append("=").append(proxyCountry)
                        .append(" (no profile country to match)");
            } else if (eqIgnoreCase(proxyCountry, profileCountry)) {
                countryLine.append("=").append(proxyCountry);
                countryAnyMatch = true;
            } else {
                countryLine.append("=").append(proxyCountry)
                        .append(" (DIFFERS from profile ").append(profileCountry).append(")");
                countryAnyMismatch = true;
            }
        }
        out.append("Country: ");
        if (countryAnyMismatch) {
            out.append("MISMATCH");
            appendName(mismatchNames, "Country");
            totalCount++;
        } else if (countryAnyMatch) {
            out.append("MATCH");
            matchCount++;
            totalCount++;
        } else {
            out.append("SKIP");
            appendName(skipNames, "Country");
        }
        out.append(" — profile=").append(profileCountry == null
                ? "(none)" : profileCountry)
                .append(" | ").append(countryLine).append("\n");

        // ---- Network: DHCP / wlan0 IP vs profile, MAC vs profile. The
        // /sys wlan MAC is the same getter, so it agrees by
        // construction; the check is hook value vs stored-or-derived. ----
        String storedIp = VirtualUserSettings.getLocalIp();
        String expectedIp = storedIp != null
                ? storedIp
                : VirtualUserSettings.effectiveLocalIp(userId, null);
        String actualIp = VirtualUserSettings.effectiveLocalIp();
        String storedMac = VirtualUserSettings.getMacAddress();
        String expectedMac = storedMac != null
                ? storedMac
                : VirtualUserSettings.effectiveMacAddress(userId, null);
        String actualMac = VirtualUserSettings.effectiveMacAddress();
        boolean networkMatch = eq(actualIp, expectedIp) && eq(actualMac, expectedMac);
        out.append("Network: ").append(networkMatch ? "MATCH" : "MISMATCH")
                .append(" — DHCP/wlan0 IP=").append(actualIp)
                .append(storedIp != null ? " (from profile)" : " (auto per-user)")
                .append(" | MAC=").append(actualMac)
                .append(storedMac != null ? " (from profile)" : " (auto per-user)")
                .append(" | /sys wlan MAC=").append(actualMac).append(" (same getter)")
                .append("\n");
        if (networkMatch) {
            matchCount++;
        } else {
            appendName(mismatchNames, "Network");
        }
        totalCount++;

        // ---- Android ID: the holder-seeded value (stored profile value
        // when set, else the per-user MD5-derived 16 hex). One user
        // alone cannot prove "stored vs derived" (same getter both
        // ways) — the format check is here; per-user distinctness is
        // proven by the cross-user block in Diagnostics. ----
        String androidId = VirtualUserSettings.effectiveAndroidId();
        String storedAndroidId = VirtualUserSettings.getAndroidId();
        boolean androidIdMatch = isHex(androidId, 16);
        out.append("Android ID: ").append(androidIdMatch ? "MATCH" : "MISMATCH")
                .append(" — android_id=").append(androidId)
                .append(storedAndroidId != null ? " (from profile)" : " (auto per-user)")
                .append(" (16 hex: ").append(androidIdMatch ? "yes" : "NO")
                .append("; distinct per user — see cross-user block)")
                .append("\n");
        if (androidIdMatch) {
            matchCount++;
        } else {
            appendName(mismatchNames, "Android ID");
        }
        totalCount++;

        // ---- Wi-Fi SSID / BSSID: scan list non-empty, every BSSID a
        // valid MAC distinct from the others and from the Wi-Fi MAC,
        // saved SSID == scan[0] (or the stored SSID). ----
        List<String> scanSsids = VirtualUserSettings.fakeScanSsids();
        String savedSsid = VirtualUserSettings.fakeSavedSsid();
        String storedSsid = VirtualUserSettings.getSsid();
        boolean ssidOk = scanSsids != null && !scanSsids.isEmpty();
        boolean bssidOk = ssidOk;
        StringBuilder bssidDetail = new StringBuilder();
        if (ssidOk) {
            Set<String> seenBssid = new HashSet<>();
            for (int i = 0; i < scanSsids.size(); i++) {
                String bssid = VirtualUserSettings.fakeScanBssid(i);
                if (!isMac(bssid) || eqIgnoreCase(bssid, actualMac)
                        || !seenBssid.add(lower(bssid))) {
                    bssidOk = false;
                }
                if (bssidDetail.length() > 0) {
                    bssidDetail.append(", ");
                }
                bssidDetail.append(scanSsids.get(i)).append(" (")
                        .append(bssid == null ? "(null)" : bssid).append(")");
            }
        }
        boolean savedOk = !ssidOk || savedSsid == null || savedSsid.isEmpty()
                || eq(savedSsid, scanSsids.get(0))
                || eq(savedSsid, storedSsid);
        boolean wifiScanMatch = ssidOk && bssidOk && savedOk;
        out.append("Wi-Fi scan: ").append(wifiScanMatch ? "MATCH" : "MISMATCH")
                .append(" — ").append(bssidDetail)
                .append(" | saved=")
                .append(savedSsid == null || savedSsid.isEmpty() ? "(none)" : savedSsid)
                .append(savedOk ? " (== scan[0] or stored SSID)" : " (DIFFERS from scan[0])")
                .append(" (BSSIDs valid MAC, distinct from each other and from Wi-Fi MAC: ")
                .append(bssidOk ? "yes" : "NO").append(")")
                .append("\n");
        if (wifiScanMatch) {
            matchCount++;
        } else {
            appendName(mismatchNames, "Wi-Fi scan");
        }
        totalCount++;

        // ---- Bluetooth: bonded name non-empty, bonded address a valid
        // MAC distinct from the Wi-Fi MAC and every scan BSSID (the
        // getter itself avoids those clashes). Patch 113: the name is
        // now also DELIVERED clone-side — IBluetoothProxy answers
        // getRemoteName/getRemoteAlias for the fake bonded address
        // with fakeBondedBtName() (BluetoothDevice.getName()/
        // getAlias() delegate to those service methods; the device
        // object itself carries only its address), plus a
        // best-effort reflection write of any OEM name field on the
        // fabricated device. This block still only recomputes the
        // getter values in Diagnostics; it does not read the name
        // back from a clone (proof is the Hook audit
        // getRemoteName PROFILE line at clone runtime). The adapter
        // address the hook returns is the Android placeholder
        // 02:00:00:00:00:00 — asserted here as a constant, never
        // MATCH. ----
        String btName = VirtualUserSettings.fakeBondedBtName();
        String btAddress = VirtualUserSettings.fakeBondedBtAddress();
        boolean btAddrOk = isMac(btAddress) && !eqIgnoreCase(btAddress, actualMac);
        if (btAddrOk && scanSsids != null) {
            for (int i = 0; i < scanSsids.size(); i++) {
                if (eqIgnoreCase(btAddress, VirtualUserSettings.fakeScanBssid(i))) {
                    btAddrOk = false;
                }
            }
        }
        boolean btMatch = btName != null && !btName.isEmpty() && btAddrOk;
        out.append("Bluetooth: ").append(btMatch ? "MATCH" : "MISMATCH")
                .append(" — bonded=")
                .append(btName == null || btName.isEmpty() ? "(unnamed)" : btName)
                .append(" (").append(btAddress == null ? "(null)" : btAddress).append(")")
                .append(" (valid MAC, distinct from Wi-Fi MAC and scan BSSIDs: ")
                .append(btAddrOk ? "yes" : "NO")
                .append(") (name delivered clone-side via getRemoteName/getRemoteAlias hooks, not read back here) | adapter address ")
                .append(Patch126Profile.bluetoothMac())
                .append(" (profile Wi-Fi MAC + 1, changes with the profile; derived, not read back from a clone)")
                .append("\n");
        if (btMatch) {
            matchCount++;
        } else {
            appendName(mismatchNames, "Bluetooth");
        }
        totalCount++;

        // ---- Camera: characteristics model vs profile model (Patch 32
        // table). No table row means the hooks pass the real
        // characteristics through — REAL, not a pass. ----
        VirtualUserSettings.CameraSpec rear =
                VirtualUserSettings.cameraSpecForModel(model, true);
        VirtualUserSettings.CameraSpec front =
                VirtualUserSettings.cameraSpecForModel(model, false);
        out.append("Camera: ");
        if (rear != null && front != null) {
            // Internal consistency of the CameraSpec rows — NOT a
            // read-back of CameraCharacteristics.get() (no read-back
            // path exists from Diagnostics): pixel array vs MP,
            // sensor-size ratio, focal/aperture/min-focus sanity;
            // OIS {0,1} iff rear OIS, flash rear-only, from the same
            // fields (see the 12-key rules in CHANGES_BN.md).
            String rearProblem = cameraSpecProblem(rear);
            String frontProblem = cameraSpecProblem(front);
            if (rearProblem == null && frontProblem == null) {
                out.append("MATCH — characteristics model=").append(model)
                        .append(" (rear ").append(rear.mp).append(" MP, front ")
                        .append(front.mp).append(" MP; pixelW x pixelH ~= MP x 10^6, sensor 0.8/0.6 ratio, focal/aperture/minFocus sane; OIS {0,1} iff rear OIS, flash rear-only — CameraSpec internal consistency, not a get() read-back)");
                matchCount++;
                totalCount++;
            } else {
                out.append("MISMATCH — characteristics model=").append(model)
                        .append(" (rear: ").append(rearProblem == null ? "ok" : rearProblem)
                        .append("; front: ").append(frontProblem == null ? "ok" : frontProblem)
                        .append(")");
                appendName(mismatchNames, "Camera");
                totalCount++;
            }
        } else {
            out.append("REAL — no camera row for model ").append(model)
                    .append(": characteristics pass through real (see NOT_DONE)");
            appendName(realNames, "Camera characteristics");
        }
        out.append("\n");
        // Keys the Patch 32 hook never fakes — always the real phone's.
        out.append("REAL — Camera unfaked keys: SCALER_STREAM_CONFIGURATION_MAP, SENSOR_ORIENTATION, ultrawide/telephoto stay real (Patch 32 NOT_DONE — no constructor / no published per-model values / not in table). Never MATCH.\n");
        appendName(realNames, "Camera unfaked keys");

        // ---- Microphone: generic builtin-mic identity vs the hook's
        // fake (Patch 32 hook, Patch 39 block). The faked identity is
        // model-independent — the same five generic values on every
        // phone — so there is no per-model table row to compare
        // against, and no read-back path exists from the host
        // Diagnostics process (see microphoneIdentityProblem).
        // Internal consistency of the fake identity itself, not a
        // MicrophoneInfo.get() read-back. ----
        out.append("Microphone: ");
        String micProblem = microphoneIdentityProblem();
        if (micProblem == null) {
            out.append("MATCH — builtin-mic identity (description \"Built-in Microphone\", address \"\", type TYPE_BUILTIN_MIC, location LOCATION_MAINBODY, output sample rate 48000 — generic values, same on every phone; hook constants read back by reflection, inline install() literals asserted — internal consistency of the fake identity, not a MicrophoneInfo.get() read-back)");
            matchCount++;
            totalCount++;
        } else {
            out.append("MISMATCH — builtin-mic identity (").append(micProblem).append(")");
            appendName(mismatchNames, "Microphone");
            totalCount++;
        }
        out.append("\n");
        // Paths the Patch 32 hook never fakes — always the real phone's.
        out.append("REAL — Microphone unfaked paths: getMicrophones() list stays real (no public MicrophoneInfo constructor), frequency response / orientation, getId()/getGroup()/index, non-builtin (Bluetooth/USB) mics pass through real. Sensitivity / SPL / directionality / position answer generic builtin values since Patch 111. Never MATCH.\n");
        appendName(realNames, "Microphone unfaked paths");

        // ---- Sensors: roster rules vs the profile model (Patch 35
        // table) + seeded motion-model plausibility. No table row
        // means the hooks pass the real sensors through — REAL, not
        // a pass. This is table-internal consistency + a check that
        // the seeded model outputs physically plausible values at
        // one fixed timestamp — NOT a read-back of what a clone's
        // SensorManager returns (no read-back path exists from the
        // host Diagnostics process). Install proof is the Hook
        // audit's Pine.SensorManager.* PROFILE lines at clone
        // runtime. ----
        List<VirtualUserSettings.SensorSpec> sensorSpecs =
                VirtualUserSettings.sensorSpecsForModel(model);
        out.append("Sensors: ");
        if (sensorSpecs == null) {
            out.append("REAL — no sensor row for model ").append(model)
                    .append(": sensors pass through real (see NOT_DONE)\n");
            appendName(realNames, "Sensors");
        } else {
            String sensorProblem =
                    sensorRosterProblem(sensorSpecs, model);
            String sensorValueProblem = sensorValuesProblem();
            if (sensorProblem == null && sensorValueProblem == null) {
                out.append("MATCH — roster model=").append(model)
                        .append(" (").append(sensorSpecs.size())
                        .append(" sensors; barometer only on Pixel 7a / S23, "
                                + "Y17s gyro virtual, no duplicate types, "
                                + "all maxRange/resolution > 0; seeded values "
                                + "deterministic per user, |accel| ~ 9.8, "
                                + "|gyro| < 0.5, |RV quaternion| ~ 1, "
                                + "light in indoor band — SENSOR_TABLE internal "
                                + "consistency + motion-model plausibility, not "
                                + "a SensorManager read-back)\n");
                matchCount++;
                totalCount++;
            } else {
                out.append("MISMATCH — roster model=").append(model)
                        .append(" (roster: ")
                        .append(sensorProblem == null ? "ok" : sensorProblem)
                        .append("; values: ")
                        .append(sensorValueProblem == null
                                ? "ok" : sensorValueProblem)
                        .append(")\n");
                appendName(mismatchNames, "Sensors");
                totalCount++;
            }
        }
        // Sensor paths this patch never fakes — always the real phone's.
        out.append("REAL — Sensor unfaked paths: NDK ASensorManager / SensorDirectChannel and HAL reads, calibration-fingerprint synthesis (gain/offset/bias), step-counter values (cumulative counts pass through real), synthetic events for hardware the host phone lacks. Never MATCH.\n");
        appendName(realNames, "Sensor unfaked paths");

        // ---- SIM/sub: sub ids vs profile (1 + userId rule), SIM serial
        // recomputed from the IMSI ("89" + imsi[0:15] + "01", same rule
        // as effectiveSimSerial), and the slot/phone/state constants
        // asserted (0 / 0 / SIM_STATE_READY = 5). ----
        int subId = VirtualUserSettings.fakeSubscriptionId();
        String actualSerial = VirtualUserSettings.effectiveSimSerial();
        String expectedSerial = recomputeSimSerial(userId,
                VirtualUserSettings.getImsi(), profileCountry);
        boolean serialOk = expectedSerial != null && eq(actualSerial, expectedSerial);
        boolean slotOk = VirtualUserSettings.fakeSlotIndex() == 0
                && VirtualUserSettings.fakePhoneId() == 0
                && VirtualUserSettings.fakeSimState() == 5;
        boolean subMatch = subId == 1 + userId && serialOk && slotOk;
        out.append("SIM/sub: ").append(subMatch ? "MATCH" : "MISMATCH")
                .append(" — sub id=").append(subId)
                .append(" (1+userId rule) | slot=").append(VirtualUserSettings.fakeSlotIndex())
                .append(", phoneId=").append(VirtualUserSettings.fakePhoneId())
                .append(", SIM_STATE=").append(VirtualUserSettings.fakeSimState())
                .append(" (expected 0/0/5) | SIM serial=").append(actualSerial)
                .append(" (recomputed \"89\"+imsi[0:15]+\"01\" = ")
                .append(expectedSerial == null ? "(cannot recompute)" : expectedSerial)
                .append(")")
                .append("\n");
        if (subMatch) {
            matchCount++;
        } else {
            appendName(mismatchNames, "SIM/sub");
        }
        totalCount++;

        // ---- Install time: per installed package, firstInstallTime
        // must be set and never after lastUpdateTime (stored pair wins;
        // legacy states migrate to host-install-time + 1h x userId,
        // Patch 28). Read through BlackBoxCore.getBPackageManager() —
        // callable from Bcore (BlackBoxCore is a Bcore class, the call
        // is public static, and LogsActivity already makes the same
        // call from this same host Diagnostics process), so no
        // LogsActivity detour is needed. ----
        out.append("Install time: ");
        try {
            List<InstalledPackage> installed = BlackBoxCore.getBPackageManager()
                    .getInstalledPackagesAsUser(userId);
            if (installed == null || installed.isEmpty()) {
                out.append("SKIP — no packages installed for this user");
                appendName(skipNames, "Install time");
            } else {
                int checked = 0;
                int bad = 0;
                int unreadable = 0;
                StringBuilder badNames = new StringBuilder();
                for (InstalledPackage pkg : installed) {
                    try {
                        PackageInfo pi = pkg.getPackageInfo();
                        if (pi == null) {
                            unreadable++;
                            continue;
                        }
                        checked++;
                        long first = pi.firstInstallTime;
                        long last = pi.lastUpdateTime;
                        if (!(first > 0 && first <= last)) {
                            bad++;
                            if (badNames.length() > 0) {
                                badNames.append(", ");
                            }
                            badNames.append(pkg.packageName)
                                    .append(" (first=").append(first)
                                    .append(", last=").append(last).append(")");
                        }
                    } catch (Throwable ignored) {
                        unreadable++;
                    }
                }
                if (checked == 0) {
                    out.append("SKIP — no package install time could be read (")
                            .append(unreadable).append(" unreadable)");
                    appendName(skipNames, "Install time");
                } else if (bad == 0) {
                    out.append("MATCH — ").append(checked)
                            .append(" package(s): every firstInstallTime > 0 and <= lastUpdateTime");
                    if (unreadable > 0) {
                        out.append(" (").append(unreadable).append(" unreadable, not counted)");
                    }
                    out.append(" (per-user spacing across users — see cross-user block)");
                    matchCount++;
                    totalCount++;
                } else {
                    out.append("MISMATCH — ").append(bad).append(" of ")
                            .append(checked).append(" package(s): ").append(badNames);
                    appendName(mismatchNames, "Install time");
                    totalCount++;
                }
            }
        } catch (Throwable e) {
            out.append("UNVERIFIED — install times could not be read: ").append(e);
            appendName(unverifiedNames, "Install time");
        }
        out.append("\n");

        // ---- Accounts: INFO only, never counted in MATCH. Count +
        // distinct types only — account NAMES are never printed (same
        // rule as the Identity view). No expected value exists: accounts
        // are created at runtime by apps, not from the profile. The
        // per-user file accounts-<userId>.conf existing (or not, when
        // the user has no accounts) is normal either way, never a
        // mismatch. ----
        out.append("Accounts (INFO — not counted): ");
        try {
            Account[] accounts = BAccountManagerService.get()
                    .getAccounts(userId, BlackBoxCore.getHostPkg());
            File conf = BEnvironment.getAccountsConf(userId);
            int count = accounts == null ? 0 : accounts.length;
            out.append(count).append(" account(s)");
            if (count > 0) {
                Set<String> types = new HashSet<>();
                for (Account account : accounts) {
                    if (account != null && account.type != null) {
                        types.add(account.type);
                    }
                }
                List<String> sortedTypes = new ArrayList<>(types);
                Collections.sort(sortedTypes);
                out.append(" — types: ");
                for (int i = 0; i < sortedTypes.size(); i++) {
                    if (i > 0) {
                        out.append(", ");
                    }
                    out.append(sortedTypes.get(i));
                }
            }
            out.append(" (per-user file accounts-").append(userId)
                    .append(".conf ").append(conf.exists() ? "exists" : "absent")
                    .append("; names never shown)");
        } catch (Throwable e) {
            out.append("(unavailable: ").append(e).append(")");
        }
        out.append("\n");

        // ---- Installer: UNVERIFIED, never MATCH. The clone PMS proxy
        // always returns "com.android.vending" (GetInstallerPackageName
        // / GetInstallSourceInfo); there is no clean read-back from
        // Diagnostics — the host PMS would return the real installer.
        // Proven only by the Hook audit / clone runtime. ----
        out.append("UNVERIFIED — Installer: expected com.android.vending (clone PMS proxy constant; host check cannot read it back — clone-side evidence is the getInstallerPackageName PROFILE line in this export's Hook audit (first-seen/source-change; LiveTrace repeats only while tracing was on); absence of that line does not prove the app never asked).\n");
        appendName(unverifiedNames, "Installer");

        // ---- Build.* static fields (Patch 34): MEASURED, field by
        // field, against the same effective* getters BuildFields
        // writes — but only in a process where BuildFields.apply()
        // has run. apply() runs only in clone processes
        // (BActivityThread.handleBindApplication, after
        // applyUserProfile, before makeApplication); Diagnostics
        // runs in the host process, where apply() never runs — so
        // this block reports NOT APPLIED there. That is the expected
        // outcome, not a failure of the patch: the host process
        // still holds the real phone's Build fields, and no
        // Diagnostics read can reach into a clone process to see
        // its overwritten copy. Proof of the write is the Hook
        // audit Build.* PROFILE/REAL lines at clone runtime, and an
        // app inside a clone reading Build.MODEL directly. ----
        Class<?> buildFields = buildFieldsClass();
        if (buildFields == null) {
            out.append("NOT APPLIED — Build.* static fields: the BuildFields module is not present in this build (Patch 34 not installed); the fields hold the real phone values (live MODEL=")
                    .append(Build.MODEL).append(" vs profile ").append(model).append(")\n");
            appendName(realNames, "Build.* fields");
        } else if (!buildFieldsIsApplied(buildFields)) {
            out.append("NOT APPLIED — Build.* static fields: BuildFields.apply() has not run in this process. Diagnostics runs in the host process; apply() runs only in clone processes (after applyUserProfile, before makeApplication), so the live MODEL shown here is the REAL phone's, for reference only — not a pass, not a failure of the patch (live MODEL=")
                    .append(Build.MODEL).append(" vs profile ").append(model)
                    .append("; the profile values a clone would get are on the Identity lines). Proof needs a clone-side read: Hook audit Build.* PROFILE/REAL lines, or an app inside a clone reading Build.MODEL directly.\n");
            appendName(realNames, "Build.* fields (host process only)");
        } else {
            LinkedHashMap<String, String> expected = expectedBuildFields();
            Map<String, String> results = buildFieldsResults(buildFields);
            int buildFieldsMatch = 0;
            int buildComparable = 0;
            StringBuilder buildRealNames = new StringBuilder();
            StringBuilder buildInfo = new StringBuilder();
            for (Map.Entry<String, String> entry : expected.entrySet()) {
                String fieldName = entry.getKey();
                String profileValue = entry.getValue();
                String liveValue = liveBuildField(fieldName);
                String status = results == null ? null : results.get(fieldName);
                if (profileValue == null || liveValue == null
                        || liveValue.startsWith("(unreadable")) {
                    // No persona-table value (unknown model / version:
                    // BuildFields leaves the field unwritten), or the
                    // field cannot be read back on this runtime (SOC_*
                    // below Android 12). INFO only — never a MATCH,
                    // never counted as a failed write.
                    if (buildInfo.length() > 0) {
                        buildInfo.append("; ");
                    }
                    buildInfo.append(fieldName);
                    if (profileValue == null) {
                        buildInfo.append(" NO SOURCE (live=").append(liveValue)
                                .append(", BuildFields=")
                                .append(status == null ? "?" : status).append(")");
                    } else {
                        buildInfo.append(" UNREADABLE (profile=").append(profileValue)
                                .append(", BuildFields=")
                                .append(status == null ? "?" : status).append(")");
                    }
                    continue;
                }
                buildComparable++;
                if (eq(liveValue, profileValue)) {
                    buildFieldsMatch++;
                    if (status != null && "REAL".equals(status)) {
                        // Same value by coincidence: the write failed
                        // but the real phone happens to hold the
                        // profile value. Still a MATCH by the value
                        // rule — the coincidence is noted, not hidden.
                        if (buildInfo.length() > 0) {
                            buildInfo.append("; ");
                        }
                        buildInfo.append(fieldName)
                                .append(" MATCH by coincidence (BuildFields reports REAL)");
                    }
                } else {
                    if (buildRealNames.length() > 0) {
                        buildRealNames.append(", ");
                    }
                    buildRealNames.append(fieldName);
                    if (buildInfo.length() > 0) {
                        buildInfo.append("; ");
                    }
                    buildInfo.append(fieldName).append(" REAL (live=")
                            .append(liveValue).append(", profile=")
                            .append(profileValue);
                    if (status != null && "PROFILE".equals(status)) {
                        buildInfo.append(" — BuildFields reports success but the live value differs (field reverted / re-read after apply?)");
                    }
                    buildInfo.append(")");
                }
            }
            if (buildRealNames.length() == 0) {
                out.append("MATCH — Build.* static fields: ")
                        .append(buildFieldsMatch).append("/").append(buildComparable)
                        .append(" comparable fields equal the profile");
                if (buildInfo.length() > 0) {
                    out.append(" (").append(buildInfo).append(")");
                }
                out.append(". MATCH only proves the Java field in this process equals the persona row — it does NOT prove native code / system_server / earlier caches see the fake value.\n");
                matchCount++;
                totalCount++;
            } else {
                out.append("REAL — Build.* static fields: ")
                        .append(buildFieldsMatch).append("/").append(buildComparable)
                        .append(" comparable fields match the profile; REAL: ")
                        .append(buildRealNames);
                if (buildInfo.length() > 0) {
                    out.append(" (").append(buildInfo).append(")");
                }
                out.append(". MATCH only proves the Java field in this process equals the persona row — it does NOT prove native code / system_server / earlier caches see the fake value.\n");
                appendName(realNames, "Build.* fields");
            }
        }
        // ---- Firebase ID / GAID (Patch 111 item 7 text fix):
        // hooks DO exist (FID Patch 72/73, GAID Patch 71/85 —
        // per-user stored or derived values inside clones), but
        // Diagnostics runs in the host process and cannot read
        // the clone-side values back, so they are UNVERIFIED
        // here, never MATCH and no longer falsely REAL. Proof is
        // the HookHealth fake.FirebaseHook / GAID rows plus the
        // Hook audit lines at clone runtime. Public IP stays
        // REAL (no hook changes the egress IP). ----
        out.append("UNVERIFIED — Firebase Installation ID: per-user hook exists (Patch 72/73, stored profile value or derived); host check cannot recompute it — clone-side evidence is first-serve only: the Patch72.Firebase served LiveTrace line is written on the first serve of each distinct value and only while LiveTrace tracing was on, and the HookHealth fake.FirebaseId row records first serve / value change (per-process, last writer wins). Absence of a served line does NOT prove the app never asked or does not bundle the class.\n");
        appendName(unverifiedNames, "Firebase ID");
        out.append("UNVERIFIED — Advertising ID (GAID): per-user hook exists (Patch 71/85, stored profile value or derived); host check cannot recompute it — clone-side evidence is first-serve only: the Patch71.Gaid served LiveTrace line is written on the first serve of each distinct value and only while LiveTrace tracing was on, and the HookHealth fake.GaidId row records first serve / value change. Absence of a served line does NOT prove the app never asked or does not bundle the class. FCM token / Analytics app-instance ID (Patch 110) likewise first-seen only: Pine.FirebaseMessaging.getToken / Pine.FirebaseAnalytics.getAppInstanceId Hook-audit lines are first-seen/source-change (LiveTrace repeats only while tracing is on), and the legacy FirebaseInstanceId.getToken path serves the same fake token with NO recording at all.\n");
        appendName(unverifiedNames, "GAID");
        out.append("REAL — Public IP: no hook changes the egress IP; real when no proxy/VPN is set (see NOT_DONE). Not measured in Diagnostics — Diagnostics cannot see the server-side IP.\n");
        appendName(realNames, "Public IP");
        // Patch 125: DNS and routes are mixed by design and
        // must not hide inside a MATCH count. DNS servers stay
        // real for working resolution, with the profile gateway
        // appended after the profile loads. Before load the DNS
        // list is real only. Route destinations stay real with
        // a profile gateway.
        out.append("REAL/BY_DESIGN — DNS: dns=real-early before profile load (REAL), dns=real+gw after load (BY_DESIGN, real servers first, profile gateway appended); routes=real destinations with profile gateway (BY_DESIGN). Never MATCH.\n");
        appendName(realNames, "DNS real servers");

        // ---- UNVERIFIED (never MATCH). ----
        out.append("UNVERIFIED — WebView proxy rule order: the {schemeFilter, url} pair order comes from webkit code reading; no read-back getter exists at the boundary (Patch 31 gap). Only a phone egress-IP test proves it.\n");
        appendName(unverifiedNames, "WebView proxy rule order");
        out.append("UNVERIFIED — Client Hints applied to a real WebView: the metadata values above are derived from the same getters, but whether a real WebView carries them is proven only by the Hook audit WebView.UserAgentMetadata PROFILE line at clone runtime.\n");
        appendName(unverifiedNames, "Client Hints application");
        out.append("UNVERIFIED — /proc + /sys redirect install: the fake contents above are what clone start WRITES; install proof is in this same export — Hook audit IOCore.addRedirect PROFILE lines, ProfileFakeCheck PROFILE rows and NATIVE-REDIRECTED LiveTrace reads (early Chromium reads before install can still show NATIVE-REAL).\n");
        appendName(unverifiedNames, "/proc+sys redirect install");

        // ---- Per-user summary. ----
        // Patch 125: the count is derived only. Most channels
        // recompute the same effective getters the hooks use,
        // so MATCH proves internal agreement, not a clone side
        // read back and not server acceptance.
        out.append("Persona summary note: the MATCH count below is a derived-only count (same effective getters, not a clone read-back).\n");
        out.append("Persona: ").append(matchCount).append("/").append(totalCount)
                .append(" MATCH (derived-only)");
        if (mismatchNames.length() > 0) {
            out.append(" — MISMATCH in: ").append(mismatchNames);
        }
        if (skipNames.length() > 0) {
            out.append(" — SKIP: ").append(skipNames);
        }
        if (realNames.length() > 0) {
            out.append(" — REAL: ").append(realNames);
        }
        if (unverifiedNames.length() > 0) {
            out.append(" — UNVERIFIED: ").append(unverifiedNames);
        }
        out.append("\n");
    }

    private static void appendName(StringBuilder names, String name) {
        if (names.length() > 0) {
            names.append(", ");
        }
        names.append(name);
    }
}
