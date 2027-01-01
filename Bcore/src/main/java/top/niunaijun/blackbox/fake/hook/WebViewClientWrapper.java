package top.niunaijun.blackbox.fake.hook;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Message;
import android.view.KeyEvent;
import android.webkit.ClientCertRequest;
import android.webkit.HttpAuthHandler;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SafeBrowsingResponse;
import android.webkit.SslErrorHandler;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import top.niunaijun.blackbox.app.HookAudit;

import java.io.File;
import java.io.FileOutputStream;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.LiveTrace;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Patch 99: delegating {@link WebViewClient} wrapper that survives a
 * renderer-process death instead of letting Chromium kill the host app.
 *
 * <p>Why this exists: when Mako taps Task, Chromium's renderer
 * (sandboxed_process0, :p1) dies and {@code AwBrowserTerminator}
 * kills the whole host app with "Render process kill (OOM or update)
 * wasn't handed by all associated webviews, killing application"
 * (mylog #3, B:22819). The WebViewClient API for exactly this case is
 * {@link #onRenderProcessGone(WebView, RenderProcessGoneDetail)}
 * (API 26+): returning {@code true} means the app handled the death,
 * so Chromium does NOT kill the app — the WebView goes blank and
 * reloadable instead. The default implementation returns
 * {@code false} (= kill the app), which is what Mako gets today.
 *
 * <p>How it is installed: {@link WebViewUserAgentHook} Pine-hooks
 * {@code WebView.setWebViewClient(WebViewClient)} and replaces the
 * app-supplied client with a wrapper around it, at set-time — not at
 * construction time, because Flutter's {@code webview_flutter} sets
 * its own client after constructing the WebView, which would
 * overwrite a construction-time wrapper. A construction-time safety
 * net installs a wrapper (delegating to a default client) when the
 * app never sets a client at all.
 *
 * <p>Rules this wrapper follows (Patch 29's risk list):
 * <ul>
 * <li>Every method except {@code onRenderProcessGone} forwards to
 * the wrapped original client, with no try/catch around the forward
 * itself — the original's exceptions propagate exactly as they
 * would without the wrapper.
 * <li>Patch 104 (P104-1): the three error callbacks
 * ({@code onReceivedError} x2, {@code onReceivedHttpError}) log
 * first (Slog + AppLogger diary, never throws, host+path only),
 * then forward unwrapped — the original's exceptions still
 * propagate exactly as before.
 * <li>{@code onRenderProcessGone} never calls the original and
 * never throws: it logs (Slog + LiveTrace, including
 * {@code didCrash()}) and always returns {@code true}. No
 * auto-reload is attempted from inside the callback — the WebView
 * is in a dead-renderer state and a reload there is unproven; the
 * app (Flutter) can reload or recreate it.
 * <li>{@code null} is never wrapped ({@code setWebViewClient(null)}
 * passes through). An already-wrapped client is returned as-is
 * (no double-wrapping).
 * <li>{@code WebView.getWebViewClient()} is hooked alongside to
 * return the original client, so app code comparing the returned
 * client with the one it set sees the same object.
 * <li>Install is gated on SDK &ge; 26
 * ({@code Build.VERSION_CODES.O}) — {@code RenderProcessGoneDetail}
 * and {@code getWebViewClient()} do not exist below API 26.
 * </ul>
 *
 * <p>What this does NOT do: it does not fix the underlying
 * renderer-bind failure (the ChildProcessService connection never
 * establishes — see the Patch 99 bind investigation). The Task page
 * may still fail to load until the bind is fixed; this only stops
 * the bind failure from killing the whole app. Phone proof required:
 * Task tap must NOT kill Mako, and a LiveTrace
 * {@code WebView.onRenderProcessGone} line must prove the handler
 * returned {@code true}.
 */
public class WebViewClientWrapper extends WebViewClient {

    private static final String TAG = "WebViewClientWrapper";

    // Patch225: set once a WebView exists in this process,
    // so the pause/stop cookie flush never initialises the
    // WebView provider in a process that never used one.
    private static final java.util.concurrent.atomic
            .AtomicBoolean sWebViewUsed225 =
            new java.util.concurrent.atomic.AtomicBoolean();

    public static void markWebViewUsed225() {
        sWebViewUsed225.set(true);
    }

    /**
     * Patch225: flush cookies to disk on activity
     * pause/stop. Page-finish + delayed flush (Patch221/
     * 223) miss an SPA login completed after the last
     * onPageFinished when the user backgrounds/kills the
     * clone; Chromium otherwise keeps the cookie only in
     * memory and the next start looks logged out. No-op
     * until a WebView was used in this process. Marker is
     * stage name only, never cookie names/values here.
     */
    public static void flushCookies225(String stage225) {
        if (!sWebViewUsed225.get()) {
            return;
        }
        try {
            android.webkit.CookieManager.getInstance().flush();
            HookAudit.recordPine(
                    "Patch225.FlushOn" + stage225, "BY_DESIGN",
                    "flushed stage=" + stage225);
        } catch (Throwable ignored225) {
        }
    }

    /** The app-supplied client. Never null (defaults to a plain client). */
    private final WebViewClient mOriginal;

    public WebViewClientWrapper(WebViewClient original) {
        mOriginal = original != null ? original : new WebViewClient();
    }

    /** The wrapped original client, for the getWebViewClient hook. */
    public WebViewClient getOriginal() {
        return mOriginal;
    }

    /**
     * Wrap a client unless it is null or already wrapped.
     * Never throws.
     */
    public static WebViewClient wrap(WebViewClient client) {
        markWebViewUsed225();
        if (client == null || client instanceof WebViewClientWrapper) {
            return client;
        }
        return new WebViewClientWrapper(client);
    }

    // ------------------------------------------------------------------
    // The one method that matters: renderer death is HANDLED, so
    // Chromium must not kill the host app. Never calls the original
    // (its default returns false = kill), never throws.
    // ------------------------------------------------------------------
    @Override
    public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
        boolean crashed = false;
        try {
            crashed = detail != null && detail.didCrash();
        } catch (Throwable ignored) {
            // crashed stays false: the log below still fires.
        }
        try {
            Slog.w(TAG, "Patch 99: renderer process gone (crashed=" + crashed
                    + "), handled=true, host app survives");
        } catch (Throwable ignored) {
            // Logging must never break the callback.
        }
        try {
            LiveTrace.record("WebView.onRenderProcessGone", "BY_DESIGN",
                    "crashed=" + crashed, true, "handled");
        } catch (Throwable ignored) {
            // Audit must never break the callback.
        }
        return true;
    }

    // ------------------------------------------------------------------
    // Everything below forwards to the original client, unchanged.
    // No try/catch: the original's exceptions propagate exactly as
    // they would without the wrapper.
    // ------------------------------------------------------------------
    @Override
    public boolean shouldOverrideUrlLoading(WebView view, String url) {
        // Fail-closed UA guard: internal link navigation does
        // not pass through loadUrl, so re-verify here too.
        WebViewUserAgentHook.ensureFakeUserAgentOrBlock(
                view, "shouldOverrideUrlLoading");
        return mOriginal.shouldOverrideUrlLoading(view, url);
    }

    @Override
    public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
        WebViewUserAgentHook.ensureFakeUserAgentOrBlock(
                view, "shouldOverrideUrlLoading");
        return mOriginal.shouldOverrideUrlLoading(view, request);
    }

    @Override
    public void onPageStarted(WebView view, String url, Bitmap favicon) {
        mOriginal.onPageStarted(view, url, favicon);
    }

    @Override
    public void onPageFinished(WebView view, String url) {
        markWebViewUsed225();
        mOriginal.onPageFinished(view, url);
        // Patch221: flush cookies to disk after every page
        // finish; without flush a force-stop loses the login
        // cookie (Patch220 enabled cookies but never flushed).
        try {
            android.webkit.CookieManager.getInstance().flush();
            HookAudit.recordPine("Patch222.CookieFlush",
                    "BY_DESIGN", "flushed onPageFinished");
        } catch (Throwable ignored221) {
        }
        // Patch223: privacy-safe login diagnostics (names and
        // lengths only, never values) + delayed flush for SPA
        // login XHR completing after onPageFinished.
        try {
            android.webkit.CookieManager cm223 =
                    android.webkit.CookieManager.getInstance();
            String host223 = url == null ? "" : url;
            HookAudit.recordPine("Patch223.CookieNames",
                    "BY_DESIGN", "page=" + cookieNames223(
                            cm223.getCookie(host223))
                            + " api=" + cookieNames223(cm223
                                    .getCookie(
                                            "https://api.matchu.app")));
            view.evaluateJavascript(
                    "(function(){try{var k=[];"
                    + "for(var i=0;i<localStorage.length;i++)"
                    + "{var n=localStorage.key(i);"
                    + "k.push(n+':'+(localStorage.getItem(n)||'')"
                    + ".length);}return k.join(',');}"
                    + "catch(e){return 'err:'+e;}})()",
                    value223 -> HookAudit.recordPine(
                            "Patch223.LocalStorageKeys",
                            "BY_DESIGN", String.valueOf(value223)));
            // Patch240: CookieNames at onPageFinished fires
            // before the SPA login XHR returns, so "none" there
            // never proved cookies stay absent. Recheck at +5s
            // and +35s (past the app's 30000ms API timeout)
            // under distinct marker names so HookAudit dedup
            // cannot swallow the changed value. Names/lengths
            // only, never values.
            final String pageUrl240 = host223;
            android.os.Handler handler240 = new android.os.Handler(
                    android.os.Looper.getMainLooper());
            handler240.postDelayed(() -> {
                try {
                    android.webkit.CookieManager
                            .getInstance().flush();
                    HookAudit.recordPine(
                            "Patch223.DelayedFlush",
                            "BY_DESIGN", "flushed +5s");
                    android.webkit.CookieManager cm240 =
                            android.webkit.CookieManager
                                    .getInstance();
                    HookAudit.recordPine(
                            "Patch240.CookieRecheck5",
                            "BY_DESIGN", "page=" + cookieNames223(
                                    cm240.getCookie(pageUrl240))
                                    + " api=" + cookieNames223(cm240
                                            .getCookie(
                                                    "https://api.matchu.app")));
                } catch (Throwable ignored240) {
                }
            }, 5000);
            handler240.postDelayed(() -> {
                try {
                    android.webkit.CookieManager cm240 =
                            android.webkit.CookieManager
                                    .getInstance();
                    cm240.flush();
                    HookAudit.recordPine(
                            "Patch240.CookieRecheck35",
                            "BY_DESIGN", "page=" + cookieNames223(
                                    cm240.getCookie(pageUrl240))
                                    + " api=" + cookieNames223(cm240
                                            .getCookie(
                                                    "https://api.matchu.app")));
                } catch (Throwable ignored240) {
                }
            }, 35000);
        } catch (Throwable ignored223) {
        }
    }

    private static String cookieNames223(String cookies) {
        if (cookies == null || cookies.isEmpty()) {
            return "none";
        }
        StringBuilder out223 = new StringBuilder();
        for (String part223 : cookies.split(";")) {
            String trimmed223 = part223.trim();
            int eq223 = trimmed223.indexOf('=');
            if (eq223 > 0) {
                if (out223.length() > 0) {
                    out223.append(',');
                }
                out223.append(trimmed223.substring(0, eq223))
                        .append(':')
                        .append(trimmed223.length() - eq223 - 1);
            }
        }
        return out223.length() == 0 ? "none" : out223.toString();
    }

    @Override
    public void onLoadResource(WebView view, String url) {
        mOriginal.onLoadResource(view, url);
    }

    @Override
    public void onPageCommitVisible(WebView view, String url) {
        mOriginal.onPageCommitVisible(view, url);
    }

    @Override
    public WebResourceResponse shouldInterceptRequest(WebView view, String url) {
        return mOriginal.shouldInterceptRequest(view, url);
    }

    @Override
    public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
        return mOriginal.shouldInterceptRequest(view, request);
    }

    @Override
    public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
        logReceivedErrorDeprecated(errorCode, description, failingUrl);
        mOriginal.onReceivedError(view, errorCode, description, failingUrl);
    }

    @Override
    public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
        logReceivedError(request, error);
        mOriginal.onReceivedError(view, request, error);
    }

    @Override
    public void onReceivedHttpError(WebView view, WebResourceRequest request,
            WebResourceResponse errorResponse) {
        logReceivedHttpError(request, errorResponse);
        mOriginal.onReceivedHttpError(view, request, errorResponse);
    }

    // ------------------------------------------------------------------
    // Patch 104 (P104-1): HTTP-failure diagnostics. Chromium surfaces
    // net::ERR_HTTP_RESPONSE_CODE_FAILURE ONLY through these
    // WebViewClient callbacks, never through logcat, so the exact
    // status / error code is otherwise unknowable (Diagnostics #27).
    // Both onReceivedError overloads AND onReceivedHttpError are
    // logged — it is not established which one carries this failure.
    // Every failure is logged, main-frame and sub-frame (marked).
    // Logging never throws and never wraps the forward above: the
    // original's exceptions still propagate exactly as before.
    // URL value is host + path ONLY — query and fragment are never
    // logged (same privacy rule as the Patch 93 loadUrl hook).
    // ------------------------------------------------------------------
    private void logReceivedErrorDeprecated(int errorCode, String description, String failingUrl) {
        try {
            String msg = "Patch104 WebView onReceivedError(deprecated): code=" + errorCode
                    + " desc=" + flat(description)
                    + " url=" + hostAndPath(failingUrl)
                    + " mainFrame=unknown";
            logHttpFailure(msg);
        } catch (Throwable ignored) {
            // Diagnostic only — the forward still runs.
        }
    }

    private void logReceivedError(WebResourceRequest request, WebResourceError error) {
        try {
            int code = -1;
            if (error != null) {
                try {
                    code = error.getErrorCode();
                } catch (Throwable ignored) {
                    // code stays -1: the line below still fires.
                }
            }
            String desc = "null";
            if (error != null) {
                try {
                    desc = flat(error.getDescription());
                } catch (Throwable ignored) {
                    // desc stays "null": the line below still fires.
                }
            }
            boolean mainFrame = false;
            boolean mainFrameKnown = false;
            if (request != null) {
                try {
                    mainFrame = request.isForMainFrame();
                    mainFrameKnown = true;
                } catch (Throwable ignored) {
                    // mainFrame stays unknown: the line below still fires.
                }
            }
            String msg = "Patch104 WebView onReceivedError: code=" + code
                    + " desc=" + desc
                    + " url=" + hostAndPath(request == null ? null : request.getUrl())
                    + " mainFrame=" + (mainFrameKnown ? String.valueOf(mainFrame) : "unknown");
            logHttpFailure(msg);
        } catch (Throwable ignored) {
            // Diagnostic only — the forward still runs.
        }
    }

    private void logReceivedHttpError(WebResourceRequest request, WebResourceResponse errorResponse) {
        try {
            int status = -1;
            if (errorResponse != null) {
                try {
                    status = errorResponse.getStatusCode();
                } catch (Throwable ignored) {
                    // status stays -1: the line below still fires.
                }
            }
            boolean mainFrame = false;
            boolean mainFrameKnown = false;
            if (request != null) {
                try {
                    mainFrame = request.isForMainFrame();
                    mainFrameKnown = true;
                } catch (Throwable ignored) {
                    // mainFrame stays unknown: the line below still fires.
                }
            }
            String msg = "Patch104 WebView onReceivedHttpError: status=" + status
                    + " url=" + hostAndPath(request == null ? null : request.getUrl())
                    + " mainFrame=" + (mainFrameKnown ? String.valueOf(mainFrame) : "unknown");
            logHttpFailure(msg);
        } catch (Throwable ignored) {
            // Diagnostic only — the forward still runs.
        }
    }

    /** One line to logcat AND the AppLogger diary (same content both places). Never throws. */
    private void logHttpFailure(String msg) {
        try {
            Slog.w(TAG, msg);
        } catch (Throwable ignored) {
            // Logging must never break the callback.
        }
        appendDiaryLine(msg);
    }

    /** Null-safe single-line text: null stays "null", newlines flattened so one event stays one diary line. */
    private static String flat(CharSequence value) {
        if (value == null) {
            return "null";
        }
        return value.toString().replace('\n', ' ').replace('\r', ' ');
    }

    /** Host + path of a URL, never query or fragment; "null"/"unparseable" when absent. */
    private static String hostAndPath(Uri uri) {
        if (uri == null) {
            return "null";
        }
        return hostAndPath(uri.toString());
    }

    private static String hostAndPath(String url) {
        if (url == null) {
            return "null";
        }
        try {
            Uri uri = Uri.parse(url);
            String host = uri.getHost();
            String path = uri.getPath();
            if (host == null) {
                return "unparseable";
            }
            return path == null ? host : host + path;
        } catch (Throwable ignored) {
            return "unparseable";
        }
    }

    /**
     * Patch 104 (P104-2): append one line to the AppLogger diary
     * (filesDir/diagnostics/clonelab-diagnostics.log) — the file the
     * Diagnostics export reads. Bcore cannot import
     * com.clonelab.app.util.AppLogger (the app module depends on
     * Bcore, not vice versa), so this writes the file directly,
     * exactly like BPackageManagerService.writeWebViewRendererStateFile
     * (P103-3a): FileOutputStream in append mode, open/write/close
     * per line, so the line is on disk the moment the call returns.
     * Best effort — never throws.
     */
    private static void appendDiaryLine(String line) {
        try {
            Context ctx = BlackBoxCore.getContext();
            if (ctx == null || ctx.getFilesDir() == null) {
                return;
            }
            File dir = new File(ctx.getFilesDir(), "diagnostics");
            if (!dir.exists()) {
                dir.mkdirs();
            }
            File diary = new File(dir, "clonelab-diagnostics.log");
            try (FileOutputStream stream = new FileOutputStream(diary, true)) {
                stream.write((line + "\n").getBytes("UTF-8"));
            }
        } catch (Throwable ignored) {
            // Diagnostics only — never break the WebView callback.
        }
    }

    @Override
    public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
        mOriginal.onReceivedSslError(view, handler, error);
    }

    @Override
    public void onReceivedClientCertRequest(WebView view, ClientCertRequest request) {
        mOriginal.onReceivedClientCertRequest(view, request);
    }

    @Override
    public void onReceivedHttpAuthRequest(WebView view, HttpAuthHandler handler,
            String host, String realm) {
        mOriginal.onReceivedHttpAuthRequest(view, handler, host, realm);
    }

    @Override
    public void onReceivedLoginRequest(WebView view, String realm, String account, String args) {
        mOriginal.onReceivedLoginRequest(view, realm, account, args);
    }

    @Override
    public void onScaleChanged(WebView view, float oldScale, float newScale) {
        mOriginal.onScaleChanged(view, oldScale, newScale);
    }

    @Override
    public void onUnhandledKeyEvent(WebView view, KeyEvent event) {
        mOriginal.onUnhandledKeyEvent(view, event);
    }

    @Override
    public boolean shouldOverrideKeyEvent(WebView view, KeyEvent event) {
        return mOriginal.shouldOverrideKeyEvent(view, event);
    }

    @Override
    public void onFormResubmission(WebView view, Message dontResend, Message resend) {
        mOriginal.onFormResubmission(view, dontResend, resend);
    }

    @Override
    public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
        mOriginal.doUpdateVisitedHistory(view, url, isReload);
    }

    @Override
    public void onSafeBrowsingHit(WebView view, WebResourceRequest request,
            int threatType, SafeBrowsingResponse callback) {
        mOriginal.onSafeBrowsingHit(view, request, threatType, callback);
    }
}
