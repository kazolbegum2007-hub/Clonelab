package top.niunaijun.blackbox.fake.hook;

import android.content.Context;
import android.content.ServiceConnection;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebChromeClient;
import android.webkit.WebViewClient;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.WeakHashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import top.canyie.pine.Pine;
import top.canyie.pine.callback.MethodHook;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.app.HookHealth;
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

    // Patch207Fix7: per-WebView Client Hints verification.
    // Value is the verified fingerprint (model|android|chromeFull)
    // proven by round-trip read-back; absent/null = unverified.
    // Navigation on an unverified view is blocked (stopLoading +
    // skipped load call), never by killing the host process.
    private static final WeakHashMap<WebView, String>
            sClientHintsVerified = new WeakHashMap<>();

    private static String clientHintsFingerprint207() {
        try {
            ParsedUa parsed = parseFakeUserAgent(effectiveUserAgent());
            String model = VirtualUserSettings.effectiveModel();
            if (parsed == null || model == null || model.isEmpty()) {
                return null;
            }
            return model + "|" + parsed.androidVersion + "|"
                    + parsed.chromeFull;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean clientHintsVerified207(WebView webView) {
        String expected = clientHintsFingerprint207();
        if (expected == null || webView == null) {
            return false;
        }
        synchronized (sClientHintsVerified) {
            return expected.equals(sClientHintsVerified.get(webView));
        }
    }

    private static void markClientHintsUnverified207(
            WebView webView, String reason) {
        if (webView != null) {
            synchronized (sClientHintsVerified) {
                sClientHintsVerified.remove(webView);
            }
        }
        try {
            HookHealth.recordFailed("fake.WebView.uaGuard",
                    new IllegalStateException(
                            "Patch207Fix7 ClientHints unverified: "
                                    + reason));
            HookAudit.recordPine("Patch207Fix7.ClientHints",
                    "ERROR", reason);
        } catch (Throwable ignored) {
        }
        Slog.e(TAG, "Patch207Fix7 ClientHints unverified, "
                + "navigation will be blocked: " + reason);
    }

    // Patch 100 (F1/F3): install-once guard for the
    // forgetServiceDispatcher hook, and the cached reflective handle
    // on LoadedApk.mServices (null when the field is missing on this
    // Android version — the beforeCall log then says "unknown").
    private static volatile boolean sForgetHookInstalled;
    private static volatile Field sLoadedApkMServicesField;

    private WebViewUserAgentHook() {
    }

    /**
     * Patch 101: true only when this process is the guest's main
     * process — guest processName equals guest packageName. A
     * renderer stub (:p1 hosting SandboxedProcessService*) runs
     * with processName "com.google.android.webview
     * :sandboxed_process0" and packageName
     * "com.google.android.webview"; a guest second process
     * ("com.matchu.machat:background") likewise differs. Unknown
     * identity (null either side) answers false — the fail-safe
     * direction, since skipping the provider warm-up only makes
     * the provider initialise lazily later. Callers: install()
     * step 1 (the real-default-UA read that initialises the
     * provider in-process as a browser).
     */
    private static boolean isMainGuestProcess() {
        try {
            String processName = BActivityThread.getAppProcessName();
            String packageName = BActivityThread.getAppPackageName();
            if (processName == null || packageName == null) {
                return false;
            }
            return processName.equals(packageName);
        } catch (Throwable ignored) {
            return false;
        }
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
        // Patch 101: this read INITIALISES the WebView provider in
        // THIS process as a browser (Chromium's LibraryLoader sets
        // LibraryProcessType to PROCESS_WEBVIEW, 3 — see the
        // BActivityThread comment at the install() call site), and
        // install() runs in handleBindApplication in EVERY guest
        // process, including the :pN stub that later hosts a
        // SandboxedProcessService. That stub's onBind then calls
        // setLibraryProcessType(PROCESS_WEBVIEW_CHILD, 4), which
        // throws "Trying to change the LibraryProcessType from 3 to
        // 4" — the P99 collision (mylog #3, :p1 22:31:37.620) — so
        // onBind returns null and the renderer binder never
        // arrives. The read is therefore done ONLY in the main
        // guest process (processName == packageName), where the
        // provider-as-browser is correct. In any other guest
        // process the provider simply initialises lazily on first
        // real WebView use (or never, in a renderer stub — which
        // is exactly what a renderer stub needs). The only loss
        // outside :p0 is the "REAL" audit label for
        // getDefaultUserAgent calls there (sRealDefaultUa stays
        // null, so those calls classify FAKE) and the early
        // warm-up; the fake UA itself is unaffected.
        if (isMainGuestProcess()) {
            try {
                Context ctx = BlackBoxCore.getContext();
                if (ctx != null) {
                    String real = WebSettings.getDefaultUserAgent(ctx);
                    if (real != null && !real.isEmpty()) {
                        sRealDefaultUa = real;
                        // Patch 126 item 1.9: the served UA names
                        // the real WebView Chrome version, so it
                        // agrees with the real WebView package
                        // record. Only the version token is kept,
                        // never the real model or build.
                        java.util.regex.Matcher chrome =
                                java.util.regex.Pattern.compile(
                                        "Chrome/([0-9]+\\.[0-9]+\\.[0-9]+\\.[0-9]+)")
                                        .matcher(real);
                        if (chrome.find()) {
                            VirtualUserSettings
                                    .setRealWebViewChromeVersion(
                                            chrome.group(1));
                            Patch126Marker.mark("UaTemplate.installed",
                                    "PROFILE",
                                    "real chrome " + chrome.group(1));
                        } else {
                            Patch126Marker.mark("UaTemplate.fallback",
                                    "FAKE",
                                    "no chrome token in real UA, derived stands");
                        }
                    }
                }
            } catch (Throwable e) {
                Slog.e(TAG, "cannot read real default UA, fallback UA will be used", e);
            }
        } else {
            Slog.d(TAG, "Patch101: skipping real-default-UA read in non-main guest process "
                    + BActivityThread.getAppProcessName()
                    + " — the WebView provider must not initialise here as a browser (LibraryProcessType collision)");
        }

        // 2. After every WebView construction, overwrite its UA with
        // the fake. getSettings().setUserAgentString() is the normal
        // public API apps use before loadUrl(), so a UA set here is
        // what the network stack sends. Hook every public constructor
        // (XML inflation uses the AttributeSet ones) instead of
        // naming signatures, so no constructor is missed on any API
        // level. Fail-closed (user rule): if the fake UA cannot
        // be applied AND verified on the new WebView, the clone
        // process is stopped before any page can load with the
        // real UA -- a WebView that might serve the real value
        // must never reach navigation.
        final MethodHook ctorHook = new MethodHook() {
            @Override
            public void afterCall(Pine.CallFrame callFrame) {
                try {
                    Object target = callFrame.thisObject;
                    if (target instanceof WebView) {
                        seq251("ctor", "view="
                                + webViewDesc(target)
                                + " ctx=" + (((WebView) target)
                                        .getContext() == null
                                        ? "null"
                                        : ((WebView) target)
                                                .getContext()
                                                .getClass()
                                                .getName())
                                + " activity=" + activity251(
                                        ((WebView) target)
                                                .getContext())
                                + " caller=" + caller251());
                        gate251((WebView) target);
                        tryHookWml251((WebView) target);
                        // Patch225: arm pause/stop cookie flush.
                        WebViewClientWrapper.markWebViewUsed225();
                        if (!applyFakeUserAgent((WebView) target)) {
                            blockClone("WebView construction: fake UA "
                                    + "could not be applied/verified");
                        }
                        registerUaGuardWatcher((WebView) target);
                        // Patch223: cookie/dom storage on at
                        // construction too (window.open/restore
                        // paths bypass navigation guard).
                        try {
                            android.webkit.CookieManager cm223 =
                                    android.webkit.CookieManager
                                            .getInstance();
                            cm223.setAcceptCookie(true);
                            cm223.setAcceptThirdPartyCookies(
                                    (WebView) target, true);
                            ((WebView) target).getSettings()
                                    .setDomStorageEnabled(true);
                            ((WebView) target).getSettings()
                                    .setDatabaseEnabled(true);
                        } catch (Throwable ignored223) {
                        }
                        applyFakeUserAgentMetadata((WebView) target);
                        // Patch 31: per-user WebView proxy override
                        // (process-wide — applied once, below).
                        applyProxyOverride((WebView) target);
                        // Patch 99: if the app never sets a
                        // WebViewClient, install a wrapper now so a
                        // renderer death is still handled (see step 4).
                        ensureWrappedClient((WebView) target);
                    }
                } catch (Throwable ignored) {
                    // Metadata/proxy/client failures must not break
                    // WebView construction; the UA itself is
                    // verified above and again at navigation.
                    Slog.w(TAG, "WebView post-construction setup failed", ignored);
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
                            if (returned.contains("; wv)")
                                    && returned.contains("Version/4.0")) {
                                Patch126Marker.mark("UaTemplate.served",
                                        "PROFILE",
                                        "wv shape chrome="
                                                + VirtualUserSettings
                                                        .getRealWebViewChromeVersion());
                            }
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

        // 4. Patch 99: renderer-death handling. Never throws into
        // the caller — installRenderProcessGoneHook() try/catches
        // each hook separately.
        // The guest-setter interception that used to sit here
        // was removed: WebSettings.setUserAgentString(String)
        // is ABSTRACT (Pine refuses abstract methods outright,
        // "Cannot hook abstract methods"), and the concrete
        // provider class org.chromium.android_webview.AwSettings
        // lives in the WebView provider's own classloader, so
        // Class.forName from the app/boot/thread loaders throws
        // ClassNotFoundException on a normal phone. Both
        // attempts therefore FAILED on every start, and the
        // launch gate treated those FAILED identity rows as
        // critical and blocked the clone. The supported path
        // is the one already used above: after every WebView
        // construction, applyFakeUserAgent() calls the public
        // WebSettings API (webView.getSettings()
        // .setUserAgentString(fake)) before app code loads a
        // page. A guest that later sets its own custom UA, or
        // resets it with null/"", overwrites that value --
        // that is the app's own choice through the public API
        // and is not intercepted (documented residual limit).
        // Record both removed channels SKIPPED, never FAILED,
        // so diagnostics stay honest without blocking launch.
        HookHealth.recordSkipped(
                "fake.WebView.setUserAgentString",
                "abstract WebSettings method cannot be hooked; "
                        + "supported WebSettings API applied at "
                        + "WebView construction, re-verified "
                        + "fail-closed before every navigation");
        HookHealth.recordSkipped(
                "fake.WebView.AwSettings.setUserAgentString",
                "provider-internal AwSettings not visible to app "
                        + "classloaders; supported WebSettings API "
                        + "applied at WebView construction, "
                        + "re-verified fail-closed before every "
                        + "navigation");
        installNavigationUaGuard();
        // Patch223: guest setDataDirectorySuffix would crash
        // (provider already init) or overwrite clone suffix
        // (login loss/isolation break). Swallow + marker.
        try {
            Method suffix223 = WebView.class.getMethod(
                    "setDataDirectorySuffix", String.class);
            Pine.hook(suffix223, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame frame) {
                    HookAudit.recordPine(
                            "Patch223.DataDirSuffix", "BY_DESIGN",
                            "guest suffix call swallowed");
                    frame.setResult(null);
                }
            });
        } catch (Throwable ignored223) {
        }
        try {
            Method cur = WebView.class.getMethod(
                    "getCurrentWebViewPackage");
            Pine.hook(cur, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame frame) {
                    android.content.pm.PackageInfo info =
                            new android.content.pm.PackageInfo();
                    info.packageName = "com.google.android.webview";
                    info.versionName = "120.0.0.0";
                    info.versionCode = 120000000;
                    frame.setResult(info);
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "hook getCurrentWebViewPackage failed", e);
        }
        installRenderProcessGoneHook();
        installPatch243Hooks();
        installPatch251Hooks();
        // Patch 100 (F1/F3): hook LoadedApk.forgetServiceDispatcher
        // (same install point, guest/BAppClient processes only) — the
        // exact crash site of Diagnostics #17.
        installForgetServiceDispatcherHook();
    }

    /**
     * Patch 99, step 4: hook {@code WebView.setWebViewClient} so the
     * app-supplied client is wrapped in a {@link WebViewClientWrapper}
     * whose {@code onRenderProcessGone} returns {@code true} — a dead
     * renderer then blanks the WebView instead of letting Chromium's
     * AwBrowserTerminator kill the host app (mylog #3, B:22819).
     * Also hooks {@code WebView.getWebViewClient()} to return the
     * original client, so identity checks pass. SDK &ge; 26 only:
     * {@code onRenderProcessGone} and {@code getWebViewClient()} do
     * not exist below API 26. Each hook is independent: one failing
     * never blocks the other, and a failure here never breaks
     * WebView creation (the hooks only wrap a callback argument).
     */
    private static void installRenderProcessGoneHook() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            // Below API 26 there is no onRenderProcessGone to
            // handle the death with — nothing to install.
            return;
        }
        // 4a. setWebViewClient: wrap the app's client at set-time.
        // Wrapping at construction time alone would NOT work:
        // Flutter's webview_flutter sets its own client after
        // constructing the WebView, which would overwrite it.
        try {
            final Method setClient = WebView.class.getMethod(
                    "setWebViewClient", WebViewClient.class);
            Pine.hook(setClient, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    try {
                        seq251("setWebViewClient", "view="
                                + webViewDesc(
                                        callFrame.thisObject)
                                + " client=" + (callFrame.args
                                        != null
                                        && callFrame.args.length
                                                > 0
                                        && callFrame.args[0]
                                                != null
                                        ? callFrame.args[0]
                                                .getClass()
                                                .getName()
                                        : "null")
                                + " caller=" + caller251());
                        Object[] args = callFrame.args;
                        if (args != null && args.length > 0
                                && args[0] instanceof WebViewClient) {
                            WebViewClient original = (WebViewClient) args[0];
                            WebViewClient wrapped = WebViewClientWrapper.wrap(original);
                            if (wrapped != args[0]) {
                                args[0] = wrapped;
                                // Patch 100 (Q2): the wrap log now
                                // carries the WebView's identity
                                // (class + identity hash), so the next
                                // investigation can prove whether a
                                // GIVEN WebView's client was wrapped —
                                // Diagnostics #17 could not prove that
                                // (wrap lines had no WebView in them).
                                // One line per WebView, not per call.
                                String webViewId = webViewDesc(callFrame.thisObject);
                                Slog.d(TAG, "Patch 100: client wrapped at set-time webView="
                                        + webViewId + " client=" + original.getClass().getName());
                                HookAudit.recordPine("Pine.WebView.setWebViewClient",
                                        "OK", "Patch 100: client wrapped at set-time webView="
                                        + webViewId);
                            }
                        }
                        // null passes through unwrapped (Patch 29
                        // rule): setWebViewClient(null) stays null.
                    } catch (Throwable ignored) {
                        // Never break setWebViewClient.
                    }
                }
            });
            HookAudit.recordPine("Pine.WebView.setWebViewClient",
                    "OK", "Patch 99: client wrapped at set-time");
        } catch (Throwable e) {
            Slog.e(TAG, "Patch 99: hook WebView.setWebViewClient failed", e);
            HookAudit.recordPine("Pine.WebView.setWebViewClient",
                    "ERROR", "install failed: " + e);
        }
        // 4b. getWebViewClient: return the ORIGINAL client, so app
        // code comparing the returned client with the one it set
        // sees the same object (Patch 29 identity rule).
        try {
            final Method getClient = WebView.class.getMethod("getWebViewClient");
            Pine.hook(getClient, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        Object result = callFrame.getResult();
                        if (result instanceof WebViewClientWrapper) {
                            callFrame.setResult(
                                    ((WebViewClientWrapper) result).getOriginal());
                        }
                    } catch (Throwable ignored) {
                        // Never break getWebViewClient.
                    }
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "Patch 99: hook WebView.getWebViewClient failed", e);
            HookAudit.recordPine("Pine.WebView.getWebViewClient",
                    "ERROR", "install failed: " + e);
        }
    }

    /**
     * Patch243 hooks, all log-only / wrap-only:
     * setWebChromeClient wrap for JS console capture
     * (WebChromeClientWrapper), getWebChromeClient unwrap
     * for identity, add/removeJavascriptInterface
     * registration markers (name + class only, methods are
     * never invoked; call names arrive via console capture),
     * and ConnectivityManager.getDefaultProxy visibility
     * (present/absent only, behaviour unchanged -- it was
     * the one proxy surface with no hook at all).
     * Each hook independent; failure never breaks WebView.
     */
    private static void installPatch243Hooks() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                final Method setChrome = WebView.class.getMethod(
                        "setWebChromeClient",
                        WebChromeClient.class);
                Pine.hook(setChrome, new MethodHook() {
                    @Override
                    public void beforeCall(
                            Pine.CallFrame callFrame) {
                        try {
                            seq251("setWebChromeClient",
                                    "view=" + webViewDesc(
                                            callFrame
                                                    .thisObject)
                                    + " client=" + (callFrame
                                            .args != null
                                            && callFrame.args
                                                    .length > 0
                                            && callFrame.args[0]
                                                    != null
                                            ? callFrame.args[0]
                                                    .getClass()
                                                    .getName()
                                            : "null")
                                    + " caller="
                                    + caller251());
                            Object[] args = callFrame.args;
                            if (args != null && args.length > 0
                                    && args[0] instanceof
                                            WebChromeClient) {
                                WebChromeClient wrapped243 =
                                        WebChromeClientWrapper
                                                .wrap((WebChromeClient)
                                                        args[0]);
                                if (wrapped243 != args[0]) {
                                    args[0] = wrapped243;
                                    HookAudit.recordPine(
                                            "Patch243.ChromeWrap",
                                            "BY_DESIGN",
                                            "chrome client "
                                                    + "wrapped "
                                                    + "console "
                                                    + "capture "
                                                    + "armed");
                                }
                            }
                        } catch (Throwable ignored243) {
                        }
                    }
                });
                final Method getChrome = WebView.class.getMethod(
                        "getWebChromeClient");
                Pine.hook(getChrome, new MethodHook() {
                    @Override
                    public void afterCall(
                            Pine.CallFrame callFrame) {
                        try {
                            Object result243 =
                                    callFrame.getResult();
                            if (result243 instanceof
                                    WebChromeClientWrapper) {
                                callFrame.setResult(
                                        ((WebChromeClientWrapper)
                                                result243)
                                                .getOriginal());
                            }
                        } catch (Throwable ignored243) {
                        }
                    }
                });
                HookAudit.recordPine("Patch243.ChromeWrap",
                        "BY_DESIGN",
                        "hook installed, waiting for app "
                                + "setWebChromeClient");
            } catch (Throwable e243) {
                HookAudit.recordPine("Patch243.ChromeWrap",
                        "ERROR", "hook error: "
                                + e243.getClass()
                                        .getSimpleName());
            }
        }
        try {
            final Method addBridge = WebView.class.getMethod(
                    "addJavascriptInterface", Object.class,
                    String.class);
            Pine.hook(addBridge, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    try {
                        Object[] args = callFrame.args;
                        String name243 = args != null
                                && args.length > 1
                                && args[1] instanceof String
                                ? (String) args[1] : "?";
                        if (name243.length() > 64) {
                            name243 = name243.substring(0, 64);
                        }
                        String cls243 = args != null
                                && args.length > 0
                                && args[0] != null
                                ? args[0].getClass().getName()
                                : "null";
                        HookAudit.recordPine(
                                "Patch243.JsBridgeRegister",
                                "BY_DESIGN", "name=" + name243
                                        + " class=" + cls243);
                        seq251("addJavascriptInterface",
                                "name=" + name243
                                + " class=" + cls243
                                + " view=" + webViewDesc(
                                        callFrame.thisObject)
                                + " caller=" + caller251());
                    } catch (Throwable ignored243) {
                    }
                }
            });
            final Method removeBridge = WebView.class
                    .getMethod("removeJavascriptInterface",
                            String.class);
            Pine.hook(removeBridge, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    try {
                        Object[] args = callFrame.args;
                        String name243 = args != null
                                && args.length > 0
                                && args[0] instanceof String
                                ? (String) args[0] : "?";
                        if (name243.length() > 64) {
                            name243 = name243.substring(0, 64);
                        }
                        HookAudit.recordPine(
                                "Patch243.JsBridgeRegister",
                                "BY_DESIGN",
                                "removed name=" + name243);
                        seq251("removeJavascriptInterface",
                                "name=" + name243
                                + " caller=" + caller251());
                    } catch (Throwable ignored243) {
                    }
                }
            });
        } catch (Throwable e243) {
            HookAudit.recordPine("Patch243.JsBridgeRegister",
                    "ERROR", "hook error: "
                            + e243.getClass().getSimpleName());
        }
        if (Build.VERSION.SDK_INT >= 23) {
            try {
                final Method getProxy = android.net
                        .ConnectivityManager.class.getMethod(
                                "getDefaultProxy");
                Pine.hook(getProxy, new MethodHook() {
                    @Override
                    public void afterCall(
                            Pine.CallFrame callFrame) {
                        try {
                            HookAudit.recordPine(
                                    "Patch243.DefaultProxy",
                                    "BY_DESIGN",
                                    callFrame.getResult()
                                            == null
                                            ? "absent"
                                            : "present");
                        } catch (Throwable ignored243) {
                        }
                    }
                });
            } catch (Throwable e243) {
                HookAudit.recordPine("Patch243.DefaultProxy",
                        "ERROR", "hook error: "
                                + e243.getClass()
                                        .getSimpleName());
            }
        }
        HookAudit.recordPine("Patch243.Build", "BY_DESIGN",
                "stage=java-install chrome/bridge/proxy "
                        + "hooks attempted");
    }

    /**
     * Patch 100 (F1/F3): hook {@code android.app.LoadedApk.forgetServiceDispatcher}
     * — the exact crash site of Diagnostics #17.
     *
     * <p>What #17 proved: the crash happens BEFORE any BlackBox hook
     * runs — {@code ContextImpl.unbindService} calls
     * {@code LoadedApk.forgetServiceDispatcher} FIRST, and the
     * exception is thrown there, so the {@code UnbindService} hook
     * never executed. No BlackBox unbind-hook bug causes this
     * exception. Leading mechanism (not proven): DOUBLE-UNBIND on
     * Chromium's failure path — BlackBox makes the bind fail
     * (fail-closed {@code return 0}, or the virtual bind "succeeds"
     * but {@code onBind} returns null via the LibraryProcessType
     * collision, proven in mylog #3), Chromium tears the connection
     * down, and {@code WV.kw2.run} unbinds twice (or two teardown
     * paths unbind the same {@code WV.lw2}); the second
     * {@code forgetServiceDispatcher} throws.
     *
     * <p>Two halves, both in this one hook:
     * <ul>
     * <li>F1 (diagnostic, no behaviour change): {@code beforeCall}
     * logs the (outerContext, connection) pair and whether it is
     * registered in this process's {@code LoadedApk.mServices}
     * (reflection only — {@code LoadedApk} is a hidden class, so no
     * direct reference; the field lookup is cached at install and a
     * missing field degrades the log to "unknown", never a crash).
     * Together with the F1 bind lines in
     * {@code IActivityManagerProxy.BindService}, this is what proves
     * (or refutes) the double-unbind theory on the phone.</li>
     * <li>F3 (the fix): {@code afterCall} catches ONLY
     * {@code IllegalArgumentException} whose message starts with
     * "Service not registered", logs it loudly (Slog + HookAudit,
     * with the connection's class + identity, so a double-unbind
     * stays visible instead of being hidden), and returns
     * {@code null} instead of throwing — making unbind idempotent.
     * Scope is deliberately narrow (message match only) so genuine
     * app double-unbind bugs stay visible in the log. This is the
     * only fix covering all three possible causes without knowing
     * which one #17 was, and it matches the framework's documented
     * contract ("Regardless of the return value [of bindService],
     * you should later call unbindService").</li>
     * </ul>
     *
     * <p>Coverage limit, stated plainly (do not remove): this hook
     * runs in every process where {@code install()} ran (guest /
     * BAppClient processes). The #17 crash itself happened in the
     * :p1 renderer process — whether this hook fires for THAT
     * process's unbind depends on whether :p1 runs this install,
     * which is UNPROVEN. The F3 log line on the phone is the proof:
     * if a double-unbind occurs and the "swallowed double-unbind"
     * line appears with no following crash, F3 covered it; if the
     * crash reappears, the hook did not run in that process.
     *
     * <p>Open question (NOT_DONE.md): after the swallow,
     * {@code ContextImpl.unbindService} passes forget's return value
     * (null) to the real AMS {@code unbindService}. Whether AMS
     * tolerates a null connection on the user's Android versions
     * could NOT be verified from AOSP source on this VM — if the
     * phone shows a "connection is null" IAE instead, the hook must
     * return a dummy {@code IServiceConnection} (or hook
     * {@code ContextImpl.unbindService} itself) instead of null.
     * Never throws into the caller.
     */
    private static void installForgetServiceDispatcherHook() {
        if (sForgetHookInstalled) {
            return;
        }
        sForgetHookInstalled = true;
        try {
            // LoadedApk is hidden — Class.forName, never a direct
            // reference (this module compiles against SDK 28 stubs).
            // Precedent: BActivityThread Class.forName
            // ("android.app.ContextImpl").
            Class<?> loadedApkClass = Class.forName("android.app.LoadedApk");
            final Method forget = loadedApkClass.getDeclaredMethod(
                    "forgetServiceDispatcher", Context.class, ServiceConnection.class);
            try {
                Field servicesField = loadedApkClass.getDeclaredField("mServices");
                servicesField.setAccessible(true);
                sLoadedApkMServicesField = servicesField;
            } catch (Throwable e) {
                // Field missing/renamed on this Android version: the
                // beforeCall log reports "unknown" instead of
                // registered-or-not; the F3 swallow still works.
                Slog.w(TAG, "Patch 100: LoadedApk.mServices field not found, forget log will say unknown", e);
            }
            Pine.hook(forget, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    try {
                        Object[] args = callFrame.args;
                        Context outer = (args != null && args.length > 0
                                && args[0] instanceof Context)
                                ? (Context) args[0] : null;
                        Object conn = (args != null && args.length > 1)
                                ? args[1] : null;
                        Slog.d(TAG, "Patch100 forgetServiceDispatcher: outer="
                                + (outer == null ? "null" : outer.getClass().getName())
                                + " conn=" + connDesc100(conn)
                                + " registered=" + forgetRegisteredString(
                                        callFrame.thisObject, outer, conn));
                    } catch (Throwable ignored) {
                        // Logging only; never break unbind.
                    }
                }

                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        Throwable t = callFrame.getThrowable();
                        if (t instanceof IllegalArgumentException
                                && t.getMessage() != null
                                && t.getMessage().startsWith("Service not registered")) {
                            Object[] args = callFrame.args;
                            Object conn = (args != null && args.length > 1)
                                    ? args[1] : null;
                            String msg = "Patch100 forgetServiceDispatcher: swallowed double-unbind "
                                    + "IllegalArgumentException (Service not registered) conn="
                                    + connDesc100(conn);
                            Slog.e(TAG, msg, t);
                            HookAudit.recordPine(
                                    "Pine.LoadedApk.forgetServiceDispatcher",
                                    "ERROR", msg);
                            // setResult(null) clears the throwable
                            // (Pine.CallFrame.setResult sets throwable
                            // to null): the caller sees a null return
                            // instead of the crash. A successful forget
                            // returns the removed dispatcher, not null
                            // — so this null is a deliberate stand-in,
                            // and ContextImpl.unbindService will pass
                            // it to AMS unbindService. See the method
                            // comment above for the open AMS-null
                            // question.
                            callFrame.setResult(null);
                        }
                    } catch (Throwable ignored) {
                        // Never break unbind; if the swallow itself
                        // fails, the original exception propagates
                        // exactly as before.
                    }
                }
            });
            HookAudit.recordPine("Pine.LoadedApk.forgetServiceDispatcher",
                    "OK", "Patch 100: forget hook installed");
        } catch (Throwable e) {
            Slog.e(TAG, "Patch 100: hook LoadedApk.forgetServiceDispatcher failed", e);
            HookAudit.recordPine("Pine.LoadedApk.forgetServiceDispatcher",
                    "ERROR", "install failed: " + e);
        }
    }

    // Patch 100 (Q2/F1): "class@hex-identity", never toString()
    // (a WebView/connection toString could run app code).
    private static String webViewDesc(Object webView) {
        if (webView == null) {
            return "null";
        }
        return webView.getClass().getName() + "@"
                + Integer.toHexString(System.identityHashCode(webView));
    }


    // ---- Patch251: bridge-absent root-cause markers ----
    // Log-only. Values are never logged: event order,
    // class names, bridge names, script/UA categories,
    // lengths and booleans only.
    private static final java.util.concurrent.atomic
            .AtomicInteger sSeq251 =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final long sT0_251 =
            System.currentTimeMillis();
    private static final java.util.concurrent.atomic
            .AtomicInteger sEval251 =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic
            .AtomicInteger sSeqPrio251 =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic
            .AtomicInteger sEvalPrio251 =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic
            .AtomicInteger sGate251 =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic
            .AtomicInteger sWml251 =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic
            .AtomicBoolean sWmlDone251 =
            new java.util.concurrent.atomic.AtomicBoolean();

    // Scheme only when it is a real scheme token;
    // anything else could be a value fragment.
    static String scheme251(String url251) {
        try {
            if (url251 == null) return "null";
            int colon251 = url251.indexOf(':');
            if (colon251 <= 0 || colon251 > 24) {
                return "none";
            }
            String s251 = url251.substring(0, colon251);
            for (int i251 = 0; i251 < s251.length();
                    i251++) {
                char ch251 = s251.charAt(i251);
                boolean ok251 = i251 == 0
                        ? Character.isLetter(ch251)
                        : Character.isLetterOrDigit(ch251)
                                || ch251 == '+'
                                || ch251 == '-'
                                || ch251 == '.';
                if (!ok251) return "other";
            }
            return s251;
        } catch (Throwable ignored251) {
            return "other";
        }
    }

    public static void seq251(String event251,
            String detail251) {
        try {
            int n251 = sSeq251.incrementAndGet();
            boolean prio251 = event251 != null
                    && (event251.startsWith("add")
                    || event251.startsWith("remove")
                    || event251.startsWith("setWeb"));
            if (prio251) {
                if (sSeqPrio251.incrementAndGet() > 80) {
                    return;
                }
            } else if (n251 > 160) {
                return;
            }
            HookAudit.recordPine("Patch251.Seq",
                    "BY_DESIGN", "seq=" + n251
                    + " tMs=" + (System.currentTimeMillis()
                            - sT0_251)
                    + " ev=" + event251 + " "
                    + detail251);
        } catch (Throwable ignored251) {
        }
    }

    private static String caller251() {
        try {
            for (StackTraceElement e251
                    : new Throwable().getStackTrace()) {
                String c251 = e251.getClassName();
                if (c251.startsWith(
                        "top.niunaijun.blackbox.")
                        || c251.startsWith("top.canyie.pine")
                        || c251.startsWith("java.lang.reflect")
                        || c251.startsWith("dalvik.system")) {
                    continue;
                }
                String out251 = c251 + "."
                        + e251.getMethodName();
                return out251.length() > 90
                        ? out251.substring(0, 90) : out251;
            }
        } catch (Throwable ignored251) {
        }
        return "?";
    }

    private static String activity251(Context ctx251) {
        try {
            Context c251 = ctx251;
            int hops251 = 0;
            while (c251 instanceof
                    android.content.ContextWrapper
                    && hops251++ < 8) {
                if (c251 instanceof android.app.Activity) {
                    break;
                }
                c251 = ((android.content.ContextWrapper)
                        c251).getBaseContext();
            }
            return c251 == null ? "null"
                    : c251.getClass().getName()
                    + (c251 instanceof android.app.Activity
                            ? ":activity" : ":nonActivity");
        } catch (Throwable t251) {
            return "err:" + t251.getClass().getSimpleName();
        }
    }

    // Gate inputs that could make app code skip bridge
    // registration: installer category, meta-data key
    // names (channel source), process, data-dir shape,
    // split count. No values.
    private static void gate251(WebView view251) {
        if (sGate251.incrementAndGet() > 3) return;
        try {
            Context ctx251 = view251.getContext();
            String pkg251 = ctx251 == null ? null
                    : ctx251.getPackageName();
            String installer251 = "na";
            int metaKeys251 = -1;
            String metaNames251 = "";
            boolean channelKey251 = false;
            int splits251 = -1;
            String dataDir251 = "na";
            try {
                android.content.pm.PackageManager pm251 =
                        ctx251.getPackageManager();
                String inst251 = pm251
                        .getInstallerPackageName(pkg251);
                installer251 = inst251 == null ? "null"
                        : inst251.contains("vending")
                        ? "vending"
                        : inst251.contains("clonelab")
                                || inst251.contains(
                                        "blackbox")
                        ? "hostLike"
                        : "other:len" + inst251.length();
                android.content.pm.ApplicationInfo ai251 =
                        pm251.getApplicationInfo(pkg251,
                                android.content.pm
                                        .PackageManager
                                        .GET_META_DATA);
                splits251 = Build.VERSION.SDK_INT < 26
                        || ai251.splitSourceDirs == null
                        ? 0 : ai251.splitSourceDirs.length;
                dataDir251 = ai251.dataDir == null ? "null"
                        : (ai251.dataDir.contains("virtual")
                                ? "virtual" : "nonVirtual")
                        + ":len" + ai251.dataDir.length();
                if (ai251.metaData != null) {
                    java.util.Set<String> keys251 =
                            ai251.metaData.keySet();
                    metaKeys251 = keys251.size();
                    StringBuilder sb251 =
                            new StringBuilder();
                    int shown251 = 0;
                    for (String k251 : keys251) {
                        if (k251 != null && k251
                                .toLowerCase(java.util
                                        .Locale.ROOT)
                                .contains("channel")) {
                            channelKey251 = true;
                        }
                        if (shown251++ < 20 && k251 != null
                                && k251.length() <= 48
                                && sb251.length() < 300) {
                            if (sb251.length() > 0) {
                                sb251.append(',');
                            }
                            sb251.append(k251);
                        }
                    }
                    metaNames251 = sb251.toString();
                }
            } catch (Throwable t251) {
                installer251 = "err:"
                        + t251.getClass().getSimpleName();
            }
            HookAudit.recordPine("Patch251.Gate",
                    "BY_DESIGN", "installer=" + installer251
                    + " metaKeys=" + metaKeys251
                    + " channelKey=" + (channelKey251
                            ? 1 : 0)
                    + " metaNames=[" + metaNames251 + "]"
                    + " splits=" + splits251
                    + " dataDir=" + dataDir251
                    + " proc=" + BActivityThread
                            .getAppProcessName()
                    + " uid=" + android.os.Process.myUid()
                    + " sdk=" + Build.VERSION.SDK_INT
                    + " activity=" + activity251(ctx251));
        } catch (Throwable t251) {
            try {
                HookAudit.recordPine("Patch251.Gate",
                        "ERROR", "err=" + t251.getClass()
                                .getSimpleName());
            } catch (Throwable ignored251) {
            }
        }
    }

    // Shape of UA tokens that differ from the profile UA:
    // length, char-class pattern, segment lengths, deny
    // category and known-marker booleans. Never the token.
    private static String uaShape251(String current251,
            String fake251, String lastFake251) {
        try {
            if (current251 == null) return "appUa=null";
            java.util.HashSet<String> fakeToks251 =
                    new java.util.HashSet<>();
            for (String src251 : new String[]{fake251,
                    lastFake251}) {
                if (src251 != null) {
                    for (String t251
                            : src251.split("\\s+")) {
                        fakeToks251.add(t251);
                    }
                }
            }
            StringBuilder out251 = new StringBuilder();
            int diff251 = 0;
            int shown251 = 0;
            for (String raw251
                    : current251.split("\\s+")) {
                String tok251 = raw251.replaceAll(
                        "^[();,]+|[();,]+$", "");
                if (tok251.isEmpty()
                        || fakeToks251.contains(raw251)
                        || fakeToks251.contains(tok251)) {
                    continue;
                }
                diff251++;
                if (++shown251 > 6) continue;
                String low251 = tok251.toLowerCase(
                        java.util.Locale.ROOT);
                StringBuilder pat251 = new StringBuilder();
                char prev251 = 0;
                int run251 = 0;
                for (int i251 = 0; i251 < tok251.length()
                        && pat251.length() < 60; i251++) {
                    char ch251 = tok251.charAt(i251);
                    char cls251 = Character.isLetter(ch251)
                            ? 'A' : Character.isDigit(ch251)
                            ? '9' : ch251;
                    if (cls251 == prev251) {
                        run251++;
                    } else {
                        if (prev251 != 0) {
                            pat251.append(prev251)
                                    .append(run251);
                        }
                        prev251 = cls251;
                        run251 = 1;
                    }
                }
                if (prev251 != 0) {
                    pat251.append(prev251).append(run251);
                }
                String deny251 = "none";
                String[] denyList251 = {"mozilla/",
                        "applewebkit/", "chrome/",
                        "safari/", "version/", "build/",
                        "dalvik/", "okhttp/", "cfnetwork",
                        "android", "linux", "mobile",
                        "wv", "khtml", "gecko", "like",
                        "armv", "aarch", "x86", "cpu"};
                for (String d251 : denyList251) {
                    if (low251.equals(d251)
                            || low251.startsWith(d251)) {
                        deny251 = d251;
                        break;
                    }
                }
                if (out251.length() > 0) {
                    out251.append(" | ");
                }
                out251.append("tok len=")
                        .append(tok251.length())
                        .append(" pat=").append(pat251)
                        .append(" deny=").append(deny251)
                        .append(" dsbridge=")
                        .append(low251.contains("dsbridge")
                                ? 1 : 0)
                        .append(" html5plus=")
                        .append(low251.contains("html5plus")
                                ? 1 : 0)
                        .append(" uniapp=")
                        .append(low251.contains("uni-app")
                                || low251.contains("uniapp")
                                ? 1 : 0)
                        .append(" immersed=")
                        .append(low251.contains("immersed")
                                ? 1 : 0)
                        .append(" cordova=")
                        .append(low251.contains("cordova")
                                ? 1 : 0)
                        .append(" channel=")
                        .append(low251.contains("channel")
                                ? 1 : 0)
                        .append(" slash=")
                        .append(tok251.indexOf('/') >= 0
                                ? 1 : 0)
                        .append(" eq=")
                        .append(tok251.indexOf('=') >= 0
                                ? 1 : 0)
                        .append(" under=")
                        .append(tok251.indexOf('_') >= 0
                                ? 1 : 0)
                        .append(" paren=")
                        .append(tok251.indexOf('(') >= 0
                                ? 1 : 0);
            }
            return "diffToks=" + diff251
                    + " shown=" + Math.min(shown251, 6) + " "
                    + (out251.length() == 0 ? "none"
                            : out251.toString());
        } catch (Throwable t251) {
            return "err:" + t251.getClass().getSimpleName();
        }
    }

    // evaluateJavascript category: length + keyword
    // booleans only. Script text may carry a token and
    // is never logged.
    private static String evalCat251(String script251) {
        if (script251 == null) return "script=null";
        String low251 = script251.toLowerCase(
                java.util.Locale.ROOT);
        return "len=" + script251.length()
                + " getAppUser=" + (low251.contains(
                        "getappuser") ? 1 : 0)
                + " handleMsg=" + (low251.contains(
                        "_handlemessagefromnative") ? 1 : 0)
                + " dsbridge=" + (low251.contains(
                        "dsbridge") ? 1 : 0)
                + " wvjb=" + (low251.contains("wvjb")
                        || low251.contains(
                                "webviewjavascriptbridge")
                        ? 1 : 0)
                + " flutter=" + (low251.contains("flutter")
                        ? 1 : 0)
                + " postMessage=" + (low251.contains(
                        "postmessage") ? 1 : 0)
                + " tokenWord=" + (low251.contains("token")
                        ? 1 : 0)
                + " ours=" + (low251.contains(
                        "patch251globals")
                        || low251.contains("patch250mode")
                        || low251.contains("__cl25")
                        || low251.contains("__cl24")
                        ? 1 : 0);
    }

    private static void installPatch251Hooks() {
        try {
            final Method eval251 = WebView.class.getMethod(
                    "evaluateJavascript", String.class,
                    android.webkit.ValueCallback.class);
            Pine.hook(eval251, new MethodHook() {
                @Override
                public void beforeCall(
                        Pine.CallFrame frame251) {
                    try {
                        Object[] args251 = frame251.args;
                        String script251 = args251 != null
                                && args251.length > 0
                                && args251[0] instanceof
                                        String
                                ? (String) args251[0] : null;
                        // Our own diagnostic injects must
                        // not consume the app-eval cap.
                        if (script251 != null
                                && (script251.contains(
                                        "Patch251Globals")
                                || script251.contains(
                                        "Patch250Mode")
                                || script251.contains(
                                        "Patch249Console")
                                || script251.contains(
                                        "Patch249Flutter")
                                || script251.contains(
                                        "Patch248Bridge")
                                || script251.contains(
                                        "Patch247")
                                || script251.contains(
                                        "Patch245ApiStatus")
                                || script251.contains(
                                        "__cl251")
                                || script251.contains(
                                        "__cl249")
                                || script251.contains(
                                        "__cl248")
                                || script251.contains(
                                        "__cl247"))) {
                            return;
                        }
                        String cat251 =
                                evalCat251(script251);
                        boolean prio251 = cat251.contains(
                                "getAppUser=1")
                                || cat251.contains(
                                        "handleMsg=1")
                                || cat251.contains(
                                        "dsbridge=1")
                                || cat251.contains(
                                        "wvjb=1");
                        if (prio251) {
                            if (sEvalPrio251
                                    .incrementAndGet()
                                    > 40) {
                                return;
                            }
                        } else if (sEval251
                                .incrementAndGet() > 120) {
                            return;
                        }
                        HookAudit.recordPine(
                                "Patch251.Eval",
                                "BY_DESIGN",
                                cat251
                                + " caller=" + caller251()
                                + " view=" + webViewDesc(
                                        frame251.thisObject));
                    } catch (Throwable ignored251) {
                    }
                }
            });
            HookAudit.recordPine("Patch251.Build",
                    "BY_DESIGN", "stage=java-install"
                    + " seq eval gate ua-shape armed");
        } catch (Throwable t251) {
            HookAudit.recordPine("Patch251.Build",
                    "ERROR", "eval hook err=" + t251
                            .getClass().getSimpleName());
        }
    }

    // AndroidX addWebMessageListener lives in the guest
    // app's androidx, not Bcore's classpath: resolve it
    // through the guest classloaders once a WebView
    // exists, hook by Method object if present.
    private static void tryHookWml251(WebView view251) {
        if (sWmlDone251.get()) return;
        int attempt251 = sWml251.incrementAndGet();
        if (attempt251 > 8) return;
        try {
            ClassLoader[] loaders251 = new ClassLoader[]{
                    view251.getClass().getClassLoader(),
                    Thread.currentThread()
                            .getContextClassLoader(),
                    view251.getContext() == null ? null
                            : view251.getContext()
                                    .getClass()
                                    .getClassLoader()};
            Class<?> compat251 = null;
            for (ClassLoader l251 : loaders251) {
                if (l251 == null) continue;
                try {
                    compat251 = Class.forName(
                            "androidx.webkit.WebViewCompat",
                            false, l251);
                    break;
                } catch (Throwable ignored251) {
                }
            }
            if (compat251 == null) {
                // First WebView may resolve through a
                // classloader without guest androidx;
                // retry on later WebViews (cap 8).
                HookAudit.recordPine("Patch251.Wml",
                        "BY_DESIGN", "classAbsent=1"
                        + " attempt=" + attempt251);
                return;
            }
            java.util.List<Method> targets251 =
                    new java.util.ArrayList<>();
            for (Method m251
                    : compat251.getDeclaredMethods()) {
                if ("addWebMessageListener".equals(
                        m251.getName())) {
                    targets251.add(m251);
                }
            }
            if (targets251.isEmpty()) {
                sWmlDone251.set(true);
                HookAudit.recordPine("Patch251.Wml",
                        "BY_DESIGN", "classPresent=1"
                        + " methodAbsent=1");
                return;
            }
            for (Method target251 : targets251) {
            Pine.hook(target251, new MethodHook() {
                @Override
                public void beforeCall(
                        Pine.CallFrame frame251) {
                    try {
                        Object[] a251 = frame251.args;
                        String name251 = a251 != null
                                && a251.length > 1
                                && a251[1] instanceof String
                                ? (String) a251[1] : "?";
                        if (name251.length() > 64) {
                            name251 = name251
                                    .substring(0, 64);
                        }
                        int origins251 = -1;
                        if (a251 != null && a251.length > 2
                                && a251[2] instanceof
                                        java.util.Collection) {
                            origins251 = ((java.util
                                    .Collection<?>) a251[2])
                                    .size();
                        }
                        seq251("addWebMessageListener",
                                "name=" + name251
                                + " origins=" + origins251
                                + " caller=" + caller251());
                    } catch (Throwable ignored251) {
                    }
                }
            });
            }
            sWmlDone251.set(true);
            HookAudit.recordPine("Patch251.Wml",
                    "BY_DESIGN", "hookInstalled=1"
                    + " overloads=" + targets251.size()
                    + " attempt=" + attempt251);
        } catch (Throwable t251) {
            try {
                HookAudit.recordPine("Patch251.Wml",
                        "ERROR", "err=" + t251.getClass()
                                .getSimpleName());
            } catch (Throwable ignored251) {
            }
        }
    }

    private static String connDesc100(Object conn) {
        if (conn == null) {
            return "null";
        }
        return conn.getClass().getName() + "@"
                + Integer.toHexString(System.identityHashCode(conn));
    }

    // Patch 100 (F1): "true" / "false" / "unknown" — is this
    // (outerContext, conn) pair registered in this process's
    // LoadedApk.mServices right now? "unknown" when the reflective
    // field is missing, the maps are absent, or the lookup itself
    // fails — never throws, never guesses.
    private static String forgetRegisteredString(Object loadedApk,
            Context outer, Object conn) {
        try {
            Field field = sLoadedApkMServicesField;
            if (field == null || loadedApk == null || outer == null || conn == null) {
                return "unknown";
            }
            Object outerMap = field.get(loadedApk);
            if (!(outerMap instanceof Map)) {
                return "unknown";
            }
            Object innerMap = ((Map<?, ?>) outerMap).get(outer);
            if (!(innerMap instanceof Map)) {
                return "false";
            }
            return ((Map<?, ?>) innerMap).containsKey(conn) ? "true" : "false";
        } catch (Throwable ignored) {
            return "unknown";
        }
    }

    /**
     * Patch 99 safety net, called from the constructor hook: if the
     * app never sets a WebViewClient, there is nothing for the
     * set-time hook to wrap — install a wrapper delegating to a
     * default client, so a renderer death is still handled. No-op
     * when a client is already set: any client the app set went
     * through the hooked setWebViewClient and is already wrapped
     * (the getWebViewClient hook above returns the original, so a
     * non-null result here always means "already wrapped").
     * SDK &ge; 26 only. Never throws.
     */
    private static void ensureWrappedClient(WebView webView) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        try {
            if (webView.getWebViewClient() == null) {
                webView.setWebViewClient(
                        new WebViewClientWrapper(new WebViewClient()));
            }
        } catch (Throwable ignored) {
            // Never break WebView construction.
        }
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

    /**
     * Set the fake UA on one WebView and verify it stuck.
     * Returns true only when the settings now read back
     * exactly the profile UA.
     */
    private static boolean applyFakeUserAgent(WebView webView) {
        try {
            WebSettings settings = webView.getSettings();
            if (settings == null) {
                return false;
            }
            String fake = effectiveUserAgent();
            if (fake == null || fake.isEmpty()) {
                return false;
            }
            settings.setUserAgentString(fake);
            if (!fake.equals(settings.getUserAgentString())) {
                return false;
            }
            HookAudit.recordPine("WebView.UserAgent", "PROFILE", preview(fake));
            return true;
        } catch (Throwable e) {
            Slog.e(TAG, "apply fake UA failed", e);
            return false;
        }
    }

    /**
     * Fail-closed navigation guard (user rule: the real UA
     * must never leave the phone; if it ever would, stop the
     * clone immediately instead of letting it through).
     *
     * The setter itself cannot be hooked (abstract
     * WebSettings method, provider-internal concrete class),
     * so a guest reset/custom UA cannot be intercepted at
     * set time. It CAN be caught before any network
     * navigation: every WebView entry point that can send a
     * request re-checks the current UA in beforeCall, re-
     * applies the profile UA when it differs, verifies the
     * read-back, and stops the clone process when the fake
     * cannot be proven in place. No navigation proceeds on
     * doubt. If the guard itself cannot install on loadUrl,
     * the row records FAILED and the launch gate blocks the
     * clone from opening at all.
     */
    private static void installNavigationUaGuard() {
        Object[][] targets = new Object[][]{
                {"loadUrl", new Class<?>[]{String.class}},
                {"loadUrl", new Class<?>[]{String.class, Map.class}},
                {"loadData", new Class<?>[]{String.class,
                        String.class, String.class}},
                {"loadDataWithBaseURL", new Class<?>[]{String.class,
                        String.class, String.class, String.class,
                        String.class}},
                {"postUrl", new Class<?>[]{String.class, byte[].class}},
                {"reload", new Class<?>[0]},
                {"goBack", new Class<?>[0]},
                {"goForward", new Class<?>[0]},
                {"goBackOrForward", new Class<?>[]{int.class}},
        };
        int hooked = 0;
        boolean loadUrlHooked = false;
        for (Object[] target : targets) {
            final String name = (String) target[0];
            try {
                Method method = WebView.class.getMethod(name,
                        (Class<?>[]) target[1]);
                Pine.hook(method, new MethodHook() {
                    @Override
                    public void beforeCall(Pine.CallFrame frame) {
                        Object self = frame.thisObject;
                        try {
                            String schemeNav251 = "na";
                            int urlLen251 = -1;
                            if (("loadUrl".equals(name)
                                    || "postUrl".equals(name))
                                    && frame.args != null
                                    && frame.args.length > 0
                                    && frame.args[0]
                                            instanceof String) {
                                String u251 = (String)
                                        frame.args[0];
                                urlLen251 = u251.length();
                                schemeNav251 = scheme251(u251);
                            } else if ("loadDataWithBaseURL"
                                    .equals(name)
                                    && frame.args != null
                                    && frame.args.length > 3
                                    && frame.args[3]
                                            instanceof String) {
                                String u251 = (String)
                                        frame.args[3];
                                urlLen251 = u251.length();
                                schemeNav251 = scheme251(u251);
                            } else if ("loadData"
                                    .equals(name)) {
                                schemeNav251 = "data";
                            }
                            seq251("nav:" + name, "view="
                                    + webViewDesc(self)
                                    + " scheme=" + schemeNav251
                                    + " urlLen=" + urlLen251
                                    + " caller="
                                    + caller251());
                        } catch (Throwable ignored251) {
                        }
                        if (self instanceof WebView) {
                            WebView view = (WebView) self;
                            // Patch220Fix1: cookie/dom storage
                            // on before load so login token
                            // cookie persists (was quota/
                            // indexeddb prevented in log).
                            try {
                                android.webkit.CookieManager cm220 =
                                        android.webkit.CookieManager
                                                .getInstance();
                                cm220.setAcceptCookie(true);
                                cm220.setAcceptThirdPartyCookies(
                                        view, true);
                                view.getSettings()
                                        .setDomStorageEnabled(true);
                                view.getSettings()
                                        .setDatabaseEnabled(true);
                                HookAudit.recordPine(
                                        "Patch220Fix1.CookieStorage",
                                        "BY_DESIGN", name
                                                + " cookie/dom on");
                            } catch (Throwable ignored220) {
                            }
                            ensureFakeUserAgentOrBlock(view, name);
                            // Patch207Fix7: Client Hints must be
                            // round-trip verified for the CURRENT
                            // profile before any navigation. One
                            // re-apply attempt (profile may have
                            // loaded since construction); still
                            // unverified = stopLoading + skip this
                            // load call (setResult in beforeCall
                            // prevents the original void method).
                            // The guest/host process is NOT killed
                            // for a hints failure.
                            // ensureFakeUserAgentOrBlock above
                            // already made the one re-apply attempt.
                            if (!clientHintsVerified207(view)) {
                                try {
                                    view.stopLoading();
                                } catch (Throwable ignored) {
                                }
                                HookAudit.recordPine(
                                        "Patch207Fix7.ClientHints",
                                        "ERROR", name
                                                + " blocked: hints "
                                                + "unverified, "
                                                + "stopLoading");
                                Slog.e(TAG, "Patch207Fix7 blocked "
                                        + name + ": Client Hints "
                                        + "unverified");
                                frame.setResult(null);
                            }
                        } else {
                            blockClone(name + ": WebView instance "
                                    + "unavailable for UA check");
                        }
                    }
                });
                hooked++;
                if ("loadUrl".equals(name)) {
                    loadUrlHooked = true;
                }
            } catch (Throwable e) {
                Slog.e(TAG, "UA guard hook failed: " + name, e);
            }
        }
        if (loadUrlHooked) {
            HookHealth.recordOk("fake.WebView.uaGuard",
                    hooked + " navigation entry points re-verify "
                            + "fake UA fail-closed before load");
        } else {
            HookHealth.recordFailed("fake.WebView.uaGuard",
                    new IllegalStateException(
                            "loadUrl UA guard could not install; "
                                    + "clone must not open"));
        }
    }


    // Patch250: UA merge. Log __31 proved the app sets a
    // custom UA and the guard erased it wholesale, after
    // which the page ran in browser mode (no bridge,
    // default getAppUser object, empty login headers)
    // while the token sat in base.gs. Merge keeps the
    // profile UA as the device part and re-attaches only
    // sanitized app tokens from the guest UA. Device-like
    // tokens, host identifiers and long hex are dropped;
    // a post-merge leak check falls back to profile-only.
    private static final WeakHashMap<WebView, String>
            sMergedUa250 = new WeakHashMap<>();
    private static final WeakHashMap<WebView, String>
            sLastFakeUa250 = new WeakHashMap<>();

    private static String[] hostIds250() {
        // Whole ids plus each word part: a model like
        // "Pixel 8 Pro" appears in a UA as separate
        // tokens, so whole-id substring checks alone
        // would let "Pixel"/"Pro" through (audit fix).
        String[] ids = new String[]{Build.MODEL, Build.ID,
                Build.DEVICE, Build.PRODUCT, Build.BRAND,
                Build.MANUFACTURER, Build.HARDWARE,
                Build.BOARD, Build.DISPLAY};
        java.util.ArrayList<String> out250 =
                new java.util.ArrayList<>();
        for (String id : ids) {
            if (id == null) {
                continue;
            }
            out250.add(id);
            for (String part : id.split("[^A-Za-z0-9]+")) {
                if (part.length() >= 3) {
                    out250.add(part);
                }
            }
        }
        return out250.toArray(new String[0]);
    }

    private static boolean isDeviceToken250(String tok) {
        String low = tok.toLowerCase(java.util.Locale.ROOT);
        String[] deny = {"mozilla/", "applewebkit/",
                "chrome/", "safari/", "version/", "build/",
                "dalvik/", "okhttp/", "cfnetwork",
                "android", "linux", "mobile", "wv",
                "khtml", "gecko", "like", "(khtml,",
                "armv", "aarch", "x86", "cpu"};
        for (String d : deny) {
            if (low.equals(d) || low.startsWith(d)) {
                return true;
            }
        }
        return false;
    }

    // Returns kept suffix; counts[0]=kept [1]=droppedDevice
    // [2]=droppedHost [3]=droppedOther; names gets
    // name:valueLen entries only, never values.
    static String sanitizeSuffix250(String current,
            String fake, String lastFake, int[] counts,
            StringBuilder names) {
        java.util.HashSet<String> fakeToks =
                new java.util.HashSet<>();
        for (String src : new String[]{fake, lastFake}) {
            if (src != null) {
                for (String t : src.split("\\s+")) {
                    fakeToks.add(t);
                }
            }
        }
        StringBuilder out = new StringBuilder();
        if (current == null) {
            return "";
        }
        for (String raw : current.split("\\s+")) {
            String tok = raw.replaceAll("^[();,]+|[();,]+$",
                    "");
            if (tok.isEmpty() || fakeToks.contains(raw)
                    || fakeToks.contains(tok)) {
                continue;
            }
            if (isDeviceToken250(tok)) {
                counts[1]++;
                continue;
            }
            boolean host = false;
            String low = tok.toLowerCase(
                    java.util.Locale.ROOT);
            for (String h : hostIds250()) {
                if (h != null && h.length() >= 3
                        && low.contains(h.toLowerCase(
                                java.util.Locale.ROOT))) {
                    host = true;
                    break;
                }
            }
            if (host) {
                counts[2]++;
                continue;
            }
            if (tok.matches(".*[0-9a-fA-F]{24,}.*")
                    || tok.contains("@")
                    || tok.contains("://")
                    || !tok.matches("[A-Za-z][A-Za-z0-9_.-]*"
                            + "(/[A-Za-z0-9_.-]{1,64})?"
                            + "(=[A-Za-z0-9_.-]{1,64})?")
                    || counts[0] >= 8
                    || out.length() + tok.length() > 200) {
                counts[3]++;
                continue;
            }
            if (out.length() > 0) {
                out.append(' ');
            }
            out.append(tok);
            counts[0]++;
            String name = tok;
            int cut = tok.length();
            int slash = tok.indexOf('/');
            int eq = tok.indexOf('=');
            if (slash > 0) cut = Math.min(cut, slash);
            if (eq > 0) cut = Math.min(cut, eq);
            name = tok.substring(0, cut);
            if (names.length() > 0) names.append(',');
            names.append(name).append(':')
                    .append(tok.length() - cut);
        }
        return out.toString();
    }

    private static boolean leak250(String merged,
            String fake) {
        String low = merged.toLowerCase(
                java.util.Locale.ROOT);
        String fakeLow = fake.toLowerCase(
                java.util.Locale.ROOT);
        for (String h : hostIds250()) {
            if (h != null && h.length() >= 3) {
                String hl = h.toLowerCase(
                        java.util.Locale.ROOT);
                if (low.contains(hl)
                        && !fakeLow.contains(hl)) {
                    return true;
                }
            }
        }
        return false;
    }

    static void ensureFakeUserAgentOrBlock(WebView webView,
            String where) {
        try {
            WebSettings settings = webView.getSettings();
            String fake = effectiveUserAgent();
            if (settings == null || fake == null || fake.isEmpty()) {
                blockClone(where + ": UA settings/profile unavailable");
                return;
            }
            String current = settings.getUserAgentString();
            synchronized (sMergedUa250) {
                // Early return only for the same profile:
                // if the profile changed, current may be
                // the old merged UA and must be rebuilt
                // with the new fake (audit fix).
                if (fake.equals(current)
                        || current != null && current.equals(
                                sMergedUa250.get(webView))
                                && fake.equals(sLastFakeUa250
                                        .get(webView))) {
                    sLastFakeUa250.put(webView, fake);
                    return;
                }
            }
            // Patch250 merge: profile device part + sanitized
            // app suffix from the guest UA (see above).
            String lastFake;
            synchronized (sMergedUa250) {
                lastFake = sLastFakeUa250.get(webView);
            }
            int[] counts250 = new int[4];
            StringBuilder names250 = new StringBuilder();
            String suffix250 = sanitizeSuffix250(current,
                    fake, lastFake, counts250, names250);
            String merged250 = suffix250.isEmpty() ? fake
                    : fake + " " + suffix250;
            boolean leak250 = leak250(merged250, fake);
            if (leak250) {
                merged250 = fake;
            }
            settings.setUserAgentString(merged250);
            if (merged250.equals(
                    settings.getUserAgentString())) {
                synchronized (sMergedUa250) {
                    sMergedUa250.put(webView, merged250);
                    sLastFakeUa250.put(webView, fake);
                }
                HookAudit.recordPine("Patch250.UaMerge",
                        "BY_DESIGN", where
                                + " appUaLen=" + (current == null
                                        ? -1 : current.length())
                                + " kept=" + counts250[0]
                                + " names=[" + names250 + "]"
                                + " dropDevice=" + counts250[1]
                                + " dropHost=" + counts250[2]
                                + " dropOther=" + counts250[3]
                                + " mergedLen="
                                + merged250.length()
                                + " profilePart=1"
                                + " leakHost=" + (leak250 ? 1 : 0)
                                + " fallbackProfileOnly="
                                + (leak250 ? 1 : 0));
                HookAudit.recordPine("Patch251.UaSuffix",
                        "BY_DESIGN", where + " "
                        + uaShape251(current, fake,
                                lastFake));
                HookAudit.recordPine("WebView.UaGuard", "PROFILE",
                        where + ": UA merged profile+app suffix"
                                + " before load");
                return;
            }
            blockClone(where + ": UA mismatch could not be restored");
        } catch (Throwable e) {
            // Doubt = block, never let a possibly-real UA out.
            blockClone(where + ": UA check failed: "
                    + e.getClass().getSimpleName());
        }
        // Patch207Fix7: link-click / shouldOverrideUrlLoading
        // navigation does not pass loadUrl, so stop any load
        // whose Client Hints are unverified here too. No kill,
        // no throw into the WebViewClient callback.
        try {
            boolean watcher = "uaWatcher".equals(where);
            if (!watcher && !clientHintsVerified207(webView)) {
                applyFakeUserAgentMetadata(webView);
            }
            if (!clientHintsVerified207(webView)
                    && (!watcher || webView.getProgress() < 100)) {
                webView.stopLoading();
                HookAudit.recordPine("Patch207Fix7.ClientHints",
                        "ERROR", where + ": hints unverified, "
                                + "stopLoading");
            }
        } catch (Throwable ignored) {
        }
    }

    // Live WebViews under UA watch. Weak keys: a destroyed
    // WebView drops out on GC, no leak, no unregister call
    // needed from guest code.
    private static final WeakHashMap<WebView, Boolean>
            sGuardedWebViews = new WeakHashMap<>();
    private static boolean sUaWatcherStarted;

    /**
     * Mid-page reset watcher: the navigation guard checks at
     * load entry points and the client wrapper checks at
     * shouldOverrideUrlLoading, but a guest reset after a
     * page starts loading could otherwise ride a subresource
     * request before the next navigation. A main-looper
     * watcher re-verifies every live WebView twice a second
     * (UI thread, where WebSettings access is safe) and
     * restores the profile UA or stops the clone. Started
     * once, only after the first WebView exists.
     */
    private static void registerUaGuardWatcher(WebView webView) {
        synchronized (sGuardedWebViews) {
            sGuardedWebViews.put(webView, Boolean.TRUE);
            if (sUaWatcherStarted) {
                return;
            }
            sUaWatcherStarted = true;
        }
        final Handler handler = new Handler(Looper.getMainLooper());
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                List<WebView> live;
                synchronized (sGuardedWebViews) {
                    live = new ArrayList<>(sGuardedWebViews.keySet());
                }
                for (WebView view : live) {
                    if (view != null) {
                        ensureFakeUserAgentOrBlock(view, "uaWatcher");
                    }
                }
                // Patch207Fix7: ensureFakeUserAgentOrBlock above
                // already stopLoading()s unverified-hints views;
                // the watcher cadence bounds a mid-page leak.

                handler.postDelayed(this, 500);
            }
        }, 500);
    }

    /**
     * Stop this clone process now. Called only when the fake
     * UA cannot be proven in place before navigation (or at
     * WebView construction): the real value must not leave,
     * so the clone does not continue. Records FAILED first
     * so diagnostics show why it closed.
     */
    private static void blockClone(String reason) {
        try {
            HookHealth.recordFailed("fake.WebView.uaGuard",
                    new IllegalStateException(reason
                            + "; clone stopped fail-closed"));
            HookAudit.recordPine("WebView.UaGuard", "ERROR", reason);
        } catch (Throwable ignored) {
        }
        Slog.e(TAG, "UA guard BLOCKED clone: " + reason);
        android.os.Process.killProcess(android.os.Process.myPid());
        System.exit(0);
        // Unreachable in practice; if kill/exit ever returned,
        // throwing still aborts the navigation in beforeCall.
        throw new AssertionError("UA guard blocked: " + reason);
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
                // Patch207Fix7: unverified, navigation blocked.
                markClientHintsUnverified207(webView,
                        "WebSettings unavailable");
                return;
            }
            ParsedUa parsed = parseFakeUserAgent(effectiveUserAgent());
            if (parsed == null) {
                // Patch207Fix7: hand-typed custom UA that does
                // not parse can no longer fail open UA-only;
                // hints would carry the real model, so this
                // view stays unverified and cannot navigate.
                markClientHintsUnverified207(webView,
                        "fake UA does not parse for Client Hints");
                return;
            }
            String model = VirtualUserSettings.effectiveModel();
            if (model == null || model.isEmpty()) {
                markClientHintsUnverified207(webView,
                        "profile model empty");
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
                markClientHintsUnverified207(webView,
                        "WebView classloader unavailable");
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
                markClientHintsUnverified207(webView,
                        "provider factory unavailable");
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
                markClientHintsUnverified207(webView,
                        "supported-features unreadable");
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
                markClientHintsUnverified207(webView,
                        "USER_AGENT_METADATA not supported");
                return;
            }

            // 3. Factory -> converter -> settings handler.
            Method getConverter = factoryIface.getMethod("getWebkitToCompatConverter");
            Object converterHandlerObj = factoryHandler.invoke(null, getConverter, null);
            if (!(converterHandlerObj instanceof InvocationHandler)) {
                markClientHintsUnverified207(webView,
                        "webkit-to-compat converter unavailable");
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
                markClientHintsUnverified207(webView,
                        "settings handler unavailable");
                return;
            }
            InvocationHandler settingsHandler = (InvocationHandler) settingsHandlerObj;

            // 4. Primary: unwrap the delegate (AwSettings) and call
            // setUserAgentMetadataFromMap on it directly. Fallback:
            // the same method via the settings handler itself.
            // Patch 99 (b): on WebView 158 the settings-handler class
            // is WV.vq and has NO getDelegate() method at all
            // (mylog #3, file B:20144: NoSuchMethodException
            // "WV.vq.getDelegate []" at :516, 4x in 20 ms) — the old
            // single-lookup code threw on every WebView and only the
            // handler fallback ever ran. unwrapMetadataTarget() below
            // tries the candidates in order (public getDelegate,
            // declared getDelegate, delegate field, no-arg getter
            // whose return type carries the setter) and returns null
            // when none resolves, so the version-specific lookup can
            // never throw here. The handler fallback is unchanged.
            Class<?> settingsIface = Class.forName(
                    "org.chromium.support_lib_boundary.WebSettingsBoundaryInterface",
                    false, wvLoader);
            Method setMetadata = settingsIface.getMethod(
                    "setUserAgentMetadataFromMap", Map.class);
            boolean set = false;
            Object delegate = null;
            String delegateStrategy = null;
            try {
                String[] strategy = new String[1];
                delegate = unwrapMetadataTarget(settingsHandler, strategy);
                delegateStrategy = strategy[0];
            } catch (Throwable e) {
                // Unexpected throw from the unwrap itself (not a
                // missing method — those return null): fall through
                // to the handler fallback below.
                Slog.d(TAG, "delegate unwrap failed, trying handler fallback", e);
            }
            if (delegate != null) {
                try {
                    // Phone verification needs the real class name:
                    // the research only proves it is PROBABLY
                    // AwSettings, from code reading.
                    Slog.i(TAG, "UserAgentMetadata delegate class: "
                            + delegate.getClass().getName()
                            + " (via " + delegateStrategy + ")");
                    Method setOnDelegate = delegate.getClass().getMethod(
                            "setUserAgentMetadataFromMap", Map.class);
                    setOnDelegate.invoke(delegate, metadata);
                    set = true;
                } catch (Throwable e) {
                    Slog.d(TAG, "delegate setUserAgentMetadataFromMap failed, trying handler fallback", e);
                }
            } else {
                // Honest log, not a silent skip: which WebView, which
                // handler class, and what was missing. The metadata
                // is then still attempted via the handler fallback
                // below, so this is diagnostics, not a failure.
                Slog.w(TAG, "UserAgentMetadata delegate unwrap failed on WebView "
                        + webViewVersionString(webView)
                        + " (settings handler " + settingsHandler.getClass().getName()
                        + "): no getDelegate() method, no delegate field and no "
                        + "no-arg getter whose return type carries "
                        + "setUserAgentMetadataFromMap; using handler fallback");
            }
            if (!set) {
                settingsHandler.invoke(null, setMetadata, new Object[]{metadata});
            }

            // 5. Patch207Fix7 strict round-trip: verified only
            // when MODEL / PLATFORM_VERSION / FULL_VERSION read
            // back exactly as set for the current profile. Any
            // unreadable or mismatched read-back leaves this
            // view unverified (navigation blocked), and must
            // NOT recordOk / clear a stale FAILED.
            boolean verified207 = false;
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
                    String rtPlatformStr = rtPlatform == null
                            ? null : String.valueOf(rtPlatform);
                    verified207 = model.equals(rtModel)
                            && rtPlatformStr != null
                            && (parsed.androidVersion.equals(
                                        rtPlatformStr)
                                    || rtPlatformStr.startsWith(
                                            parsed.androidVersion
                                                    + "."))
                            && parsed.chromeFull.equals(
                                    rtFull == null ? null
                                            : String.valueOf(rtFull));
                    if (verified207) {
                        auditValue = String.valueOf(rtModel)
                                + " / Android "
                                + String.valueOf(rtPlatform)
                                + " / Chrome " + parsed.chromeMajor;
                    }
                }
            } catch (Throwable e) {
                Slog.d(TAG, "UserAgentMetadata round-trip read failed", e);
            }
            if (!verified207) {
                markClientHintsUnverified207(webView,
                        "round-trip mismatch/unreadable for "
                                + auditValue);
                return;
            }
            synchronized (sClientHintsVerified) {
                sClientHintsVerified.put(webView,
                        model + "|" + parsed.androidVersion + "|"
                                + parsed.chromeFull);
            }
            HookAudit.recordPine("WebView.UserAgentMetadata", "PROFILE", auditValue);
            HookAudit.recordPine("Patch207Fix7.ClientHints",
                    "PROFILE", "verified " + auditValue);
            // Patch206: success clears stale FAILED poison.
            HookHealth.recordOk("fake.WebView.uaGuard",
                    "Patch207Fix7 metadata verified");
        } catch (Throwable e) {
            // Patch202Fix7: Client Hints failure is no longer
            // silent fail-open; record FAILED (gate-critical)
            // so real model hints cannot ride unnoticed.
            Slog.e(TAG, "apply fake UserAgentMetadata failed", e);
            HookAudit.recordPine("Patch202Fix7.ClientHints",
                    "ERROR", String.valueOf(e));
            markClientHintsUnverified207(webView,
                    "apply failed: " + e);
        }
    }

    // ------------------------------------------------------------------
    // Patch 99 (b) — WebView 158 delegate unwrap fallbacks.
    //
    // The settings-handler class is provider-obfuscated and changes
    // between WebView versions (WV.vq on 158.0.8127.92, something else
    // on older/newer builds), so NO class or member name is hard-coded
    // here as the one true answer: the candidates below are tried in
    // order and the first one that yields a target carrying
    // setUserAgentMetadataFromMap(Map) wins. A candidate that does not
    // exist on this WebView version simply does not match — it never
    // throws. Returns null (with strategy[0] left null) when nothing
    // resolves; the caller then uses the handler fallback.
    // ------------------------------------------------------------------

    /**
     * True when instances of {@code clazz} (or its superclasses) carry
     * a setUserAgentMetadataFromMap(Map) method — i.e. the value is a
     * usable metadata target. Lookup is by method name on the runtime
     * class, never by a hard-coded Chromium class name.
     */
    private static boolean hasMetadataSetter(Class<?> clazz) {
        while (clazz != null) {
            try {
                clazz.getMethod("setUserAgentMetadataFromMap", Map.class);
                return true;
            } catch (NoSuchMethodException ignored) {
                // Try the superclass: the setter may be declared there.
            }
            clazz = clazz.getSuperclass();
        }
        return false;
    }

    /**
     * Find the object behind a WebSettings boundary handler that can
     * take setUserAgentMetadataFromMap(Map), trying in order:
     * <ol>
     * <li>public {@code getDelegate()} (the pre-158 shape);</li>
     * <li>declared {@code getDelegate()} made accessible (158 may
     * have made it non-public rather than removing it);</li>
     * <li>any declared field of the handler class (or a superclass)
     * whose value carries the setter (a renamed delegate field —
     * the field NAME is never assumed);</li>
     * <li>any declared no-arg method whose DECLARED return type
     * carries the setter (a renamed getter — the method is only
     * invoked after its return type proves it can be the delegate,
     * so no arbitrary method is ever called blind).</li>
     * </ol>
     * On success strategy[0] names the winning candidate
     * ("getDelegate", "getDelegate[declared]", "field:<name>" or
     * "method:<name>") for the Slog.i line at the call site.
     */
    private static Object unwrapMetadataTarget(
            InvocationHandler settingsHandler, String[] strategy) {
        Class<?> handlerClass = settingsHandler.getClass();
        // 1. Public getDelegate() — the shape the code was written for.
        try {
            Method getDelegate = handlerClass.getMethod("getDelegate");
            Object delegate = getDelegate.invoke(settingsHandler);
            if (delegate != null && hasMetadataSetter(delegate.getClass())) {
                strategy[0] = "getDelegate";
                return delegate;
            }
        } catch (Throwable ignored) {
            // Absent (WebView 158: WV.vq has no such method) or
            // unusable — fall through to the next candidate.
        }
        // 2. Declared getDelegate() — same name, no longer public.
        try {
            Method getDelegate = handlerClass.getDeclaredMethod("getDelegate");
            getDelegate.setAccessible(true);
            Object delegate = getDelegate.invoke(settingsHandler);
            if (delegate != null && hasMetadataSetter(delegate.getClass())) {
                strategy[0] = "getDelegate[declared]";
                return delegate;
            }
        } catch (Throwable ignored) {
            // Absent or unusable — fall through.
        }
        // 3. Delegate field — any field whose value carries the setter.
        // The field name is obfuscated per WebView version, so it is
        // matched by the VALUE's type, never by name.
        for (Class<?> c = handlerClass; c != null; c = c.getSuperclass()) {
            Field[] fields;
            try {
                fields = c.getDeclaredFields();
            } catch (Throwable ignored) {
                continue;
            }
            for (Field field : fields) {
                try {
                    field.setAccessible(true);
                    Object value = field.get(settingsHandler);
                    if (value != null && hasMetadataSetter(value.getClass())) {
                        strategy[0] = "field:" + field.getName();
                        return value;
                    }
                } catch (Throwable ignored) {
                    // Unreadable field — try the next one.
                }
            }
        }
        // 4. No-arg getter whose DECLARED return type carries the
        // setter. The return-type check runs BEFORE any invocation,
        // so methods that cannot be the delegate are never called.
        // Object's own methods (getClass, hashCode, ...) cannot match:
        // their return types carry no such setter.
        for (Class<?> c = handlerClass; c != null; c = c.getSuperclass()) {
            Method[] methods;
            try {
                methods = c.getDeclaredMethods();
            } catch (Throwable ignored) {
                continue;
            }
            for (Method method : methods) {
                try {
                    if (method.getParameterTypes().length != 0) continue;
                    if ("getDelegate".equals(method.getName())) continue;
                    if (!hasMetadataSetter(method.getReturnType())) continue;
                    method.setAccessible(true);
                    Object value = method.invoke(settingsHandler);
                    if (value != null && hasMetadataSetter(value.getClass())) {
                        strategy[0] = "method:" + method.getName();
                        return value;
                    }
                } catch (Throwable ignored) {
                    // Getter threw or returned unusable — next one.
                }
            }
        }
        return null;
    }

    /**
     * The running WebView's version ("158.0.8127.92" etc.) for honest
     * diagnostics, or "?" when it cannot be read. Public API 21+
     * (WebView.getCurrentWebViewPackage), guarded — a failure here
     * must never break the hook that asked.
     */
    private static String webViewVersionString(WebView webView) {
        try {
            android.content.pm.PackageInfo info =
                    WebView.getCurrentWebViewPackage();
            if (info != null && info.versionName != null) {
                return info.versionName + " (code " + info.versionCode + ")";
            }
        } catch (Throwable ignored) {
            // Fall through to "?".
        }
        return "?";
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
     * Patch 99 (b): the factory InvocationHandler with NO feature
     * gate — the caller decides what the feature list means. Split
     * out of the old gated lookup so applyProxyOverride can tell
     * "factory unreachable" apart from "feature absent": on
     * WebView 158 getSupportedFeatures() answers fine but the list
     * has NO "PROXY_OVERRIDE" (mylog #3, file B:20271/20415/20548/
     * 20669, 4x in 20 ms), and the old code could not tell whether
     * the feature was genuinely gone or the gate itself was stale.
     * Returns null when the glue entry or the factory cannot be
     * reached at all.
     */
    private static InvocationHandler getFactoryHandler(ClassLoader wvLoader) {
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
            return (InvocationHandler) factoryHandlerObj;
        } catch (Throwable e) {
            Slog.d(TAG, "factory handler unavailable", e);
            return null;
        }
    }

    /**
     * Patch 99 (b): does the factory's getSupportedFeatures() list
     * contain {@code feature}? TRUE = listed, FALSE = answered but
     * not listed, null = the feature list could not be read at all
     * (factory call failed / not a String[]). A FALSE is NOT proof
     * the boundary is gone — the list is provider-maintained and may
     * lag the boundary interface — so callers try the direct path
     * anyway instead of silently skipping.
     */
    private static Boolean isFeatureSupported(
            InvocationHandler factoryHandler, ClassLoader wvLoader, String feature) {
        try {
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
                    return Boolean.TRUE;
                }
            }
            return Boolean.FALSE;
        } catch (Throwable e) {
            Slog.d(TAG, "getSupportedFeatures for " + feature + " unreadable", e);
            return null;
        }
    }

    /** True once the process-wide proxy-override-unsupported warning was logged. */
    private static volatile boolean sProxyUnsupportedLogged;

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
            InvocationHandler factoryHandler = getFactoryHandler(wvLoader);
            if (factoryHandler == null) {
                Slog.d(TAG, "PROXY_OVERRIDE not supported by this WebView");
                return;
            }
            // Patch 99 (b): on WebView 158 the feature gate says NO —
            // getSupportedFeatures() answers but lists no
            // "PROXY_OVERRIDE" — while the boundary interface may
            // still be there (the list is provider-maintained and can
            // lag the interface). A gate NO is therefore NOT a silent
            // skip: log it honestly once per process (WebView version
            // + what is missing) and try getProxyController() directly.
            // If the boundary is genuinely gone, that call throws
            // NoSuchMethodException, the catch below logs ERROR +
            // HookAudit ERROR, and sProxyOverrideAttempted stays unset
            // (Patch 89: the next WebView retries).
            Boolean supported = isFeatureSupported(
                    factoryHandler, wvLoader, "PROXY_OVERRIDE");
            if (supported == null || !supported.booleanValue()) {
                if (!sProxyUnsupportedLogged) {
                    sProxyUnsupportedLogged = true;
                    Slog.w(TAG, "PROXY_OVERRIDE not listed by getSupportedFeatures "
                            + "on WebView " + webViewVersionString(webView)
                            + " (feature " + (supported == null ? "unreadable" : "absent")
                            + "); trying getProxyController() directly — "
                            + "if the boundary is gone this fails openly below, "
                            + "and the per-clone proxy is NOT applied to WebViews");
                }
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
            applyProxyOverrideViaHandler(proxyHandler, wvLoader);
        } catch (Throwable e) {
            // Fail-open: only the WebView proxy is not set.
            // WebView construction must never break because of it.
            Slog.e(TAG, "apply WebView proxy override failed", e);
            HookAudit.recordPine("WebView.ProxyOverride", "ERROR",
                    "override failed: " + e);
        }
    }

    /**
     * Patch 99 (b): the set/clear half of applyProxyOverride, factored
     * out so the feature-gated path and the direct path share one
     * implementation. Returns true on success (and marks
     * sProxyOverrideAttempted); throws on any boundary failure, so
     * the caller logs it and retries on the next WebView (Patch 89).
     */
    private static boolean applyProxyOverrideViaHandler(
            InvocationHandler proxyHandler, ClassLoader wvLoader) throws Throwable {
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
        return true;
    }

    private static String preview(String ua) {
        if (ua == null) {
            return "-";
        }
        return ua.length() > 120 ? ua.substring(0, 120) : ua;
    }
}
