package top.niunaijun.blackbox.app;

import android.os.Build;
import android.util.Log;

import java.lang.reflect.Field;
import java.util.LinkedHashMap;
import java.util.Map;

import top.niunaijun.blackbox.core.NativeCore;

/**
 * Patch 34: overwrite the per-process copy of {@code android.os.Build}
 * static fields with the virtual user's persona values, so a clone that
 * reads Build.MODEL / BRAND / FINGERPRINT / VERSION.* directly sees the
 * fake device, not the real phone.
 *
 * Technique (research report, Spoofgalaxy HookEntry.kt read verbatim):
 * {@code Build.class.getDeclaredField(name)} → {@code setAccessible(true)}
 * → {@code field.set(null, value)} (or {@code setInt} for SDK_INT).
 * Plain {@code java.lang.reflect} only — no Xposed import, no new
 * dependency. No final-modifier stripping (the canonical example does
 * none — it relies on ART's {@code Field.set} accepting the write once
 * accessible), no write to SERIAL (Android 10+ needs
 * READ_PRIVILEGED_PHONE_STATE; the serial is already covered by
 * getSerialForPackage / effectiveSerial + the /sys serial files), and
 * {@code Build.getSerial()} is never touched.
 *
 * Timing: {@code apply()} runs in {@code BActivityThread.handleBindApplication}
 * AFTER {@code onBeforeCreateApplication} returns — that call dispatches
 * the AppLifecycleCallbacks, and the BlackBoxLoader callback runs
 * {@code applyUserProfile} inside it, so VirtualUserSettings is populated
 * by then — and BEFORE {@code makeApplication} loads the clone's code
 * (an app static initialiser that copies Build.MODEL would otherwise keep
 * the real value). It mutates this process's copy only, like the
 * Spoofgalaxy hook: another process, system_server, or a native reader
 * of ro.* never sees it (the ro.* hooks cover the property path).
 *
 * Fail-open, per field: each field is written in its own try/catch, so
 * one failure never aborts the rest and never crashes the clone — a
 * field that cannot be written keeps the real value and is recorded
 * REAL. When reflection fails, the JNI fallback below is tried for
 * that field (NativeCore.setBuildField / setBuildIntField — JNI
 * SetStaticObjectField / SetStaticIntField, which bypass the Java
 * final-field check ART applies to Field.set).
 *
 * Android 15/16: UNVERIFIED whether Field.set on a static final field
 * still succeeds on ART 15/16 (the research found no test of this exact
 * code on 15/16; the JNI fallback is the unproven second chance, not a
 * guarantee). The Hook audit lines are the phone proof: every field
 * records PROFILE or REAL, so a Diagnostics export shows exactly which
 * fields the write won on this phone.
 *
 * Values come from VirtualUserSettings' effective* getters — the same
 * single source of truth the ro.* hooks and the WebView UA use — so
 * Build.MODEL == ro.product.model == the UA model, Build.FINGERPRINT
 * == ro.build.fingerprint, Build.ID == ro.build.id, and
 * Build.VERSION.RELEASE / SDK_INT match the table's Android version.
 */
public final class BuildFields {

    private static final String TAG = "BuildFields";

    /** Hook-audit preview cap (same as HookAudit.PREVIEW_MAX). */
    private static final int PREVIEW_MAX = 48;

    /** True once apply() has run in this process (even if every field failed). */
    private static volatile boolean sApplied = false;

    /** Last apply() run: field name -> "PROFILE" or "REAL", insertion-ordered. */
    private static final LinkedHashMap<String, String> sResults =
            new LinkedHashMap<String, String>();

    private BuildFields() {
    }

    /** One field to write: name, owner class, and its value. */
    private static final class Spec {
        final String name;
        final Class<?> owner;
        final String stringValue;
        final Integer intValue;
        // Patch 110: non-String/non-int values (Long TIME,
        // String[] SUPPORTED_ABIS family). Null for the older kinds.
        final Object objectValue;

        Spec(String name, Class<?> owner, String stringValue) {
            this.name = name;
            this.owner = owner;
            this.stringValue = stringValue;
            this.intValue = null;
            this.objectValue = null;
        }

        Spec(String name, Class<?> owner, int intValue) {
            this.name = name;
            this.owner = owner;
            this.stringValue = null;
            this.intValue = Integer.valueOf(intValue);
            this.objectValue = null;
        }

        Spec(String name, Class<?> owner, Object objectValue) {
            this.name = name;
            this.owner = owner;
            this.stringValue = null;
            this.intValue = null;
            this.objectValue = objectValue;
        }

        boolean isInt() {
            return intValue != null;
        }

        boolean hasValue() {
            return stringValue != null || intValue != null
                    || objectValue != null;
        }

        String displayValue() {
            if (isInt()) {
                return String.valueOf(intValue.intValue());
            }
            if (objectValue instanceof String[]) {
                StringBuilder sb = new StringBuilder();
                String[] arr = (String[]) objectValue;
                for (int i = 0; i < arr.length; i++) {
                    if (i > 0) {
                        sb.append(',');
                    }
                    sb.append(arr[i]);
                }
                return sb.toString();
            }
            if (objectValue != null) {
                return String.valueOf(objectValue);
            }
            return stringValue;
        }
    }

    /**
     * Overwrite every Build static field this patch covers with the
     * current virtual user's persona values. Never throws. Safe to
     * call twice (a second run simply rewrites the same values);
     * {@link #isApplied()} and {@link #getFieldResults()} describe
     * the last run.
     */
    public static void apply() {
        LinkedHashMap<String, String> results = new LinkedHashMap<String, String>();
        try {
            for (Spec spec : specs()) {
                if (!spec.hasValue()) {
                    // No value for this field (e.g. BOARD for a
                    // hand-typed model outside the table): leave the
                    // real value, never invent one.
                    record(results, spec.name, "REAL", "NO_VALUE unknown model - real field remains");
                    continue;
                }
                writeField(results, spec);
            }
        } catch (Throwable e) {
            // The spec list itself must never kill the clone start.
            Log.e(TAG, "BuildFields.apply failed", e);
        }
        synchronized (sResults) {
            sResults.clear();
            sResults.putAll(results);
        }
        sApplied = true;
    }

    /** True once apply() has run in this process. */
    public static boolean isApplied() {
        return sApplied;
    }

    /**
     * Field name -> "PROFILE" or "REAL" for the last apply() run,
     * insertion-ordered (the field order of {@link #specs()}).
     * A copy: callers cannot mutate the stored results.
     */
    public static Map<String, String> getFieldResults() {
        synchronized (sResults) {
            return new LinkedHashMap<String, String>(sResults);
        }
    }

    /**
     * The fields, in write order, with the persona value each one
     * takes. Every value is resolved here, once, from
     * VirtualUserSettings — apply() must run after applyUserProfile,
     * or every getter returns the user-0 derived values instead of
     * this user's. SOC_MODEL / SOC_MANUFACTURER exist only on
     * Android 12+: they are named ONLY by the string literals below
     * (passed to getDeclaredField), never by a direct reference, so
     * this file still compiles against the SDK 28 stubs.
     */
    private static Spec[] specs() {
        Class<?> build = Build.class;
        Class<?> version = Build.VERSION.class;
        return new Spec[]{
            new Spec("BRAND", build, VirtualUserSettings.effectiveBrand()),
            new Spec("MANUFACTURER", build, VirtualUserSettings.effectiveManufacturer()),
            new Spec("DEVICE", build, VirtualUserSettings.effectiveDevice()),
            new Spec("PRODUCT", build, VirtualUserSettings.effectiveProductName()),
            new Spec("MODEL", build, VirtualUserSettings.effectiveModel()),
            new Spec("FINGERPRINT", build, VirtualUserSettings.effectiveFingerprint()),
            new Spec("BOARD", build, VirtualUserSettings.effectiveBoard()),
            new Spec("HARDWARE", build, VirtualUserSettings.effectiveHardware()),
            new Spec("DISPLAY", build, VirtualUserSettings.effectiveDisplay()),
            new Spec("ID", build, VirtualUserSettings.effectiveBuildId()),
            new Spec("TAGS", build, VirtualUserSettings.effectiveBuildTags()),
            new Spec("TYPE", build, VirtualUserSettings.effectiveBuildType()),
            new Spec("USER", build, VirtualUserSettings.effectiveBuildUser()),
            new Spec("HOST", build, VirtualUserSettings.effectiveBuildHost()),
            new Spec("RELEASE", version, VirtualUserSettings.effectiveAndroidVersion()),
            new Spec("INCREMENTAL", version, VirtualUserSettings.effectiveIncremental()),
            new Spec("SDK_INT", version, sdkIntOrNull()),
            new Spec("CODENAME", version, "REL"),
            // Android 12+ only — string literal, reflection by name.
            new Spec("SOC_MODEL", build, VirtualUserSettings.effectiveSocModel()),
            new Spec("SOC_MANUFACTURER", build, VirtualUserSettings.effectiveSocManufacturer()),
            // Patch 110 item 2: the remaining identity fields.
            // BOOTLOADER/SECURITY_PATCH come from the profile table
            // (null for an unknown model -> field skipped, REAL);
            // BASE_OS is "" on retail builds; TIME derives from the
            // security-patch date; the ABI family is arm64 for every
            // table model. CPU_ABI/CPU_ABI2 ride along so the ABI
            // story can never contradict SUPPORTED_ABIS.
            new Spec("BOOTLOADER", build, VirtualUserSettings.effectiveBootloader()),
            new Spec("CPU_ABI", build, "arm64-v8a"),
            new Spec("CPU_ABI2", build, "armeabi-v7a"),
            new Spec("SECURITY_PATCH", version, VirtualUserSettings.effectiveSecurityPatch()),
            new Spec("BASE_OS", version, VirtualUserSettings.effectiveBaseOs()),
            new Spec("TIME", build, (Object) VirtualUserSettings.effectiveBuildTime()),
            new Spec("SUPPORTED_ABIS", build, (Object) VirtualUserSettings.effectiveSupportedAbis()),
            new Spec("SUPPORTED_32_BIT_ABIS", build, (Object) VirtualUserSettings.effectiveSupported32BitAbis()),
            new Spec("SUPPORTED_64_BIT_ABIS", build, (Object) VirtualUserSettings.effectiveSupported64BitAbis())
        };
    }

    /** SDK_INT as an int, or -1 when the version has no known level (writeField skips -1). */
    private static int sdkIntOrNull() {
        Integer sdk = VirtualUserSettings.effectiveSdkInt();
        // -1 is the sentinel for "unknown": specs() maps it to a
        // skipped field below (see writeField's null check via
        // intValue == -1). Kept as an int because Spec's int form
        // cannot hold null.
        return sdk == null ? -1 : sdk.intValue();
    }

    /**
     * Write one field: reflection first, JNI fallback on failure.
     * Records PROFILE when either path wrote the value, REAL (with
     * the real value's preview) when both failed.
     */
    private static void writeField(LinkedHashMap<String, String> results, Spec spec) {
        if (spec.isInt() && spec.intValue.intValue() == -1) {
            // Unknown SDK level — leave the real SDK_INT.
            record(results, spec.name, "REAL", "NO_VALUE unknown version - real field remains");
            return;
        }
        try {
            Field field = spec.owner.getDeclaredField(spec.name);
            field.setAccessible(true);
            if (spec.isInt()) {
                field.setInt(null, spec.intValue.intValue());
            } else if (spec.objectValue != null) {
                // Long (TIME) unwraps to the long field; String[]
                // (SUPPORTED_ABIS family) is set as-is.
                field.set(null, spec.objectValue);
            } else {
                field.set(null, spec.stringValue);
            }
            if (verifyWritten(spec)) {
                record(results, spec.name, "PROFILE", spec.displayValue());
                return;
            }
            Log.w(TAG, "Build." + spec.name + " write readback mismatch, trying JNI");
        } catch (NoSuchFieldException absent) {
            // Patch 134: field does not exist on this Android
            // (e.g. SOC_MODEL before API 31). Guest code cannot
            // read a field that is not there, so this is N/A,
            // not a leak and not a write failure.
            record(results, spec.name, "NA_SDK",
                    "field absent on this Android - nothing served");
            return;
        } catch (Throwable reflectionError) {
            // Fall through to the JNI fallback below.
            Log.w(TAG, "Build." + spec.name + " reflection failed, trying JNI", reflectionError);
        }
        try {
            boolean written;
            if (spec.isInt()) {
                written = NativeCore.setBuildIntField(spec.name, spec.intValue.intValue());
            } else if (spec.objectValue instanceof Long) {
                written = NativeCore.setBuildLongField(spec.name,
                        ((Long) spec.objectValue).longValue());
            } else if (spec.objectValue instanceof String[]) {
                written = NativeCore.setBuildStringArrayField(spec.name,
                        (String[]) spec.objectValue);
            } else {
                written = NativeCore.setBuildField(spec.name, spec.stringValue);
            }
            if (written && verifyWritten(spec)) {
                record(results, spec.name, "PROFILE", spec.displayValue());
                return;
            }
        } catch (Throwable ignored) {
            // Native lib missing / native method absent — fail open.
        }
        record(results, spec.name, "REAL", realValuePreview(spec));
    }

    /** Patch 134 result verification: read the field back and
     *  compare with the intended profile value. Install/write
     *  returning is not proof; only the readback is. */
    private static boolean verifyWritten(Spec spec) {
        try {
            Field field = spec.owner.getDeclaredField(spec.name);
            field.setAccessible(true);
            Object current = field.get(null);
            if (spec.isInt()) {
                return current instanceof Integer
                        && ((Integer) current).intValue() == spec.intValue.intValue();
            }
            if (spec.objectValue instanceof String[]) {
                if (!(current instanceof String[])) return false;
                String[] a = (String[]) current;
                String[] b = (String[]) spec.objectValue;
                if (a.length != b.length) return false;
                for (int i = 0; i < a.length; i++) {
                    if (a[i] == null ? b[i] != null : !a[i].equals(b[i])) return false;
                }
                return true;
            }
            Object want = spec.objectValue != null ? spec.objectValue : spec.stringValue;
            return want == null ? current == null : want.equals(current);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** The value the field still holds (the real phone value), for the REAL audit line. */
    private static String realValuePreview(Spec spec) {
        try {
            Field field = spec.owner.getDeclaredField(spec.name);
            field.setAccessible(true);
            Object current = field.get(null);
            if (current instanceof String[]) {
                StringBuilder sb = new StringBuilder();
                String[] arr = (String[]) current;
                for (int i = 0; i < arr.length; i++) {
                    if (i > 0) {
                        sb.append(',');
                    }
                    sb.append(arr[i]);
                }
                return sb.toString();
            }
            return current == null ? "null" : String.valueOf(current);
        } catch (Throwable ignored) {
            return "?";
        }
    }

    /** Store the outcome and write the Hook-audit line for one field. */
    private static void record(LinkedHashMap<String, String> results,
            String fieldName, String source, String valuePreview) {
        results.put(fieldName, source);
        HookAudit.recordPine("Build." + fieldName, source, preview(valuePreview));
    }

    private static String preview(String value) {
        if (value == null) {
            return "null";
        }
        if (value.length() > PREVIEW_MAX) {
            return value.substring(0, PREVIEW_MAX);
        }
        return value;
    }
}
