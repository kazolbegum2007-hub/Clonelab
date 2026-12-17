package top.niunaijun.blackbox.fake.hook;

import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.MicrophoneInfo;

import java.lang.reflect.Method;

import top.canyie.pine.Pine;
import top.canyie.pine.callback.MethodHook;
import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Fake microphone CHARACTERISTICS per virtual user (Patch 32,
 * research Group 10) — what the microphone IS, not what it
 * records. The content (audio) is Phantom Mic's job (separate
 * module, Patch 30); this hook is the identity: an app that
 * enumerates microphones must not see the real phone's
 * microphone description.
 *
 * Why this shape — hook the getters, never build a fake list:
 * <ul>
 * <li>{@code MicrophoneInfo} is a public final class with public
 * getters, but it has NO public constructor (instances come
 * from the native audio service). There is no way to build a
 * fake microphone list in this module, which compiles against
 * the SDK 28 stubs. So {@code AudioManager.getMicrophones()}
 * returns the REAL list — recorded honestly as REAL in the
 * audit ("list real; description/address/type/location faked
 * per getter") — and the identity getters below answer generic
 * builtin-microphone values instead of the real ones.</li>
 * <li>{@code getDescription()} is the leak that matters: the
 * reference says it "returns alphanumeric code that uniquely
 * identifies the device". The fake is the generic value real
 * phones report for a builtin mic: "Built-in Microphone".
 * {@code getAddress()} is "" for a builtin mic (it matches the
 * address {@code AudioDeviceInfo.getAddress()} returns for one),
 * {@code getType()} is {@code TYPE_BUILTIN_MIC}, and {@code
 * getLocation()} is {@code LOCATION_MAINBODY} — all generic,
 * the same on (nearly) every phone, so they carry no per-model
 * claim and cannot disagree with the profile model. Patch 39:
 * these generic values are faked ONLY when the real
 * {@code getType()} is {@code TYPE_BUILTIN_MIC} — a Bluetooth
 * or USB microphone keeps its real type, description, address
 * and location (pass-through, recorded REAL), because faking
 * every mic as builtin would replace a real identity with a
 * wrong one. The real type is read under a re-entrancy guard
 * (same shape as Camera2's {@code sReadingRealFacing}); a
 * failed read fails open to the real value.</li>
 * <li>Patch 111 item 6: {@code getSensitivity()},
 * {@code getMaxSpl()} / {@code getMinSpl()},
 * {@code getDirectionality()} and {@code getPosition()} now
 * answer GENERIC builtin-mic values (the same on every profile,
 * like description/address above — no per-model claim): the
 * real measured values are a per-device fingerprint, and a
 * generic plausible value cannot contradict the profile model.
 * Recording is untouched: these are identity getters only,
 * AudioRecord/MediaRecorder never consult them.</li>
 * <li>NOT faked, deliberately (NOT_DONE.md): {@code
 * getFrequencyResponse()} — frequency-response synthesis has
 * NO open-source Android implementation (research Group 10);
 * returning an invented response curve would be a fabricated
 * measurement, not a fake. {@code getOrientation()} stays real
 * for the same reason (no generic value is honest there).
 * {@code getId()} / {@code getGroup()} / {@code
 * getIndexInTheGroup()} are small per-boot indices, not stable
 * cross-install identifiers — left real. {@code
 * getChannelMapping()} is API 30+ and is not referenced here
 * (Bcore compiles against SDK 28 stubs).</li>
 * <li>{@code AudioManager.getProperty(PROPERTY_OUTPUT_SAMPLE_RATE)}
 * is hooked too: the native output sample rate is "48000" on
 * (nearly) every Android device, so the fake is generic, not
 * per-model. {@code PROPERTY_OUTPUT_FRAMES_PER_BUFFER} varies
 * by device (192/256/...) with no published per-model source,
 * so it is NOT faked. {@code AudioRecord.getMinBufferSize()}
 * is an allocation input, not a capability query — faking it
 * risks audio glitches, so it is NOT faked either (NOT_DONE.md).
 * {@code MediaRecorder} has no capability-query API at all.</li>
 * </ul>
 *
 * Install point: {@code BActivityThread.handleBindApplication()},
 * right after {@code CameraCharacteristicsHook.install()} —
 * hooks are installed, NO value is read at install time (the
 * profile is not loaded yet; Patch 25 lesson). Every value is
 * resolved at CALL time, and every audit line is recorded at
 * call time. Never throws into the caller; any failure leaves
 * the real value in place (fail-open).
 */
public final class MicrophoneCharacteristicsHook {
    private static final String TAG = "MicrophoneCharacteristicsHook";

    private static volatile boolean sInstalled;

    /** The generic description real phones report for a builtin mic. */
    private static final String FAKE_DESCRIPTION = "Built-in Microphone";

    /** The native output sample rate on (nearly) every Android device. */
    private static final String FAKE_OUTPUT_SAMPLE_RATE = "48000";

    /**
     * Patch 39 — re-entrancy guard: while a getter hook reads the
     * REAL type through {@code MicrophoneInfo.getType()}, the
     * getType() hook itself must pass through instead of faking
     * (same pattern as Camera2's {@code sReadingRealFacing} in
     * CameraCharacteristicsHook). Without it the guarded read
     * would re-enter this hook.
     */
    private static final ThreadLocal<Boolean> sReadingRealType =
            new ThreadLocal<Boolean>();

    private MicrophoneCharacteristicsHook() {
    }

    /**
     * Install all microphone hooks. Idempotent. Never throws.
     */
    public static synchronized void install() {
        if (sInstalled) {
            return;
        }
        sInstalled = true;
        hookGetMicrophones();
        hookMicrophoneGetter("getDescription", FAKE_DESCRIPTION);
        hookMicrophoneGetter("getAddress", "");
        hookMicrophoneGetter("getType",
                Integer.valueOf(AudioDeviceInfo.TYPE_BUILTIN_MIC));
        hookMicrophoneGetter("getLocation",
                Integer.valueOf(MicrophoneInfo.LOCATION_MAINBODY));
        // Patch 111 item 6: generic builtin-mic identity values.
        // Sensitivity -37 dBFS, max SPL 130 dB, min SPL 30 dB are
        // the common MEMS-mic datasheet class values; directionality
        // 1 = DIRECTIONALITY_OMNI (literal: the constant is not in
        // the SDK 28 stubs this module compiles against).
        hookMicrophoneGetter("getSensitivity", Float.valueOf(-37.0f));
        hookMicrophoneGetter("getMaxSpl", Float.valueOf(130.0f));
        hookMicrophoneGetter("getMinSpl", Float.valueOf(30.0f));
        hookMicrophoneGetter("getDirectionality", Integer.valueOf(1));
        hookMicrophonePosition();
        hookAudioManagerGetProperty();
    }

    // ------------------------------------------------------------------
    // AudioManager.getMicrophones() — list stays real, recorded so.
    // ------------------------------------------------------------------

    private static void hookGetMicrophones() {
        try {
            Method method = AudioManager.class.getMethod("getMicrophones");
            Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        Object result = callFrame.getResult();
                        int count = 0;
                        if (result instanceof java.util.List) {
                            count = ((java.util.List<?>) result).size();
                        }
                        // REAL, honestly: the list itself cannot be
                        // constructed (no public MicrophoneInfo
                        // constructor); only the getters below are
                        // faked. The count is not a stable identifier.
                        HookAudit.recordPine(
                                "Pine.AudioManager.getMicrophones",
                                "REAL",
                                count + " mic(s) — list real; "
                                        + "description/address/type/location "
                                        + "faked per getter");
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "hook AudioManager.getMicrophones failed", e);
            HookAudit.recordPine("Pine.AudioManager.getMicrophones",
                    "ERROR", "install failed: " + e);
        }
    }

    // ------------------------------------------------------------------
    // MicrophoneInfo getters — generic builtin-mic values.
    // ------------------------------------------------------------------

    private static void hookMicrophoneGetter(final String methodName,
            final Object fakeValue) {
        try {
            Method method = MicrophoneInfo.class.getMethod(methodName);
            Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    try {
                        if (!(callFrame.thisObject
                                instanceof MicrophoneInfo)) {
                            return;
                        }
                        if (Boolean.TRUE.equals(sReadingRealType.get())) {
                            // Guarded real-type read (see
                            // readRealType): pass the real value
                            // through, never fake it.
                            return;
                        }
                        MicrophoneInfo mic =
                                (MicrophoneInfo) callFrame.thisObject;
                        // Patch 39: fake the identity ONLY when
                        // this really is a builtin mic. A
                        // Bluetooth/USB mic keeps its real
                        // description/address/type/location —
                        // faking it as builtin would be a wrong
                        // identity replacing a real one. A failed
                        // type read fails open (pass-through).
                        Integer realType = readRealType(mic);
                        if (realType == null) {
                            return;
                        }
                        if (realType.intValue()
                                != AudioDeviceInfo.TYPE_BUILTIN_MIC) {
                            HookAudit.recordPine(
                                    "Pine.MicrophoneInfo." + methodName,
                                    "REAL",
                                    "non-builtin mic (type " + realType
                                            + ") — pass-through");
                            return;
                        }
                        callFrame.setResult(fakeValue);
                        HookAudit.recordPine(
                                "Pine.MicrophoneInfo." + methodName,
                                "PROFILE", String.valueOf(fakeValue));
                    } catch (Throwable ignored) {
                        // A failed fake must never break the read.
                    }
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "hook MicrophoneInfo." + methodName + " failed", e);
            HookAudit.recordPine("Pine.MicrophoneInfo." + methodName,
                    "ERROR", "install failed: " + e);
        }
    }

    /**
     * Patch 111 item 6: {@code getPosition()} — generic unknown
     * position (0,0,0), built fresh per call by reflection
     * (Coordinate3F is not referenced directly; SDK 28 stubs).
     * Same builtin-only rule and fail-open as the other getters:
     * a Bluetooth/USB mic keeps its real position.
     */
    private static void hookMicrophonePosition() {
        try {
            Method method = MicrophoneInfo.class.getMethod("getPosition");
            Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    try {
                        if (!(callFrame.thisObject
                                instanceof MicrophoneInfo)
                                || Boolean.TRUE.equals(
                                        sReadingRealType.get())) {
                            return;
                        }
                        MicrophoneInfo mic =
                                (MicrophoneInfo) callFrame.thisObject;
                        Integer realType = readRealType(mic);
                        if (realType == null
                                || realType.intValue()
                                        != AudioDeviceInfo.TYPE_BUILTIN_MIC) {
                            return;
                        }
                        Class<?> coordClass = Class.forName(
                                "android.media.MicrophoneInfo$Coordinate3F");
                        java.lang.reflect.Constructor<?> ctor =
                                coordClass.getDeclaredConstructor(
                                        float.class, float.class,
                                        float.class);
                        ctor.setAccessible(true);
                        callFrame.setResult(
                                ctor.newInstance(0.0f, 0.0f, 0.0f));
                        HookAudit.recordPine(
                                "Pine.MicrophoneInfo.getPosition",
                                "PROFILE", "(0,0,0)");
                    } catch (Throwable ignored) {
                        // Fail-open: the real position stands.
                    }
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "hook MicrophoneInfo.getPosition failed", e);
            HookAudit.recordPine("Pine.MicrophoneInfo.getPosition",
                    "ERROR", "install failed: " + e);
        }
    }

    /**
     * Patch 39 — the REAL {@code getType()} of one microphone,
     * read under the re-entrancy guard (so the getType() hook
     * passes the read through instead of re-entering this
     * decision), or null when the read fails. Null means the
     * caller must fail open to the real value.
     */
    private static Integer readRealType(MicrophoneInfo mic) {
        if (mic == null || Boolean.TRUE.equals(sReadingRealType.get())) {
            return null;
        }
        sReadingRealType.set(Boolean.TRUE);
        try {
            return Integer.valueOf(mic.getType());
        } catch (Throwable ignored) {
            return null;
        } finally {
            sReadingRealType.remove();
        }
    }

    // ------------------------------------------------------------------
    // AudioManager.getProperty(PROPERTY_OUTPUT_SAMPLE_RATE)
    // ------------------------------------------------------------------

    private static void hookAudioManagerGetProperty() {
        try {
            Method method = AudioManager.class.getMethod(
                    "getProperty", String.class);
            Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    try {
                        Object[] args = callFrame.args;
                        if (args == null || args.length == 0
                                || !AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE
                                        .equals(args[0])) {
                            return;
                        }
                        callFrame.setResult(FAKE_OUTPUT_SAMPLE_RATE);
                        HookAudit.recordPine(
                                "Pine.AudioManager.getProperty",
                                "PROFILE", "OUTPUT_SAMPLE_RATE="
                                        + FAKE_OUTPUT_SAMPLE_RATE);
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "hook AudioManager.getProperty failed", e);
            HookAudit.recordPine("Pine.AudioManager.getProperty",
                    "ERROR", "install failed: " + e);
        }
    }
}
