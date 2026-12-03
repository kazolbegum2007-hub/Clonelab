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
 * claim and cannot disagree with the profile model.</li>
 * <li>NOT faked, deliberately (NOT_DONE.md): {@code
 * getFrequencyResponse()} — frequency-response synthesis has
 * NO open-source Android implementation (research Group 10);
 * returning an invented response curve would be a fabricated
 * measurement, not a fake. {@code getSensitivity()},
 * {@code getMaxSpl()} / {@code getMinSpl()},
 * {@code getPosition()} / {@code getOrientation()} and
 * {@code getDirectionality()} are per-device measured values
 * with no published per-model source — also left real.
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
