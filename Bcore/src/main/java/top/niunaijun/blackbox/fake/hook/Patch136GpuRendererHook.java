package top.niunaijun.blackbox.fake.hook;

import android.opengl.GLES10;
import android.opengl.GLES20;

import java.lang.reflect.Method;

import top.canyie.pine.Pine;
import top.canyie.pine.callback.MethodHook;
import top.niunaijun.blackbox.app.HookHealth;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Patch 136 step 14: Java GLES glGetString identity strings.
 *
 * A guest could read the host GPU straight from
 * GLES10/GLES20.glGetString(GL_RENDERER / GL_VENDOR /
 * GL_VERSION) -- e.g. the real "Mali-..." / "Adreno ..." /
 * "ARM" / "Qualcomm" plus a driver version suffix -- which
 * contradicts the profile model/SoC every other surface
 * reports. The profile carries NO GPU field (checked:
 * VirtualUserSettings / VirtualProfileStore /
 * UserProfileActivity have no GPU/renderer value), so per
 * this step's rule no specific GPU is invented: renderer and
 * vendor answer a neutral generic pair instead of a made-up
 * Mali/Adreno that could also steer an app into a
 * wrong-vendor workaround path on the real GPU.
 *
 * Rendering safety, by construction:
 *  - afterCall only. The original glGetString always runs
 *    first, on the real context; no GL state, context,
 *    surface or draw call is touched. Only the returned
 *    identity string is replaced.
 *  - GL_VERSION keeps the REAL context's ES major.minor
 *    (parsed from the real answer, driver suffix dropped),
 *    so an app never believes the context is newer than it
 *    is (which could make it use missing features) and is
 *    not downgraded either. GL_SHADING_LANGUAGE_VERSION
 *    (GLES20) is treated the same way, number preserved.
 *  - A null/empty real answer (no current context, invalid
 *    enum) is preserved as-is -- a fake string must not make
 *    an app believe a context exists when none does.
 *  - GL_EXTENSIONS and every other enum pass through
 *    untouched: apps gate real feature use on the extension
 *    list, so rewriting it could break rendering. That is
 *    a known residual leak (vendor extension names), left
 *    for a later step, not traded against a black screen.
 *  - Any failure in the rewrite leaves the original result
 *    standing (fail open) and records a marker; the marker
 *    detail carries enum/class names only, never the real
 *    renderer/vendor/version string.
 *
 * Coverage: GLES10.glGetString(int) and
 * GLES20.glGetString(int). GLES30/GLES31/GLES32 inherit the
 * GLES20 method, so calls through them land on the same
 * hooked declaration. Native glGetString from guest .so
 * code (Flutter/Chromium/games) and WebView's own GPU
 * strings never pass through these Java methods -- known
 * limit, not this step. Deliberately not gate-critical
 * until phone-proven, same as steps 11 and 13.
 */
public final class Patch136GpuRendererHook {
    private static final String TAG = "Patch136GpuRendererHook";

    // GL enum values (same in GLES10 and GLES20).
    private static final int GL_VENDOR = 0x1F00;
    private static final int GL_RENDERER = 0x1F01;
    private static final int GL_VERSION = 0x1F02;
    // GLES20 only.
    private static final int GL_SHADING_LANGUAGE_VERSION = 0x8B8C;

    // Neutral generic pair: no vendor workaround trigger
    // (Mali/Adreno/PowerVR), no emulator tell
    // (SwiftShader/llvmpipe), and no invented profile GPU.
    private static final String NEUTRAL_VENDOR = "Android";
    private static final String NEUTRAL_RENDERER = "Android GPU";

    private static volatile boolean sInstalled;
    private static volatile boolean sInstallOk;

    private Patch136GpuRendererHook() {
    }

    public static synchronized void install() {
        if (sInstalled) {
            if (sInstallOk) { HookHealth.recordOk("fake.Patch136GpuRendererHook.install", "already installed, verified ok"); } else { HookHealth.recordFailed("fake.Patch136GpuRendererHook.install", new IllegalStateException("previous install incomplete")); } return;
        }
        sInstalled = true;
        int installed = 0;
        installed += hookOne("gles10", GLES10.class);
        installed += hookOne("gles20", GLES20.class);
        sInstallOk = installed == 2;
        if (installed == 2) {
            HookHealth.recordOk(
                    "fake.Patch136GpuRendererHook.install",
                    "2/2 glGetString hooks installed "
                            + "(GLES10 + GLES20, GLES30/31/32 "
                            + "inherit GLES20); renderer/vendor "
                            + "neutral, version level preserved, "
                            + "extensions untouched");
        } else {
            // Honest partial (step 4 rule): one surface still
            // leaks the real GPU string.
            HookHealth.recordFailed(
                    "fake.Patch136GpuRendererHook.install",
                    new IllegalStateException(installed
                            + "/2 glGetString hooks installed; "
                            + "GPU string channel only partly "
                            + "closed"));
        }
    }

    private static int hookOne(final String name,
            final Class<?> owner) {
        String key = "fake.Patch136GpuRendererHook." + name;
        try {
            Method method = owner.getMethod("glGetString",
                    new Class<?>[]{int.class});
            Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame frame) {
                    try {
                        rewrite(frame, owner.getSimpleName());
                    } catch (Throwable e) {
                        // Fail open: original result stands.
                        Patch136Marker.mark("gpu.fallback", "REAL",
                                owner.getSimpleName() + " "
                                        + e.getClass()
                                                .getSimpleName());
                    }
                }
            });
            HookHealth.recordOk(key, "Pine hook installed on "
                    + owner.getSimpleName() + ".glGetString");
            Patch136Marker.mark("gpu." + name + ".installed",
                    "FAKE", owner.getSimpleName());
            return 1;
        } catch (Throwable e) {
            Slog.w(TAG, "hook " + owner.getSimpleName()
                    + ".glGetString skipped: " + e);
            HookHealth.recordFailed(key, e);
            Patch136Marker.mark("gpu." + name + ".skipped",
                    "REAL", e.getClass().getSimpleName());
            return 0;
        }
    }

    private static void rewrite(Pine.CallFrame frame,
            String ownerName) {
        if (frame.hasThrowable() || frame.args == null
                || frame.args.length == 0
                || !(frame.args[0] instanceof Integer)) {
            return;
        }
        int name = ((Integer) frame.args[0]).intValue();
        if (name != GL_VENDOR && name != GL_RENDERER
                && name != GL_VERSION
                && name != GL_SHADING_LANGUAGE_VERSION) {
            // GL_EXTENSIONS and everything else: untouched.
            return;
        }
        Object result = frame.getResult();
        if (!(result instanceof String)
                || ((String) result).isEmpty()) {
            // No context / invalid enum: preserve exactly.
            Patch136Marker.mark("gpu.nullPreserved", "REAL",
                    ownerName + " " + enumName(name));
            return;
        }
        String real = (String) result;
        String served;
        if (name == GL_VENDOR) {
            served = NEUTRAL_VENDOR;
        } else if (name == GL_RENDERER) {
            served = NEUTRAL_RENDERER;
        } else if (name == GL_VERSION) {
            served = neutralVersion(real);
        } else {
            served = neutralShadingVersion(real);
        }
        frame.setResult(served);
        // Enum/class only -- never the real string.
        Patch136Marker.mark("gpu.served", "FAKE",
                ownerName + " " + enumName(name));
    }

    private static String enumName(int name) {
        if (name == GL_VENDOR) {
            return "GL_VENDOR";
        }
        if (name == GL_RENDERER) {
            return "GL_RENDERER";
        }
        if (name == GL_VERSION) {
            return "GL_VERSION";
        }
        return "GL_SHADING_LANGUAGE_VERSION";
    }

    /**
     * "OpenGL ES 3.2" / "OpenGL ES-CM 1.1" with the real
     * context's major.minor and no driver suffix. The first
     * number in a real GL_VERSION answer is the ES version.
     * Unparsable answers fall back to the lowest version
     * the answering class can mean (never an upgrade).
     */
    static String neutralVersion(String real) {
        String version = firstVersion(real);
        if (version == null) {
            return "OpenGL ES 2.0";
        }
        if (version.startsWith("1.")) {
            return "OpenGL ES-CM " + version;
        }
        return "OpenGL ES " + version;
    }

    /**
     * "OpenGL ES GLSL ES 3.20" with the real shading
     * language number preserved exactly (3.20, not 3.2).
     */
    static String neutralShadingVersion(String real) {
        String version = firstVersion(real);
        if (version == null) {
            return "OpenGL ES GLSL ES 1.00";
        }
        return "OpenGL ES GLSL ES " + version;
    }

    /**
     * First "major.minor" in the string, minor digits kept
     * verbatim, or null when there is no plausible one.
     * Package-private for tests.
     */
    static String firstVersion(String text) {
        if (text == null) {
            return null;
        }
        int length = text.length();
        for (int i = 0; i < length; i++) {
            char c = text.charAt(i);
            if (c < '1' || c > '9') {
                continue;
            }
            // Single-digit major, then '.', then minor digits.
            if (i + 2 >= length || text.charAt(i + 1) != '.') {
                continue;
            }
            int end = i + 2;
            while (end < length
                    && Character.isDigit(text.charAt(end))) {
                end++;
            }
            if (end == i + 2 || end - (i + 2) > 2) {
                continue;
            }
            return text.substring(i, end);
        }
        return null;
    }
}
