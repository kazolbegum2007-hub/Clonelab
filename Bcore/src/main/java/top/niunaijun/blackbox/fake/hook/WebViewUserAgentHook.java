package top.niunaijun.blackbox.fake.hook;

import android.content.Context;
import android.webkit.WebSettings;
import android.webkit.WebView;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import top.canyie.pine.Pine;
import top.canyie.pine.callback.MethodHook;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Fake WebView User-Agent per virtual user (Patch 24 assessment).
 *
 * Why this shape, and why NOT a direct hook on the getter/setter:
 * <ul>
 * <li>{@code android.webkit.WebSettings} is an abstract class and
 * {@code getUserAgentString()} / {@code setUserAgentString(String)} are
 * abstract methods. Pine refuses abstract methods outright
 * ({@code Pine.java:273-274}: {@code IllegalArgumentException}
 * "Cannot hook abstract methods"), so there is no Pine hook point on
 * either of them. The concrete implementation lives in the WebView
 * provider ({@code org.chromium.android_webview.AwSettings}), whose
 * class name is provider- and version-specific and is not in the
 * SDK 28 stubs this module compiles against — hooking it by string
 * name would be fragile and uncompilable here.</li>
 * <li>The default UA itself is computed natively inside the provider
 * ({@code AwSettings.LazyDefaultUserAgent} via JNI, cached for the
 * process lifetime), so there is no Java method that builds it to
 * hook either.</li>
 * <li>What CAN be hooked, all in the guest app process: the public
 * {@code android.webkit.WebView} constructors (Pine hooks
 * constructors — {@code Pine.java:278-282} only rejects the static
 * initializer) and the concrete static
 * {@code WebSettings.getDefaultUserAgent(Context)} (static methods
 * are hookable; precedent: {@code Environment.isExternalStorageManager}
 * in {@code BActivityThread.fakeStorageManagerStatus()}).</li>
 * <li>The renderer process runs outside Pine (it is the provider's
 * {@code SandboxedProcessService}, see {@code WebViewRendererSlots}),
 * but that does not defeat this hook: the UA string is owned by
 * {@code AwSettings} in the app (browser) process and {@code
 * WebSettings.setUserAgentString()} syncs it to the network stack
 * that emits the header. Setting the UA on every WebView at
 * construction time therefore changes what the server sees, even
 * though the renderer itself is unhooked.</li>
 * </ul>
 *
 * How the fake is built: the hook delegates to
 * {@code VirtualUserSettings.effectiveUserAgent()} — one value, one
 * source of truth, the same string Diagnostics shows. That getter
 * builds the UA from the profile device fields (fake model + build
 * id from the device table, language from the profile, Chrome
 * version per-user derived 120-135), so editing the model or
 * pressing Generate changes the UA with it, and a hand-typed UA
 * override in the profile wins outright. Trade-off, stated
 * honestly: the Chrome/WebKit versions are per-user derived, not
 * the phone's real WebView versions (the real default UA is only
 * used as the capture source at install time, never returned).
 *
 * Install point (coordinator: one line in
 * {@code BActivityThread.handleBindApplication()}, right after the
 * other {@code fake*()} calls):
 * {@code WebViewUserAgentHook.install();} — it MUST run after
 * {@code WebView.setDataDirectorySuffix(...)}
 * ({@code BActivityThread.java:359}), because reading the real
 * default UA initialises the WebView provider.
 *
 * Residual limits (honest, do not remove from the report):
 * <ul>
 * <li>{@code Build.MODEL} itself stays real (NOT FAKEABLE) — an app
 * that compares the UA model against {@code Build.MODEL} will see
 * the mismatch.</li>
 * <li>An app that calls {@code setUserAgentString(null)} or
 * {@code ("")} resets the UA to the real native default
 * ({@code AwSettings} behaviour); that call cannot be intercepted
 * because the method is abstract.</li>
 * <li>An app that sets a fully custom UA overwrites the fake; that is
 * the app's own string, not a device fingerprint.</li>
 * <li>User-Agent Client Hints ({@code Sec-CH-UA-Model} etc.) are
 * derived natively from the real Build fields and are not covered.</li>
 * <li>The Chrome version in the fake UA is per-user derived
 * (120-135), not the phone's real WebView version — the real
 * default UA is captured at install time only so the provider
 * initialises, and is never returned to a caller.</li>
 * </ul>
 */
public final class WebViewUserAgentHook {
    private static final String TAG = "WebViewUserAgentHook";

    /** Real default UA, captured BEFORE the static hook is installed. */
    private static volatile String sRealDefaultUa;

    private static volatile boolean sInstalled;

    private WebViewUserAgentHook() {
    }

    /**
     * Install the hooks. Idempotent. Must be called in the guest app
     * process, after {@code WebView.setDataDirectorySuffix(...)} and
     * before any app code creates a WebView (i.e. from
     * {@code BActivityThread.handleBindApplication()}, with the other
     * {@code fake*()} calls). Never throws into the caller.
     */
    public static synchronized void install() {
        if (sInstalled) {
            return;
        }
        sInstalled = true;

        // 1. Read the real default UA FIRST, BEFORE the static hook
        // below is installed (afterwards getDefaultUserAgent() would
        // re-enter this class). The value is only kept to initialise
        // the WebView provider — it is never returned to a caller;
        // the fake comes from VirtualUserSettings.effectiveUserAgent().
        try {
            Context ctx = BlackBoxCore.getContext();
            if (ctx != null) {
                String real = WebSettings.getDefaultUserAgent(ctx);
                if (real != null && !real.isEmpty()) {
                    sRealDefaultUa = real;
                }
            }
        } catch (Throwable e) {
            Slog.e(TAG, "cannot read real default UA, fallback UA will be used", e);
        }

        // 2. After every WebView construction, overwrite its UA with
        // the fake. getSettings().setUserAgentString() is the normal
        // public API apps use before loadUrl(), so a UA set here is
        // what the network stack sends. Hook every public constructor
        // (XML inflation uses the AttributeSet ones) instead of
        // naming signatures, so no constructor is missed on any API
        // level. Any failure here must never break WebView creation:
        // the afterCall swallows everything and the WebView keeps
        // its real UA.
        final MethodHook ctorHook = new MethodHook() {
            @Override
            public void afterCall(Pine.CallFrame callFrame) {
                try {
                    Object target = callFrame.thisObject;
                    if (target instanceof WebView) {
                        applyFakeUserAgent((WebView) target);
                    }
                } catch (Throwable ignored) {
                    // Never break WebView construction.
                }
            }
        };
        try {
            for (Constructor<?> ctor : WebView.class.getDeclaredConstructors()) {
                if (!Modifier.isPublic(ctor.getModifiers())) {
                    continue;
                }
                try {
                    Pine.hook(ctor, ctorHook);
                } catch (Throwable e) {
                    Slog.e(TAG, "hook WebView constructor failed: " + ctor, e);
                }
            }
        } catch (Throwable e) {
            Slog.e(TAG, "WebView constructor hooks failed", e);
            HookAudit.recordPine("Pine.WebView.constructor", "ERROR",
                    "install failed: " + e);
        }

        // 3. Static default UA: any code that reads the default
        // (instead of a WebView instance's UA) gets the fake.
        // Fail-closed: if building the fake throws, answer the
        // synthetic fallback, never the real default.
        try {
            Method method = WebSettings.class.getMethod(
                    "getDefaultUserAgent", Context.class);
            Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    // Patch 25: keep the value actually returned in
                    // one local, so the audit below compares it
                    // instead of re-reading getDefaultUserAgent()
                    // (no re-entrancy into the hooked method).
                    String returned = null;
                    try {
                        returned = effectiveUserAgent();
                        callFrame.setResult(returned);
                    } catch (Throwable ignored) {
                        try {
                            returned = syntheticFallbackUa();
                            callFrame.setResult(returned);
                        } catch (Throwable ignored2) {
                            // Fall through to the real value only if
                            // even the fallback cannot be built.
                            // returned stays null: nothing is
                            // recorded below, because the caller
                            // then gets a value this hook did not
                            // choose (recording EMPTY would lie).
                        }
                    }
                    // Record the value actually returned, classified
                    // at CALL time (the profile is loaded by then —
                    // app code only runs after applyUserProfile):
                    // PROFILE when it equals the live profile UA,
                    // REAL when it equals the real default UA
                    // captured in step 1, FAKE for anything else
                    // (e.g. the synthetic fallback). Never throws
                    // into the caller, never changes the result.
                    // HookAudit deduplicates first-seen /
                    // source-changed, so repeated calls are fine.
                    try {
                        if (returned != null) {
                            String source;
                            if (returned.equals(effectiveUserAgent())) {
                                source = "PROFILE";
                            } else if (sRealDefaultUa != null
                                    && returned.equals(sRealDefaultUa)) {
                                source = "REAL";
                            } else {
                                source = "FAKE";
                            }
                            HookAudit.recordPine("WebSettings.getDefaultUserAgent",
                                    source, preview(returned));
                        }
                    } catch (Throwable ignored) {
                        // Audit must never break the call.
                    }
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "hook WebSettings.getDefaultUserAgent failed", e);
            HookAudit.recordPine("Pine.WebSettings.getDefaultUserAgent",
                    "ERROR", "install failed: " + e);
        }

        // Patch 25 (Diagnostics #16): install() records NOTHING
        // here. The profile is not loaded yet (applyUserProfile
        // runs later, inside onBeforeCreateApplication), so
        // effectiveUserAgent() would compute from uninitialized
        // statics (user 0, no locale) — the old recordPine
        // ("Pine.WebView.UserAgent", "PROFILE", ...) line showed
        // the same SM-A546B / en-US / Chrome/124 default for every
        // user, mislabelled PROFILE. Real calls are recorded at
        // call time instead: getDefaultUserAgent above, and
        // applyFakeUserAgent on WebView construction.
    }

    /**
     * The User-Agent a clone's WebView sends: the profile-driven
     * value from {@code VirtualUserSettings.effectiveUserAgent()} —
     * the same string Diagnostics shows. If that getter ever throws,
     * the caller falls back to {@link #syntheticFallbackUa()}; the
     * real default UA is never returned.
     */
    public static String effectiveUserAgent() {
        return VirtualUserSettings.effectiveUserAgent();
    }

    /**
     * Fallback UA used only when the profile getter throws (it
     * should not — it is derived values plus a stored override).
     * Built from the same fake model/build id, fixed Android 14
     * and a fixed plausible Chrome version; never the real UA.
     */
    private static String syntheticFallbackUa() {
        String model = "Pixel 8";
        String buildId = "SP1A.210812.016";
        try {
            String m = VirtualUserSettings.effectiveModel();
            if (m != null && !m.isEmpty()) {
                model = m;
            }
            String b = VirtualUserSettings.effectiveBuildId();
            if (b != null && !b.isEmpty()) {
                buildId = b;
            }
        } catch (Throwable ignored) {
            // Keep the constants above.
        }
        return "Mozilla/5.0 (Linux; Android 14; " + model
                + " Build/" + buildId + "; wv)"
                + " AppleWebKit/537.36 (KHTML, like Gecko)"
                + " Version/4.0 Chrome/120.0.6099.144 Mobile Safari/537.36";
    }

    /** Set the fake UA on one freshly constructed WebView. */
    private static void applyFakeUserAgent(WebView webView) {
        try {
            WebSettings settings = webView.getSettings();
            if (settings == null) {
                return;
            }
            String fake = effectiveUserAgent();
            settings.setUserAgentString(fake);
            HookAudit.recordPine("WebView.UserAgent", "PROFILE", preview(fake));
        } catch (Throwable e) {
            Slog.e(TAG, "apply fake UA failed", e);
        }
    }

    private static String preview(String ua) {
        if (ua == null) {
            return "-";
        }
        return ua.length() > 120 ? ua.substring(0, 120) : ua;
    }
}
