package top.niunaijun.blackbox.fake.hook;

import android.content.Context;
import android.webkit.WebSettings;
import android.webkit.WebView;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
 * <li>Patch 29: Client Hints ARE now covered — every constructed
 * WebView also gets {@code setUserAgentMetadataFromMap} via the
 * Chromium support-lib boundary (reflection only, no dependency),
 * with the profile model + the fake UA's Android and Chrome
 * versions. Residual limits: the delegate class name and the
 * {@code USER_AGENT_METADATA} feature presence are only proven by
 * a phone run (logged with Slog); the brand-list contents are only
 * proven by the round-trip read on the phone; a hand-typed custom
 * UA override that does not parse skips metadata silently
 * (UA-only, fail-open); the reduced-UA question ("Android 10; K")
 * is NOT changed — it needs a phone test first.</li>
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
                        applyFakeUserAgentMetadata((WebView) target);
                        // Patch 31: per-user WebView proxy override
                        // (process-wide — applied once, below).
                        applyProxyOverride((WebView) target);
                    }
                } catch (Throwable ignored) {
                    // Never break WebView construction.
                    Slog.w(TAG, "apply fake UA failed for WebView, keeping real UA", ignored);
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
     * Built from the same fake model/build id, the effective
     * Android version ("14" when unknown) and a fixed plausible
     * Chrome version; never the real UA.
     */
    private static String syntheticFallbackUa() {
        String model = "Pixel 8";
        String buildId = "SP1A.210812.016";
        String androidVersion = "14";
        try {
            String m = VirtualUserSettings.effectiveModel();
            if (m != null && !m.isEmpty()) {
                model = m;
            }
            String b = VirtualUserSettings.effectiveBuildId();
            if (b != null && !b.isEmpty()) {
                buildId = b;
            }
            String v = VirtualUserSettings.effectiveAndroidVersion();
            if (v != null && !v.isEmpty()) {
                androidVersion = v;
            }
        } catch (Throwable ignored) {
            // Keep the constants above.
        }
        return "Mozilla/5.0 (Linux; Android " + androidVersion + "; " + model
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

    // ------------------------------------------------------------------
    // Patch 29, step 1 — User-Agent Client Hints (reflection only).
    //
    // Why reflection, why no dependency: WebSettingsCompat
    // .setUserAgentMetadata() calls NO hidden framework method. It
    // calls the Chromium provider boundary interface
    // org.chromium.support_lib_boundary.WebSettingsBoundaryInterface
    // .setUserAgentMetadataFromMap(Map) — the final argument is only
    // a java.util.Map (9 keys), so a reflection-only implementation
    // works WITHOUT adding any androidx.webkit dependency. The
    // dependency path was assessed and deliberately NOT taken
    // (webkit 1.9.0's AAR declares minCompileSdk=34; AGP 4.0.1's
    // behaviour there is unverified — reflection-only has zero AAR
    // risk). Default Client Hints come from Chromium native metadata
    // (Build fields), NOT from the UA string, so Patch 24's fake UA
    // alone left a UA <-> hints mismatch (low-entropy Sec-CH-UA
    // still carried the REAL WebView version).
    //
    // Reflection chain (all string names, from the Patch 29 research
    // file — webkit 1.9.0 sources JAR):
    //   WebView.getWebViewClassLoader() (public API 28+, direct call)
    //   -> SupportLibReflectionUtil.createWebViewProviderFactory()
    //   -> WebViewProviderFactoryBoundaryInterface
    //        .getWebkitToCompatConverter()
    //   -> WebkitToCompatConverterBoundaryInterface
    //        .convertSettings(WebSettings)
    //   -> delegate unwrap (getDelegate()) -> AwSettings
    //        .setUserAgentMetadataFromMap(Map); fallback: the same
    //        method via the settings InvocationHandler itself.
    // Feature gate on the factory handler: getSupportedFeatures()
    // must contain "USER_AGENT_METADATA" (old System WebView).
    //
    // Values come from ONE persona row — never from country: MODEL
    // from effectiveModel(), Android version + Chrome major/full
    // parsed from effectiveUserAgent(). If parsing fails (e.g. the
    // user hand-typed a custom UA override), metadata is skipped
    // silently — UA-only, fail-open, nothing misleading recorded.
    // Audit is recorded at CALL time, after a round-trip read via
    // getUserAgentMetadataMap() on the same handler (Patch 25
    // lesson: record what was actually sent, never an
    // install-time default). Any failure -> only metadata is not
    // set; WebView construction must never break.
    // ------------------------------------------------------------------

    /** "Android 13" / "Android 14" inside the fake UA. */
    private static final Pattern UA_ANDROID_VERSION =
            Pattern.compile("Android ([0-9]+(?:\\.[0-9]+)*);");

    /** "Chrome/124.0.6099.144" inside the fake UA. */
    private static final Pattern UA_CHROME_VERSION =
            Pattern.compile("Chrome/([0-9]+)\\.0\\.([0-9]+)\\.([0-9]+)");

    /** Parsed fake-UA values, or null when the UA does not parse. */
    private static final class ParsedUa {
        final String androidVersion;
        final String chromeMajor;
        final String chromeFull;

        ParsedUa(String androidVersion, String chromeMajor, String chromeFull) {
            this.androidVersion = androidVersion;
            this.chromeMajor = chromeMajor;
            this.chromeFull = chromeFull;
        }
    }

    /** Parse Android version + Chrome major/full out of the fake UA. */
    private static ParsedUa parseFakeUserAgent(String ua) {
        if (ua == null || ua.isEmpty()) {
            return null;
        }
        Matcher android = UA_ANDROID_VERSION.matcher(ua);
        Matcher chrome = UA_CHROME_VERSION.matcher(ua);
        if (!android.find() || !chrome.find()) {
            return null;
        }
        String major = chrome.group(1);
        String full = major + ".0." + chrome.group(2) + "." + chrome.group(3);
        return new ParsedUa(android.group(1), major, full);
    }

    /** Set the fake Client Hints metadata on one freshly constructed WebView. */
    private static void applyFakeUserAgentMetadata(WebView webView) {
        try {
            WebSettings settings = webView.getSettings();
            if (settings == null) {
                return;
            }
            ParsedUa parsed = parseFakeUserAgent(effectiveUserAgent());
            if (parsed == null) {
                // Hand-typed custom UA override (or a broken profile
                // value) that does not parse: UA-only, fail-open.
                return;
            }
            String model = VirtualUserSettings.effectiveModel();
            if (model == null || model.isEmpty()) {
                return;
            }

            // The 9 keys of UserAgentMetadataInternal
            // .convertUserAgentMetadataToMap() (webkit 1.9.0 sources).
            Map<String, Object> metadata = new HashMap<String, Object>();
            metadata.put("MODEL", model);
            metadata.put("PLATFORM", "Android");
            metadata.put("PLATFORM_VERSION", parsed.androidVersion);
            String[][] brandList = new String[][]{
                    {"Chromium", parsed.chromeMajor, parsed.chromeFull},
                    {"Google Chrome", parsed.chromeMajor, parsed.chromeFull},
                    {"Not-A.Brand", "99", "99.0.0.0"}
            };
            metadata.put("BRAND_VERSION_LIST", brandList);
            metadata.put("MOBILE", Boolean.TRUE);
            metadata.put("ARCHITECTURE", "");
            metadata.put("BITNESS", Integer.valueOf(0));
            metadata.put("WOW64", Boolean.FALSE);
            metadata.put("FULL_VERSION", parsed.chromeFull);

            ClassLoader wvLoader = webView.getWebViewClassLoader();
            if (wvLoader == null) {
                return;
            }

            // 1. Glue entry -> factory InvocationHandler.
            Class<?> reflectionUtil = Class.forName(
                    "org.chromium.support_lib_glue.SupportLibReflectionUtil",
                    false, wvLoader);
            Method createFactory = reflectionUtil.getDeclaredMethod(
                    "createWebViewProviderFactory");
            Object factoryHandlerObj = createFactory.invoke(null);
            if (!(factoryHandlerObj instanceof InvocationHandler)) {
                return;
            }
            InvocationHandler factoryHandler = (InvocationHandler) factoryHandlerObj;

            // 2. Feature gate: USER_AGENT_METADATA must be supported.
            Class<?> factoryIface = Class.forName(
                    "org.chromium.support_lib_boundary"
                            + ".WebViewProviderFactoryBoundaryInterface",
                    false, wvLoader);
            Method getFeatures = factoryIface.getMethod("getSupportedFeatures");
            Object featuresObj = factoryHandler.invoke(null, getFeatures, null);
            if (!(featuresObj instanceof String[])) {
                return;
            }
            boolean supported = false;
            for (String feature : (String[]) featuresObj) {
                if ("USER_AGENT_METADATA".equals(feature)) {
                    supported = true;
                    break;
                }
            }
            if (!supported) {
                return;
            }

            // 3. Factory -> converter -> settings handler.
            Method getConverter = factoryIface.getMethod("getWebkitToCompatConverter");
            Object converterHandlerObj = factoryHandler.invoke(null, getConverter, null);
            if (!(converterHandlerObj instanceof InvocationHandler)) {
                return;
            }
            InvocationHandler converterHandler = (InvocationHandler) converterHandlerObj;
            Class<?> converterIface = Class.forName(
                    "org.chromium.support_lib_boundary"
                            + ".WebkitToCompatConverterBoundaryInterface",
                    false, wvLoader);
            Method convertSettings = converterIface.getMethod(
                    "convertSettings", WebSettings.class);
            Object settingsHandlerObj = converterHandler.invoke(
                    null, convertSettings, new Object[]{settings});
            if (!(settingsHandlerObj instanceof InvocationHandler)) {
                return;
            }
            InvocationHandler settingsHandler = (InvocationHandler) settingsHandlerObj;

            // 4. Primary: unwrap the delegate (AwSettings) and call
            // setUserAgentMetadataFromMap on it directly. Fallback:
            // the same method via the settings handler itself.
            Class<?> settingsIface = Class.forName(
                    "org.chromium.support_lib_boundary.WebSettingsBoundaryInterface",
                    false, wvLoader);
            Method setMetadata = settingsIface.getMethod(
                    "setUserAgentMetadataFromMap", Map.class);
            boolean set = false;
            try {
                Method getDelegate = settingsHandler.getClass().getMethod("getDelegate");
                getDelegate.setAccessible(true);
                Object delegate = getDelegate.invoke(settingsHandler);
                if (delegate != null) {
                    // Phone verification needs the real class name:
                    // the research only proves it is PROBABLY
                    // AwSettings, from code reading.
                    Slog.i(TAG, "UserAgentMetadata delegate class: "
                            + delegate.getClass().getName());
                    Method setOnDelegate = delegate.getClass().getMethod(
                            "setUserAgentMetadataFromMap", Map.class);
                    setOnDelegate.invoke(delegate, metadata);
                    set = true;
                }
            } catch (Throwable e) {
                Slog.d(TAG, "delegate unwrap failed, trying handler fallback", e);
            }
            if (!set) {
                settingsHandler.invoke(null, setMetadata, new Object[]{metadata});
            }

            // 5. Round-trip: read back what was actually set and
            // record THAT at call time (Patch 25 lesson).
            String auditValue = model + " / Android " + parsed.androidVersion
                    + " / Chrome " + parsed.chromeMajor;
            try {
                Method getMetadataMap = settingsIface.getMethod("getUserAgentMetadataMap");
                Object roundTrip = settingsHandler.invoke(null, getMetadataMap, null);
                if (roundTrip instanceof Map) {
                    Map<?, ?> roundTripMap = (Map<?, ?>) roundTrip;
                    Object rtModel = roundTripMap.get("MODEL");
                    Object rtPlatform = roundTripMap.get("PLATFORM_VERSION");
                    Object rtFull = roundTripMap.get("FULL_VERSION");
                    if (rtModel != null && rtPlatform != null && rtFull != null) {
                        String rtFullStr = String.valueOf(rtFull);
                        String rtMajor = rtFullStr.contains(".")
                                ? rtFullStr.substring(0, rtFullStr.indexOf('.'))
                                : rtFullStr;
                        auditValue = String.valueOf(rtModel) + " / Android "
                                + String.valueOf(rtPlatform) + " / Chrome " + rtMajor;
                    }
                }
            } catch (Throwable e) {
                Slog.d(TAG, "UserAgentMetadata round-trip read failed", e);
            }
            HookAudit.recordPine("WebView.UserAgentMetadata", "PROFILE", auditValue);
        } catch (Throwable e) {
            // Fail-open: only the metadata is not set. WebView
            // construction must never break because of Client Hints.
            Slog.e(TAG, "apply fake UserAgentMetadata failed", e);
        }
    }

    // ------------------------------------------------------------------
    // Patch 31, step 2 — WebView proxy override (reflection only).
    //
    // Why reflection, why no dependency: ProxyController
    // .setProxyOverride() calls NO hidden framework method. Like
    // Patch 29's Client Hints, it goes through the Chromium
    // provider boundary interface
    // org.chromium.support_lib_boundary
    // .ProxyControllerBoundaryInterface.setProxyOverride(String[][],
    // String[], Runnable, Executor) — the same factory/handler
    // chain as applyFakeUserAgentMetadata above, so a
    // reflection-only implementation works WITHOUT adding any
    // androidx.webkit dependency (same AAR-risk argument as Patch
    // 29). Feature gate on the factory handler:
    // getSupportedFeatures() must contain "PROXY_OVERRIDE".
    //
    // Reflection chain (all string names):
    //   WebView.getWebViewClassLoader() (public API 28+, direct)
    //   -> SupportLibReflectionUtil.createWebViewProviderFactory()
    //   -> WebViewProviderFactoryBoundaryInterface
    //        .getProxyController()
    //   -> ProxyControllerBoundaryInterface
    //        .setProxyOverride(String[][], String[], Runnable,
    //          Executor) / .clearProxyOverride(Runnable, Executor)
    // Boundary signatures verified against the Android developer
    // reference for ProxyControllerBoundaryInterface (setProxyOverride
    // (String[][], String[], Runnable, Executor)) and
    // WebViewProviderFactoryBoundaryInterface (getProxyController()
    // -> InvocationHandler), and the ProxyConfig reference for the
    // rule format: each rule is {schemeFilter, proxyUrl} where
    // schemeFilter is "http" / "https" / "*" (MATCH_HTTP /
    // MATCH_HTTPS / MATCH_ALL_SCHEMES) and proxyUrl is
    // "[scheme://]host[:port]" with scheme HTTP, HTTPS or SOCKS.
    // The {schemeFilter, url} pair order follows webkit's
    // ProxyControllerImpl conversion (code-reading only — NOT
    // phone-proven; there is no boundary getter to read the rules
    // back, so the phone egress-IP test is the only proof).
    //
    // Rules built here: HTTP type -> {"http","http://host:port"}
    // + {"https","http://host:port"} (the URL scheme is the scheme
    // spoken TO the proxy — plain HTTP, with https targets going
    // through CONNECT); SOCKS type -> the same two filters with
    // "socks://host:port". Bypass rules: none in profile v1
    // (empty array). Listener: no-op; executor: runs inline.
    //
    // Process-wide, once: ProxyController is "a process-specific
    // override for ... all WebViews in the app", so the first
    // constructed WebView applies it and later ones skip it
    // (sProxyOverrideAttempted). A no-proxy user CLEARS any
    // override instead of leaving it unset — a recycled process
    // must never keep the previous user's proxy (Patch 24 lesson,
    // same as the ProxySelector). The profile is loaded by the
    // time any WebView is constructed (applyUserProfile runs in
    // onBeforeCreateApplication), so the values here are the live
    // ones — unlike the Patch 25 install-time audit bug, nothing
    // is recorded at install() time.
    //
    // Auth NOT covered: setProxyOverride takes no credentials,
    // and a proxy 407 in WebView is answered through the app's
    // own WebViewClient.onReceivedHttpAuthRequest — which cannot
    // be injected (Patch 29's WebViewClient-wrapper analysis:
    // no precedent, UNVERIFIED). A WebView through an
    // authenticated proxy therefore fails auth; see NOT_DONE.md.
    // Audit is recorded at CALL time: PROFILE + "host:port
    // (TYPE)" on success, EMPTY on clear, ERROR on failure —
    // never credentials.
    // ------------------------------------------------------------------

    /** True once the process-wide proxy override was attempted. */
    private static volatile boolean sProxyOverrideAttempted;

    /**
     * The factory InvocationHandler when the named feature is
     * supported, else null. Same glue entry as
     * applyFakeUserAgentMetadata step 1–2, factored out so the
     * proxy path does not duplicate the feature gate (the Client
     * Hints method above is left untouched).
     */
    private static InvocationHandler getFactoryHandlerForFeature(
            ClassLoader wvLoader, String feature) {
        try {
            Class<?> reflectionUtil = Class.forName(
                    "org.chromium.support_lib_glue.SupportLibReflectionUtil",
                    false, wvLoader);
            Method createFactory = reflectionUtil.getDeclaredMethod(
                    "createWebViewProviderFactory");
            Object factoryHandlerObj = createFactory.invoke(null);
            if (!(factoryHandlerObj instanceof InvocationHandler)) {
                return null;
            }
            InvocationHandler factoryHandler =
                    (InvocationHandler) factoryHandlerObj;
            Class<?> factoryIface = Class.forName(
                    "org.chromium.support_lib_boundary"
                            + ".WebViewProviderFactoryBoundaryInterface",
                    false, wvLoader);
            Method getFeatures = factoryIface.getMethod("getSupportedFeatures");
            Object featuresObj = factoryHandler.invoke(null, getFeatures, null);
            if (!(featuresObj instanceof String[])) {
                return null;
            }
            for (String f : (String[]) featuresObj) {
                if (feature.equals(f)) {
                    return factoryHandler;
                }
            }
            return null;
        } catch (Throwable e) {
            Slog.d(TAG, "factory handler for " + feature + " unavailable", e);
            return null;
        }
    }

    /** Apply (or clear) the process-wide WebView proxy override, once. */
    private static void applyProxyOverride(WebView webView) {
        if (sProxyOverrideAttempted) {
            return;
        }
        // Patch 89: only mark the override attempted AFTER it succeeds.
        // Before, a failed provider load (MissingWebViewPackageException)
        // poisoned this flag, so a later successfully-created WebView in
        // the same process never got its proxy override.
        try {
            ClassLoader wvLoader = webView.getWebViewClassLoader();
            if (wvLoader == null) {
                return;
            }
            InvocationHandler factoryHandler =
                    getFactoryHandlerForFeature(wvLoader, "PROXY_OVERRIDE");
            if (factoryHandler == null) {
                Slog.d(TAG, "PROXY_OVERRIDE not supported by this WebView");
                return;
            }
            Class<?> factoryIface = Class.forName(
                    "org.chromium.support_lib_boundary"
                            + ".WebViewProviderFactoryBoundaryInterface",
                    false, wvLoader);
            Method getProxyController = factoryIface.getMethod(
                    "getProxyController");
            Object proxyHandlerObj = factoryHandler.invoke(
                    null, getProxyController, null);
            if (!(proxyHandlerObj instanceof InvocationHandler)) {
                return;
            }
            InvocationHandler proxyHandler =
                    (InvocationHandler) proxyHandlerObj;
            Class<?> proxyIface = Class.forName(
                    "org.chromium.support_lib_boundary"
                            + ".ProxyControllerBoundaryInterface",
                    false, wvLoader);
            // No-op listener + inline executor: the caller does
            // not need to wait for the override to apply, and
            // WebView construction must never block on it.
            Runnable listener = new Runnable() {
                @Override
                public void run() {
                }
            };
            Executor executor = new Executor() {
                @Override
                public void execute(Runnable command) {
                    command.run();
                }
            };
            if (VirtualUserSettings.hasProxy()) {
                String host = VirtualUserSettings.getProxyHost().trim();
                int port = VirtualUserSettings.effectiveProxyPort();
                String proxyUrl;
                if (VirtualUserSettings.proxyTypeIsSocks()) {
                    proxyUrl = "socks://" + host + ":" + port;
                } else {
                    proxyUrl = "http://" + host + ":" + port;
                }
                String[][] proxyRules = new String[][]{
                        {"http", proxyUrl},
                        {"https", proxyUrl}
                };
                String[] bypassRules = new String[0];
                Method setProxyOverride = proxyIface.getMethod(
                        "setProxyOverride", String[][].class,
                        String[].class, Runnable.class, Executor.class);
                proxyHandler.invoke(null, setProxyOverride, new Object[]{
                        proxyRules, bypassRules, listener, executor});
                sProxyOverrideAttempted = true;
                HookAudit.recordPine("WebView.ProxyOverride", "PROFILE",
                        VirtualUserSettings.proxySummary());
            } else {
                Method clearProxyOverride = proxyIface.getMethod(
                        "clearProxyOverride", Runnable.class, Executor.class);
                proxyHandler.invoke(null, clearProxyOverride, new Object[]{
                        listener, executor});
                sProxyOverrideAttempted = true;
                HookAudit.recordPine("WebView.ProxyOverride", "EMPTY",
                        "(no proxy)");
            }
        } catch (Throwable e) {
            // Fail-open: only the WebView proxy is not set.
            // WebView construction must never break because of it.
            Slog.e(TAG, "apply WebView proxy override failed", e);
            HookAudit.recordPine("WebView.ProxyOverride", "ERROR",
                    "override failed: " + e);
        }
    }

    private static String preview(String ua) {
        if (ua == null) {
            return "-";
        }
        return ua.length() > 120 ? ua.substring(0, 120) : ua;
    }
}
