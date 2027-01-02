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
    // Patch244 amend: ConsoleKey bypass is uncapped by
    // design for rare keywords; generic ones (error/fail)
    // could flood, so the bypass itself gets a hard cap.
    private static final AtomicInteger sKeyEmitted244 =
            new AtomicInteger();
    private static final AtomicInteger sDialog244 =
            new AtomicInteger();
    private static final AtomicInteger sApiStatus245 =
            new AtomicInteger();
    private static final AtomicInteger s247 =
            new AtomicInteger();
    private static final AtomicInteger s248 =
            new AtomicInteger();
    private static final AtomicInteger s249 =
            new AtomicInteger();
    private static final AtomicInteger s251 =
            new AtomicInteger();
    private static final AtomicInteger sPlugin251 =
            new AtomicInteger();
    private static final AtomicInteger sPrompt251 =
            new AtomicInteger();
    private static final AtomicInteger sPromptPrio251 =
            new AtomicInteger();
    private static final AtomicInteger sPluginPrio251 =
            new AtomicInteger();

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
            if (message243 == null) {
                return;
            }
            // Patch244: keyword bypass. A timeout/login/
            // network console line must never be deduped or
            // capped away (log __25 had no timeout line and
            // no way to tell suppressed from absent).
            String low244 = message243.toLowerCase(
                    java.util.Locale.ROOT);
            // Patch244 amend (log __25): user saw "network
            // error try again" but neither string reached
            // the log; widen keywords so the JS side of
            // that UI can never be deduped/capped away.
            // Patch245: ApiStatus lines get their own
            // marker and cap; they must never be deduped
            // or crowded out by the generic keyword cap.
            // Patch247: bridge/auth/resp/ls markers, own
            // cap, values already length-only by design;
            // redact247 still strips hex/long runs.
            if ((low244.contains("patch247bridge")
                    || low244.contains("patch247auth")
                    || low244.contains("patch247resp")
                    || low244.contains("patch247lskeys")
                    || low244.contains("patch247time")
                    || low244.contains("patch247store")
                    || low244.contains("patch247env")
                    || low244.contains("patch247req")
                    || low244.contains("patch247equal")
                    || low244.contains("patch247cookie"))
                    && s247.incrementAndGet() <= 300) {
                String api247 = low244.contains(
                        "patch247bridge")
                        ? "Patch247.Bridge"
                        : low244.contains("patch247resp")
                        ? "Patch247.Resp"
                        : low244.contains("patch247time")
                        ? "Patch247.Timeline"
                        : low244.contains("patch247store")
                        ? "Patch247.Store"
                        : low244.contains("patch247env")
                        ? "Patch247.Env"
                        : low244.contains("patch247req")
                        ? "Patch247.Req"
                        : low244.contains("patch247equal")
                        ? "Patch247.Equal"
                        : low244.contains("patch247cookie")
                        ? "Patch247.Cookie"
                        : low244.contains("patch247lskeys")
                        ? "Patch247.LsKeys"
                        : "Patch247.Auth";
                HookAudit.recordPine(api247, "BY_DESIGN",
                        redact247(message243));
            }
            // Patch248: late-rescan bridge/window markers,
            // own cap, length/name-only by design;
            // redact247 still strips hex/long runs.
            if ((low244.contains("patch248bridge")
                    || low244.contains("patch248win"))
                    && s248.incrementAndGet() <= 120) {
                HookAudit.recordPine(
                        low244.contains("patch248win")
                                ? "Patch248.Window"
                                : "Patch248.Bridge",
                        "BY_DESIGN", redact247(message243));
            }
            // Patch249: console-hook + flutter callHandler
            // markers, own cap, length/name-only by
            // design; redact247 still strips hex/long runs.
            if ((low244.contains("patch249console")
                    || low244.contains("patch249flutter"))
                    && s249.incrementAndGet() <= 160) {
                HookAudit.recordPine(
                        low244.contains("patch249flutter")
                                ? "Patch249.Flutter"
                                : "Patch249.Console",
                        "BY_DESIGN", redact247(message243));
            }
            // Patch250: page mode marker (UA names,
            // bridge presence, isNeedToken, ls/cookie
            // names); length/name-only, redact247 applies.
            if (low244.contains("patch250mode")
                    && s249.incrementAndGet() <= 200) {
                HookAudit.recordPine("Patch250.Mode",
                        "BY_DESIGN", redact247(message243));
            }
            // Patch251: bridge-global census lines,
            // own cap, name/typeof only by design.
            if (low244.contains("patch251globals")
                    && s251.incrementAndGet() <= 120) {
                HookAudit.recordPine("Patch251.Globals",
                        "BY_DESIGN", redact247(message243));
            }
            // Patch251: plugin/Dart error console lines.
            // Absence proves nothing (Dart errors may
            // never reach the JS console); presence is
            // decisive for registrant/aux-plugin failure.
            if (low244.contains("missingpluginexception")
                    || low244.contains(
                            "error registering plugin")
                    || low244.contains("platformexception")
                    || low244.contains(
                            "generatedpluginregistrant")
                    || low244.contains("fluttererror")) {
                String kind251 = low244.contains(
                        "missingpluginexception")
                        ? "missingPlugin"
                        : low244.contains(
                                "error registering plugin")
                        ? "registeringPlugin"
                        : low244.contains(
                                "platformexception")
                        ? "platformException"
                        : low244.contains(
                                "generatedpluginregistrant")
                        ? "registrant" : "flutterError";
                boolean prio251 = kind251.equals(
                        "missingPlugin")
                        || kind251.equals(
                                "registeringPlugin");
                boolean under251 = prio251
                        ? sPluginPrio251.incrementAndGet()
                                <= 40
                        : sPlugin251.incrementAndGet()
                                <= 40;
                if (under251) {
                    HookAudit.recordPine(
                            "Patch251.PluginErr",
                            "BY_DESIGN", "kind=" + kind251
                            + " level=" + level243
                            + " msg=" + redact243(
                                    message243));
                }
            }
            if (low244.contains("patch245apistatus")
                    && sApiStatus245.incrementAndGet()
                            <= 80) {
                HookAudit.recordPine("Patch245.ApiStatus",
                        "BY_DESIGN", redact243(message243));
            }
            if ((low244.contains("timeout")
                    || low244.contains("30000")
                    || low244.contains("login")
                    || low244.contains("expire")
                    || low244.contains("network")
                    || low244.contains("try again")
                    || low244.contains("offline")
                    || low244.contains("failed")
                    || low244.contains("fail")
                    || low244.contains("error")
                    || low244.contains("patch244idb")
                    || low244.contains("patch244ls")
                    || low244.contains("patch246persist"))
                    && sKeyEmitted244.incrementAndGet()
                            <= 80) {
                HookAudit.recordPine("Patch244.ConsoleKey",
                        "BY_DESIGN", "level=" + level243
                                + " msg=" + redact243(
                                        message243));
            }
            if (total243 > 500) {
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
    // Patch247: diary/console hex values (app prints a
    // 32-hex value) must never reach the export.
    static String redact247(String text247) {
        if (text247 == null) return "null";
        String out247 = text247.replace('\n', ' ')
                .replace('\r', ' ');
        out247 = java.util.regex.Pattern.compile(
                "[0-9a-fA-F]{16,}").matcher(out247)
                .replaceAll("<hex>");
        out247 = java.util.regex.Pattern.compile(
                "[A-Za-z0-9_\\-+/=]{32,}").matcher(out247)
                .replaceAll("<redacted>");
        return out247.length() > 400
                ? out247.substring(0, 400) : out247;
    }

    static String redact243(String text243) {
        if (text243 == null) return "null";
        String out243 = text243.replace('\n', ' ')
                .replace('\r', ' ');
        out243 = java.util.regex.Pattern.compile(
                "[0-9a-fA-F]{16,}").matcher(out243)
                .replaceAll("<hex>");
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

    // Patch244 amend: a JS dialog may BE the visible
    // "network error" UI. Capture redacted text, forward
    // unchanged (return value is the original's exactly).
    // Native Flutter toasts do not pass here and stay
    // invisible to this marker.
    private static void captureDialog244(String kind244,
                                         String message244) {
        try {
            if (sDialog244.incrementAndGet() <= 20) {
                HookAudit.recordPine("Patch244.JsDialog",
                        "BY_DESIGN", "kind=" + kind244
                                + " msg=" + redact243(
                                        message244));
            }
        } catch (Throwable ignored244) {
        }
    }

    @Override
    public boolean onJsAlert(WebView view, String url,
                             String message, JsResult result) {
        captureDialog244("alert", message);
        return mOriginal.onJsAlert(view, url, message, result);
    }

    @Override
    public boolean onJsConfirm(WebView view, String url,
                               String message,
                               JsResult result) {
        captureDialog244("confirm", message);
        return mOriginal.onJsConfirm(view, url, message,
                result);
    }

    @Override
    public boolean onJsPrompt(WebView view, String url,
                              String message,
                              String defaultValue,
                              JsPromptResult result) {
        // Patch251: prompt-bridge census. DsBridge
        // prompt variant sends "_dsbridge=<method>";
        // Cordova fallback sends "gap:...". Method name
        // before '=' only when identifier-shaped;
        // arguments (may carry a token) never logged.
        try {
            String msg251 = message == null ? ""
                    : message;
            boolean bridgePrompt251 = msg251.startsWith(
                    "_dsbridge=")
                    || msg251.startsWith("gap:");
            boolean underPrompt251 = bridgePrompt251
                    ? sPromptPrio251.incrementAndGet()
                            <= 40
                    : sPrompt251.incrementAndGet() <= 40;
            if (underPrompt251) {
                // Method name only for known bridge
                // prefixes; a generic "x=y" prompt head
                // could be a value, never log it.
                String method251 = "na";
                if (msg251.startsWith("_dsbridge=")) {
                    String rest251 = msg251.substring(10);
                    int end251 = 0;
                    while (end251 < rest251.length()
                            && end251 < 40
                            && (Character.isLetterOrDigit(
                                    rest251.charAt(end251))
                            || rest251.charAt(end251) == '_'
                            || rest251.charAt(end251) == '.'
                            || rest251.charAt(end251)
                                    == '-')) {
                        end251++;
                    }
                    if (end251 > 0) {
                        method251 = rest251.substring(
                                0, end251);
                    }
                }
                HookAudit.recordPine("Patch251.Prompt",
                        "BY_DESIGN", "len="
                        + msg251.length()
                        + " dsbridge=" + (msg251.startsWith(
                                "_dsbridge=") ? 1 : 0)
                        + " gap=" + (msg251.startsWith(
                                "gap:") ? 1 : 0)
                        + " method=" + method251
                        + " defaultLen=" + (defaultValue
                                == null ? -1
                                : defaultValue.length()));
            }
        } catch (Throwable ignored251) {
        }
        // Bridge prompt arguments may carry a token;
        // the generic dialog marker must never see them.
        captureDialog244("prompt",
                message != null && (message.startsWith(
                        "_dsbridge=")
                        || message.startsWith("gap:"))
                        ? "[bridge prompt len="
                                + message.length() + "]"
                        : message);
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
