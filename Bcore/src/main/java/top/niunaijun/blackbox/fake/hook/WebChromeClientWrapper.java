package top.niunaijun.blackbox.fake.hook;

import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Message;
import android.view.View;
import android.webkit.ConsoleMessage;
import android.webkit.GeolocationPermissions;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebStorage;
import android.webkit.WebView;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import top.niunaijun.blackbox.app.HookAudit;

/**
 * Patch243: delegating {@link WebChromeClient} wrapper whose only
 * job is JS console capture into the diagnostics export.
 *
 * <p>Why: the app's own JS log is the timeout evidence
 * ({@code timeout of 30000ms exceeded}, user/info result,
 * {@code callHander: getAppUser}), but it only reached logcat,
 * and the export's logcat tail is truncated — log __24 had no
 * console channel at all, so "no timeout line" proved nothing.
 * Capture-then-forward, return value is the original's exactly
 * (returning true would silence logcat, calling super would
 * drop the app's handler).
 *
 * <p>Privacy: HookAudit values are NOT redacted by the export,
 * so redaction happens here, before recordPine: URLs collapse
 * to host+path (query/fragment never logged), key=value
 * secrets are masked, opaque runs of 24+ chars become
 * {@code <redacted:len=N>}, value capped at 160 chars.
 *
 * <p>Flood: total counter first; past 500 messages capture is
 * skipped entirely. Distinct messages (level+source host+
 * length+hash, raw text never stored) emit at most 60 per
 * process, a repeat only after 20s (timeout retry timing),
 * 100 emits total. Summary via {@link #consoleSummary243()}.
 *
 * <p>No constructor safety-net: only an app-set chrome client
 * is wrapped, so default dialog/permission/file-chooser
 * behaviour never changes. Every other method forwards
 * unwrapped; the original's exceptions propagate.
 */
public class WebChromeClientWrapper extends WebChromeClient {

    private final WebChromeClient mOriginal;

    private static final AtomicInteger sTotal243 =
            new AtomicInteger();
    private static final AtomicInteger sEmitted243 =
            new AtomicInteger();
    private static final ConcurrentHashMap<String, Long>
            sSeen243 = new ConcurrentHashMap<>();

    public WebChromeClientWrapper(WebChromeClient original) {
        mOriginal = original != null ? original
                : new WebChromeClient();
    }

    public WebChromeClient getOriginal() {
        return mOriginal;
    }

    public static WebChromeClient wrap(WebChromeClient client) {
        if (client == null
                || client instanceof WebChromeClientWrapper) {
            return client;
        }
        return new WebChromeClientWrapper(client);
    }

    public static String consoleSummary243() {
        return "total=" + sTotal243.get()
                + " distinct=" + sSeen243.size()
                + " emitted=" + sEmitted243.get();
    }

    private static void capture243(String level243,
                                   String message243,
                                   int line243,
                                   String source243) {
        try {
            int total243 = sTotal243.incrementAndGet();
            if (total243 > 500 || message243 == null) {
                return;
            }
            String srcHost243 = hostOnly243(source243);
            String key243 = level243 + "|" + srcHost243 + "|"
                    + message243.length() + "|"
                    + message243.hashCode();
            long now243 = System.currentTimeMillis();
            Long last243 = sSeen243.get(key243);
            boolean first243 = last243 == null;
            if (first243) {
                if (sSeen243.size() >= 200) {
                    return;
                }
                sSeen243.put(key243, now243);
                if (sSeen243.size() > 60
                        && sEmitted243.get() >= 60) {
                    return;
                }
            } else {
                if (now243 - last243 < 20000L) {
                    return;
                }
                sSeen243.put(key243, now243);
            }
            if (sEmitted243.incrementAndGet() > 100) {
                return;
            }
            String value243 = "level=" + level243
                    + " line=" + line243
                    + " src=" + hostAndPath243(source243)
                    + " msg=" + redact243(message243);
            if (value243.length() > 160) {
                value243 = value243.substring(0, 160);
            }
            HookAudit.recordPine(
                    "Patch243.Console." + level243,
                    "BY_DESIGN", value243);
        } catch (Throwable ignored243) {
            // Capture must never break the callback.
        }
    }

    private static String hostOnly243(String url243) {
        try {
            if (url243 == null) return "null";
            String host243 = Uri.parse(url243).getHost();
            return host243 == null ? "unparseable" : host243;
        } catch (Throwable ignored243) {
            return "unparseable";
        }
    }

    private static String hostAndPath243(String url243) {
        try {
            if (url243 == null) return "null";
            Uri uri243 = Uri.parse(url243);
            String host243 = uri243.getHost();
            if (host243 == null) return "unparseable";
            String path243 = uri243.getPath();
            String out243 = path243 == null ? host243
                    : host243 + path243;
            return out243.length() > 60
                    ? out243.substring(0, 60) : out243;
        } catch (Throwable ignored243) {
            return "unparseable";
        }
    }

    // Redact before HookAudit: the export does not redact
    // the HOOK AUDIT section. Order: flatten, URL collapse,
    // key=value secrets, long opaque runs, cap.
    static String redact243(String text243) {
        if (text243 == null) return "null";
        String out243 = text243.replace('\n', ' ')
                .replace('\r', ' ');
        out243 = java.util.regex.Pattern.compile(
                "https?://[^\\s\"']+").matcher(out243)
                .replaceAll("URL");
        out243 = java.util.regex.Pattern.compile(
                "(?i)(token|authorization|cookie|password"
                        + "|secret|session|api[_-]?key|bearer"
                        + "|basic)\\s*[:=]?\\s*\\S+")
                .matcher(out243).replaceAll("$1=[REDACTED]");
        java.util.regex.Matcher m243 =
                java.util.regex.Pattern.compile(
                        "[A-Za-z0-9_\\-+/=.]{24,}")
                        .matcher(out243);
        StringBuffer sb243 = new StringBuffer();
        while (m243.find()) {
            m243.appendReplacement(sb243,
                    "<redacted:len="
                            + m243.group().length() + ">");
        }
        m243.appendTail(sb243);
        out243 = sb243.toString();
        return out243.length() > 100
                ? out243.substring(0, 100) : out243;
    }

    @Override
    public boolean onConsoleMessage(ConsoleMessage cm243) {
        try {
            if (cm243 != null) {
                String level243 = "LOG";
                try {
                    level243 = String.valueOf(
                            cm243.messageLevel());
                } catch (Throwable ignored243) {
                }
                capture243(level243, cm243.message(),
                        cm243.lineNumber(), cm243.sourceId());
            }
        } catch (Throwable ignored243) {
        }
        return mOriginal.onConsoleMessage(cm243);
    }

    @Override
    @Deprecated
    public void onConsoleMessage(String message243,
                                 int line243,
                                 String source243) {
        capture243("LEGACY", message243, line243, source243);
        mOriginal.onConsoleMessage(message243, line243,
                source243);
    }

    // ---- Everything below forwards unwrapped. ----
    @Override
    public void onProgressChanged(WebView view, int progress) {
        mOriginal.onProgressChanged(view, progress);
    }

    @Override
    public void onReceivedTitle(WebView view, String title) {
        mOriginal.onReceivedTitle(view, title);
    }

    @Override
    public void onReceivedIcon(WebView view, Bitmap icon) {
        mOriginal.onReceivedIcon(view, icon);
    }

    @Override
    public void onReceivedTouchIconUrl(WebView view,
                                       String url,
                                       boolean precomposed) {
        mOriginal.onReceivedTouchIconUrl(view, url,
                precomposed);
    }

    @Override
    public void onShowCustomView(View view,
                                 CustomViewCallback callback) {
        mOriginal.onShowCustomView(view, callback);
    }

    @Override
    @Deprecated
    public void onShowCustomView(View view, int orientation,
                                 CustomViewCallback callback) {
        mOriginal.onShowCustomView(view, orientation,
                callback);
    }

    @Override
    public void onHideCustomView() {
        mOriginal.onHideCustomView();
    }

    @Override
    public boolean onCreateWindow(WebView view, boolean dialog,
                                  boolean userGesture,
                                  Message resultMsg) {
        return mOriginal.onCreateWindow(view, dialog,
                userGesture, resultMsg);
    }

    @Override
    public void onRequestFocus(WebView view) {
        mOriginal.onRequestFocus(view);
    }

    @Override
    public void onCloseWindow(WebView window) {
        mOriginal.onCloseWindow(window);
    }

    @Override
    public boolean onJsAlert(WebView view, String url,
                             String message, JsResult result) {
        return mOriginal.onJsAlert(view, url, message, result);
    }

    @Override
    public boolean onJsConfirm(WebView view, String url,
                               String message,
                               JsResult result) {
        return mOriginal.onJsConfirm(view, url, message,
                result);
    }

    @Override
    public boolean onJsPrompt(WebView view, String url,
                              String message,
                              String defaultValue,
                              JsPromptResult result) {
        return mOriginal.onJsPrompt(view, url, message,
                defaultValue, result);
    }

    @Override
    public boolean onJsBeforeUnload(WebView view, String url,
                                    String message,
                                    JsResult result) {
        return mOriginal.onJsBeforeUnload(view, url, message,
                result);
    }

    @Override
    @Deprecated
    public void onExceededDatabaseQuota(String url,
                                        String databaseIdentifier,
                                        long quota,
                                        long estimatedDatabaseSize,
                                        long totalQuota,
                                        WebStorage.QuotaUpdater updater) {
        mOriginal.onExceededDatabaseQuota(url,
                databaseIdentifier, quota,
                estimatedDatabaseSize, totalQuota, updater);
    }

    @Override
    @Deprecated
    public void onReachedMaxAppCacheSize(long spaceNeeded,
                                         long totalUsedQuota,
                                         WebStorage.QuotaUpdater updater) {
        mOriginal.onReachedMaxAppCacheSize(spaceNeeded,
                totalUsedQuota, updater);
    }

    @Override
    public void onGeolocationPermissionsShowPrompt(
            String origin,
            GeolocationPermissions.Callback callback) {
        mOriginal.onGeolocationPermissionsShowPrompt(origin,
                callback);
    }

    @Override
    public void onGeolocationPermissionsHidePrompt() {
        mOriginal.onGeolocationPermissionsHidePrompt();
    }

    @Override
    public void onPermissionRequest(PermissionRequest request) {
        mOriginal.onPermissionRequest(request);
    }

    @Override
    public void onPermissionRequestCanceled(
            PermissionRequest request) {
        mOriginal.onPermissionRequestCanceled(request);
    }

    @Override
    public boolean onJsTimeout() {
        return mOriginal.onJsTimeout();
    }

    @Override
    public Bitmap getDefaultVideoPoster() {
        return mOriginal.getDefaultVideoPoster();
    }

    @Override
    public View getVideoLoadingProgressView() {
        return mOriginal.getVideoLoadingProgressView();
    }

    @Override
    public void getVisitedHistory(
            ValueCallback<String[]> callback) {
        mOriginal.getVisitedHistory(callback);
    }

    @Override
    public boolean onShowFileChooser(
            WebView webView,
            ValueCallback<Uri[]> filePathCallback,
            FileChooserParams fileChooserParams) {
        return mOriginal.onShowFileChooser(webView,
                filePathCallback, fileChooserParams);
    }
}
