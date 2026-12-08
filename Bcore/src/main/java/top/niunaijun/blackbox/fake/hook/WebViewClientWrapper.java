package top.niunaijun.blackbox.fake.hook;

import android.graphics.Bitmap;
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
 * the wrapped original client, with no try/catch — the original's
 * exceptions propagate exactly as they would without the wrapper.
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
        return mOriginal.shouldOverrideUrlLoading(view, url);
    }

    @Override
    public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
        return mOriginal.shouldOverrideUrlLoading(view, request);
    }

    @Override
    public void onPageStarted(WebView view, String url, Bitmap favicon) {
        mOriginal.onPageStarted(view, url, favicon);
    }

    @Override
    public void onPageFinished(WebView view, String url) {
        mOriginal.onPageFinished(view, url);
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
        mOriginal.onReceivedError(view, errorCode, description, failingUrl);
    }

    @Override
    public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
        mOriginal.onReceivedError(view, request, error);
    }

    @Override
    public void onReceivedHttpError(WebView view, WebResourceRequest request,
            WebResourceResponse errorResponse) {
        mOriginal.onReceivedHttpError(view, request, errorResponse);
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
