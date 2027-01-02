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

    // Patch243: intercept counting + error/render markers.
    // shouldInterceptRequest only proves Chromium STARTED a
    // request (no status); WebError/WebHttpError/WebSslError
    // carry the failure side. Together they split "api
    // request never started" from "started, no answer in
    // 30s" -- the unknown in logs __19-__24. Counting only:
    // host+path (query/fragment/headers never logged), path
    // segments >24 chars or all-numeric become <id>, other
    // hosts counted by host only. First-seen emits capped;
    // summaries ride the +5s/+35s handler. Background-thread
    // callback, so concurrent structures only, no file IO
    // per request.
    private static final java.util.concurrent.ConcurrentHashMap<
            String, java.util.concurrent.atomic.AtomicInteger>
            sIntercept243 =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.atomic
            .AtomicInteger sInterceptTotal243 =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic
            .AtomicInteger sRenderGone243 =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic
            .AtomicInteger sWebError243 =
            new java.util.concurrent.atomic.AtomicInteger();
    private static volatile long sPageStartMs243 = 0L;
    // Patch244: intercept RETURN evidence (null = Chromium
    // network path, non-null = app served/blocked it). Log
    // __25 could not split those; first per key only.
    private static final java.util.Set<String> sInterceptRet244 =
            java.util.Collections.newSetFromMap(
                    new java.util.concurrent.ConcurrentHashMap<>());

    // Patch246: intercept callback duration (research:
    // a blocking shouldInterceptRequest stalls the loader
    // before network; entry-without-exit or slow exit is
    // the signature). Api host only, first per key plus
    // any slow (>1000ms) call. Log-only.
    private static final java.util.Set<String> sInterceptMs246 =
            java.util.Collections.newSetFromMap(
                    new java.util.concurrent.ConcurrentHashMap<>());

    private static final java.util.concurrent.atomic
            .AtomicInteger sInterceptSlow246 =
            new java.util.concurrent.atomic.AtomicInteger();

    private static final java.util.Set<String>
            sInterceptEntry246 =
            java.util.Collections.newSetFromMap(
                    new java.util.concurrent.ConcurrentHashMap<>());

    private static void logInterceptEntry246(Uri uri246,
            String method246) {
        try {
            if (uri246 == null || !"api.matchu.app".equals(
                    uri246.getHost())) {
                return;
            }
            String key246 = safePath243(uri246.getPath())
                    + " " + (method246 == null ? "?"
                    : method246);
            if (sInterceptEntry246.size() < 50
                    && sInterceptEntry246.add(key246)) {
                HookAudit.recordPine(
                        "Patch246.InterceptEntry",
                        "BY_DESIGN", "api.matchu.app"
                        + key246);
            }
        } catch (Throwable ignored246) {
        }
    }

    private static void logInterceptMs246(Uri uri246,
            String method246, long startNs246) {
        try {
            if (uri246 == null || !"api.matchu.app".equals(
                    uri246.getHost())) {
                return;
            }
            long dur246 = (System.nanoTime() - startNs246)
                    / 1000000L;
            String key246 = safePath243(uri246.getPath())
                    + " " + (method246 == null ? "?"
                    : method246);
            if ((dur246 > 1000
                    && sInterceptSlow246.incrementAndGet()
                            <= 20)
                    || (sInterceptMs246.size() < 50
                    && sInterceptMs246.add(key246))) {
                HookAudit.recordPine(
                        "Patch246.InterceptTiming",
                        "BY_DESIGN", "api.matchu.app"
                        + key246 + " durMs=" + dur246);
            }
        } catch (Throwable ignored246) {
        }
    }

    private static void logInterceptReturn244(Uri uri244,
            String method244, WebResourceResponse resp244) {
        try {
            if (uri244 == null
                    || !"api.matchu.app".equals(
                            uri244.getHost())) {
                return;
            }
            int status244 = -1;
            if (resp244 != null) {
                try {
                    status244 = resp244.getStatusCode();
                } catch (Throwable ignored244) {
                }
            }
            String key244 = safePath243(uri244.getPath())
                    + " " + (method244 == null ? "?" : method244)
                    + " ret=" + (resp244 == null
                            ? "null-network" : "nonnull")
                    + " status=" + status244;
            if (sInterceptRet244.size() < 50
                    && sInterceptRet244.add(key244)) {
                HookAudit.recordPine(
                        "Patch244.InterceptReturn", "BY_DESIGN",
                        "api.matchu.app" + key244);
            }
        } catch (Throwable ignored244) {
        }
    }

    // Patch244 amend (log __25): the app POSTed
    // app_error_report <1s after the page API burst --
    // fail-fast, not the 30s timeout -- but the report
    // body is invisible (shouldInterceptRequest has no
    // body access, by Android design). What CAN be
    // pinned: when it fired, how long after page start,
    // and which api call immediately preceded it. That
    // timing splits business/empty-response failure
    // (sub-second) from timeout (30s).
    private static final java.util.concurrent.atomic
            .AtomicInteger sAppErrorReport244 =
            new java.util.concurrent.atomic.AtomicInteger();
    private static volatile long sLastApiMs244 = 0L;
    private static volatile String sLastApi244 = "none";
    private static volatile java.lang.ref.WeakReference<
            WebView> sLastView244 = null;

    private static void trackApi244(Uri uri244,
                                    String method244) {
        try {
            if (uri244 == null
                    || !"api.matchu.app".equals(
                            uri244.getHost())) {
                return;
            }
            String path244 = safePath243(uri244.getPath());
            long now244 = System.currentTimeMillis();
            if (path244.endsWith("/app_error_report")
                    && "POST".equals(method244)) {
                long sincePage244 = sPageStartMs243 == 0L
                        ? -1L : now244 - sPageStartMs243;
                long sincePrev244 = sLastApiMs244 == 0L
                        ? -1L : now244 - sLastApiMs244;
                HookAudit.recordPine(
                        "Patch244.AppErrorReport", "BY_DESIGN",
                        "n=" + sAppErrorReport244
                                .incrementAndGet()
                                + " sincePageMs=" + sincePage244
                                + " sincePrevApiMs="
                                + sincePrev244
                                + " prevApi=" + sLastApi244);
                // Capture the visible error UI ~0.8s later,
                // while it is on screen (user reloads fast).
                java.lang.ref.WeakReference<WebView> ref244 =
                        sLastView244;
                final WebView view244 = ref244 == null
                        ? null : ref244.get();
                if (view244 != null) {
                    new android.os.Handler(android.os.Looper
                            .getMainLooper()).postDelayed(
                            () -> evalVisibleError244(view244,
                                    "Patch244.VisibleErrorOnReport"),
                            800);
                }
                return;
            }
            if (!"OPTIONS".equals(method244)) {
                sLastApiMs244 = now244;
                sLastApi244 = path244 + " "
                        + (method244 == null
                                ? "?" : method244);
            }
        } catch (Throwable ignored244) {
        }
    }

    // Patch245: response-status capture. shouldIntercept-
    // Request proves a request STARTED, never its status;
    // logs __25/__26 could not split 401 vs 200-business-
    // error vs no-answer. This wraps fetch/XHR in-page and
    // console.logs ONLY method+path+status+ms for the api
    // host (no body/header/token/query). Originals are
    // forwarded with identical this/arguments/return; any
    // wrapper error falls through to the original call.
    // Injected at onPageStarted (earliest client callback)
    // and re-armed at onPageFinished; the __cl245 guard
    // makes re-injection a no-op. Timing limit, stated
    // honestly: a request fired by an inline script before
    // onPageStarted's evaluateJavascript lands is missed;
    // SPA bundle XHRs (axios) are created at call time,
    // after load, so they are covered in practice.
    private static void injectApiStatus245(WebView view245) {
        try {
            if (view245 == null) return;
            view245.evaluateJavascript(
                    "(function(){try{"
                    + "if(window.__cl245)return 'armed';"
                    + "window.__cl245=1;"
                    + "function ok(u){try{return new URL(u,"
                    + "location.href).hostname==="
                    + "'api.matchu.app';}catch(e){return false;}}"
                    + "function path(u){try{var p=new URL(u,"
                    + "location.href).pathname;"
                    + "return p.length>60?p.substring(0,60):p;}"
                    + "catch(e){return '?';}}"
                    + "function log(m,u,st,t0,via,err){try{"
                    + "console.log('Patch245ApiStatus '+m+' '"
                    + "+path(u)+' status='+st+' ms='"
                    + "+(Date.now()-t0)+' via='+via"
                    + "+(err?' err='+err:''));}catch(e){}}"
                    + "var of=window.fetch;"
                    + "if(of){window.fetch=function(input,init){"
                    + "var u=(input&&input.url)?input.url:input;"
                    + "var m=(init&&init.method)||"
                    + "(input&&input.method)||'GET';"
                    + "var t0=Date.now();var track=ok(u);"
                    + "var pr=of.apply(this,arguments);"
                    + "if(track&&pr&&pr.then){"
                    + "pr.then(function(r){log(m,u,r.status,"
                    + "t0,'fetch','');},function(e){"
                    + "log(m,u,0,t0,'fetch',"
                    + "e&&e.name?e.name:'error');});}"
                    + "return pr;};}"
                    + "var X=window.XMLHttpRequest;"
                    + "if(X&&X.prototype){"
                    + "var oo=X.prototype.open;"
                    + "var os=X.prototype.send;"
                    + "X.prototype.open=function(m,u){"
                    + "try{this.__cl245m=m;this.__cl245u=u;}"
                    + "catch(e){}"
                    + "return oo.apply(this,arguments);};"
                    + "X.prototype.send=function(){"
                    + "var x=this;var t0=Date.now();"
                    + "try{if(ok(x.__cl245u)){"
                    + "x.addEventListener('loadend',"
                    + "function(){log(x.__cl245m||'?',"
                    + "x.__cl245u,x.status,t0,'xhr','');});"
                    + "}}catch(e){}"
                    + "return os.apply(this,arguments);};}"
                    + "return 'armed';}catch(e){return 'err';}})()",
                    null);
        } catch (Throwable ignored245) {
        }
    }

    // Patch245: token age/rotation evidence without ever
    // logging the value. The outside answer suggested a
    // stale native token reaching the WebView; logs prove
    // a token cookie is set (/customer, token:711) but
    // not whether it rotates. Value is held in memory
    // only for equality comparison; marker carries
    // length, first-seen age and changed flag. Cookie
    // source only: the JS-bridge token itself is not
    // observable from here (stated limit).


    // Patch247: why web login does not stick. Log-only,
    // fail-open, values never logged: bridge object key
    // names + string lengths, auth header names+lengths,
    // response code/msg/data-shape for wave-1 endpoints,
    // localStorage key names + auth value lengths.
    // Host-tested with node (no value leak, originals
    // forwarded). Bridge scan re-runs on every inject
    // (bridge may register late); fetch/XHR wrap once.
    // Patch247 amend: native-side environment. Category
    // and presence only; suffix/process values never
    // logged raw. API guards for minSdk 21.
    private static void native247(WebView view247) {
        try {
            if (view247 == null) return;
            android.webkit.CookieManager cm247 =
                    android.webkit.CookieManager
                            .getInstance();
            boolean accept247 = false;
            boolean third247 = false;
            try {
                accept247 = cm247.acceptCookie();
            } catch (Throwable ignored247) {
            }
            try {
                third247 = cm247
                        .acceptThirdPartyCookies(view247);
            } catch (Throwable ignored247) {
            }
            String suffix247 = "na";
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                try {
                    // getDataDirectorySuffix is not in
                    // compileSdk 28; reflection only.
                    Object sufObj247 = WebView.class
                            .getMethod(
                                    "getDataDirectorySuffix")
                            .invoke(null);
                    String suf247 = sufObj247 == null
                            ? null : sufObj247.toString();
                    suffix247 = suf247 == null
                            ? "none"
                            : suf247.isEmpty()
                            ? "empty" : "set";
                } catch (Throwable ignored247) {
                    suffix247 = "err";
                }
            }
            String proc247 = "unknown";
            try {
                String cmd247 = new String(
                        java.nio.file.Files.readAllBytes(
                                new File("/proc/self/cmdline")
                                        .toPath()),
                        java.nio.charset.StandardCharsets
                                .UTF_8);
                int nul247 = cmd247.indexOf(0);
                if (nul247 >= 0) {
                    cmd247 = cmd247.substring(0, nul247);
                }
                proc247 = cmd247.contains(
                        "sandboxed_process")
                        ? "webview-sandbox"
                        : cmd247.contains(":")
                        ? "subprocess" : "main";
            } catch (Throwable ignored247) {
            }
            String wv247 = "na";
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                try {
                    android.content.pm.PackageInfo pi247 =
                            WebView
                                    .getCurrentWebViewPackage();
                    if (pi247 != null) {
                        wv247 = pi247.packageName + "/"
                                + pi247.versionName;
                    }
                } catch (Throwable ignored247) {
                    wv247 = "err";
                }
            }
            boolean dom247 = false;
            try {
                dom247 = view247.getSettings()
                        .getDomStorageEnabled();
            } catch (Throwable ignored247) {
            }
            HookAudit.recordPine("Patch247.Native",
                    "BY_DESIGN",
                    "acceptCookie=" + (accept247 ? 1 : 0)
                            + " thirdParty="
                            + (third247 ? 1 : 0)
                            + " suffix=" + suffix247
                            + " proc=" + proc247
                            + " webview=" + wv247
                            + " domStorage="
                            + (dom247 ? 1 : 0));
        } catch (Throwable ignored247) {
        }
    }

    // Patch248: bridge-empty native store identification.
    // Log-only, fail-open, background thread, values/hashes
    // NEVER logged: only length/bool/key-name/exception
    // class/file name+size+mtime-age. Host tree listing is
    // name+size only (no content, no key names) and
    // read-only; isolation unchanged. compileSdk 28 /
    // minSdk 21 safe: no API>21 calls without reflection
    // (GAID via reflection, no GMS dependency added).
    private static final java.util.concurrent.atomic
            .AtomicInteger sProbe248Runs =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic
            .AtomicBoolean sProbe248Busy =
            new java.util.concurrent.atomic.AtomicBoolean();
    private static volatile long sProbe248LastMs = 0L;

    private static String cap248(String s248, int max248) {
        if (s248 == null) return "null";
        String out248 = s248.replace('\n', ' ')
                .replace('\r', ' ');
        return out248.length() > max248
                ? out248.substring(0, max248) : out248;
    }

    private static String cleanName248(String s248) {
        if (s248 == null) return "null";
        return cap248(s248.replaceAll(
                "[^A-Za-z0-9_.\\-]", "?"), 48);
    }

    private static String bucket248(long len248) {
        if (len248 < 0) return "na";
        if (len248 == 0) return "0";
        if (len248 <= 10) return "1-10";
        if (len248 <= 50) return "11-50";
        if (len248 <= 200) return "51-200";
        if (len248 <= 1000) return "201-1000";
        return "1001+";
    }

    private static void initErr248(String section248,
                                   Throwable t248) {
        try {
            HookAudit.recordPine("Patch248.InitErr",
                    "BY_DESIGN", "section=" + section248
                            + " ex=" + (t248 == null ? "?"
                            : t248.getClass().getSimpleName()));
        } catch (Throwable ignored248) {
        }
    }

    private static String cat248(String path248,
                                 String guest248,
                                 String host248) {
        if (path248 == null) return "null";
        if (path248.contains("/blackbox/")) return "virtual";
        if (host248 != null && path248.contains(host248)) {
            return "host";
        }
        if (guest248 != null
                && (path248.startsWith("/data/user/0/"
                        + guest248)
                || path248.startsWith("/data/data/"
                        + guest248)
                || path248.contains("/" + guest248 + "/"))) {
            return "guest-physical-or-fake";
        }
        if (path248.startsWith("/data/app/")) return "apk";
        return "other";
    }

    private static String tail248(String path248) {
        if (path248 == null) return "null";
        String[] parts248 = path248.split("/");
        StringBuilder sb248 = new StringBuilder();
        int from248 = Math.max(0, parts248.length - 2);
        for (int i248 = from248; i248 < parts248.length;
             i248++) {
            if (parts248[i248].isEmpty()) continue;
            if (sb248.length() > 0) sb248.append('/');
            sb248.append(cleanName248(parts248[i248]));
        }
        return sb248.length() == 0 ? "root"
                : sb248.toString();
    }

    private static String readSmall248(File f248,
                                       int max248)
            throws Exception {
        java.io.FileInputStream in248 =
                new java.io.FileInputStream(f248);
        try {
            byte[] buf248 = new byte[max248];
            int off248 = 0;
            int n248;
            while (off248 < max248
                    && (n248 = in248.read(buf248, off248,
                            max248 - off248)) > 0) {
                off248 += n248;
            }
            return new String(buf248, 0, off248, "UTF-8");
        } finally {
            try {
                in248.close();
            } catch (Throwable ignored248) {
            }
        }
    }

    // One marker line per dir chunk, capped ~380 chars.
    // withKeys248=true only for the virtual tree XML prefs.
    private static void listDir248(String marker248,
                                   String label248,
                                   File dir248,
                                   boolean withKeys248) {
        try {
            if (dir248 == null || !dir248.isDirectory()) {
                HookAudit.recordPine(marker248, "BY_DESIGN",
                        label248 + " exists=0");
                return;
            }
            File[] kids248 = dir248.listFiles();
            if (kids248 == null) {
                HookAudit.recordPine(marker248, "BY_DESIGN",
                        label248 + " exists=1 list=null");
                return;
            }
            java.util.Arrays.sort(kids248,
                    new java.util.Comparator<File>() {
                        @Override
                        public int compare(File a248,
                                           File b248) {
                            int ia248 = interesting248(
                                    a248.getName()) ? 0 : 1;
                            int ib248 = interesting248(
                                    b248.getName()) ? 0 : 1;
                            if (ia248 != ib248) {
                                return ia248 - ib248;
                            }
                            return a248.getName().compareTo(
                                    b248.getName());
                        }
                    });
            long now248 = System.currentTimeMillis();
            StringBuilder sb248 = new StringBuilder();
            sb248.append(label248).append(" count=")
                    .append(kids248.length).append(" [");
            int shown248 = 0;
            for (int i248 = 0; i248 < kids248.length
                    && shown248 < 24; i248++) {
                File k248 = kids248[i248];
                long age248 = k248.lastModified() > 0
                        ? (now248 - k248.lastModified())
                                / 1000L : -1L;
                String entry248 = cleanName248(k248.getName())
                        + (k248.isDirectory() ? "/d:" : ":")
                        + k248.length() + ":age" + age248;
                if (sb248.length() + entry248.length() > 360) {
                    sb248.append("]");
                    HookAudit.recordPine(marker248,
                            "BY_DESIGN", sb248.toString());
                    sb248 = new StringBuilder();
                    sb248.append(label248).append(" cont [");
                }
                if (shown248 > 0
                        && sb248.charAt(sb248.length() - 1)
                                != '[') {
                    sb248.append(',');
                }
                sb248.append(entry248);
                shown248++;
            }
            sb248.append("]");
            HookAudit.recordPine(marker248, "BY_DESIGN",
                    sb248.toString());
            if (withKeys248) {
                // Patch249: priority prefs first and never
                // capped away. Log __30: the old first-16
                // cap ate deviceId.sp.xml and
                // com.matchu.machat_preferences.xml keys.
                java.util.List<File> xml249 =
                        new java.util.ArrayList<>();
                for (int i248 = 0; i248 < kids248.length;
                     i248++) {
                    File k248 = kids248[i248];
                    if (k248.isFile() && k248.getName()
                            .endsWith(".xml")) {
                        xml249.add(k248);
                    }
                }
                java.util.Collections.sort(xml249,
                        new java.util.Comparator<File>() {
                            @Override
                            public int compare(File a249,
                                               File b249) {
                                int ra249 = prefsRank249(
                                        a249.getName());
                                int rb249 = prefsRank249(
                                        b249.getName());
                                if (ra249 != rb249) {
                                    return ra249 - rb249;
                                }
                                return a249.getName()
                                        .compareTo(
                                                b249.getName());
                            }
                        });
                int shown249 = 0;
                for (int i248 = 0; i248 < xml249.size();
                     i248++) {
                    File k248 = xml249.get(i248);
                    boolean prio249 = prefsRank249(
                            k248.getName()) <= 1;
                    if (!prio249 && shown249 >= 16) {
                        continue;
                    }
                    prefsKeys248(k248, label248);
                    shown249++;
                }
            }
        } catch (Throwable t248) {
            initErr248("list:" + label248, t248);
        }
    }

    private static boolean interesting248(String n248) {
        if (n248 == null) return false;
        String low248 = n248.toLowerCase(
                java.util.Locale.ROOT);
        return low248.endsWith(".hive")
                || low248.endsWith(".gs")
                || low248.endsWith(".preferences_pb")
                || low248.endsWith(".xml")
                || low248.contains("getstorage")
                || low248.contains("mmkv")
                || low248.contains("datastore")
                || low248.contains("secure")
                || low248.contains("flutter");
    }

    // Patch249: deviceId.sp.xml first, then
    // com.matchu.machat_preferences.xml, then other
    // *.sp.xml / *preferences*, then the rest.
    private static int prefsRank249(String name249) {
        if (name249 == null) return 4;
        if (name249.equals("deviceId.sp.xml")) return 0;
        if (name249.equals(
                "com.matchu.machat_preferences.xml")) {
            return 1;
        }
        String low249 = name249.toLowerCase(
                java.util.Locale.ROOT);
        if (low249.endsWith(".sp.xml")) return 2;
        if (low249.contains("preferences")) return 3;
        return 4;
    }

    // Patch249: auth-like key names sort first so the
    // shown-keys cap can never eat token/device keys.
    private static boolean authLike249(String key249) {
        if (key249 == null) return false;
        String low249 = key249.toLowerCase(
                java.util.Locale.ROOT);
        return low249.contains("token")
                || low249.contains("device")
                || low249.contains("channel")
                || low249.contains("version")
                || low249.contains("user")
                || low249.contains("login")
                || low249.contains("auth")
                || low249.contains("session")
                || low249.contains("uid")
                || low249.contains("account");
    }

    // Virtual XML prefs only: key names + value-length
    // bucket. Encrypted prefs: key count only.
    // Patch249: label (stage) prefix, auth keys first,
    // scan cap 500, shown cap 60, total reported.
    private static void prefsKeys248(File f248,
                                     String label248) {
        try {
            String name248 = f248.getName();
            String low248 = name248.toLowerCase(
                    java.util.Locale.ROOT);
            boolean enc248 = low248.contains("secure")
                    || low248.contains("encrypt");
            String xml248 = readSmall248(f248, 262144);
            java.util.regex.Matcher m248 =
                    java.util.regex.Pattern.compile(
                            "<(string|int|long|boolean|float"
                                    + "|set)\\s+name=\"([^\"]+)\""
                                    + "[^>]*(?:/>|>([^<]*)</\\1>)")
                            .matcher(xml248);
            StringBuilder sb248 = new StringBuilder();
            sb248.append(label248).append(" p249prio=1")
                    .append(" file=")
                    .append(cleanName248(name248));
            int count248 = 0;
            java.util.List<String[]> pairs249 =
                    new java.util.ArrayList<>();
            while (m248.find() && count248 < 500) {
                count248++;
                String key248 = m248.group(2);
                if (key248 != null && key248.startsWith(
                        "__androidx_security")) {
                    enc248 = true;
                }
                String val248 = m248.group(3);
                pairs249.add(new String[]{key248 == null
                        ? "" : key248,
                        cleanName248(key248) + ":"
                        + m248.group(1) + ":"
                        + bucket248(val248 == null ? -1
                                : val248.length())});
            }
            if (enc248) {
                HookAudit.recordPine("Patch248.PrefsKeys",
                        "BY_DESIGN", sb248.toString()
                                + " encrypted=1 keyCount="
                                + count248);
                return;
            }
            java.util.Collections.sort(pairs249,
                    new java.util.Comparator<String[]>() {
                        @Override
                        public int compare(String[] a249,
                                           String[] b249) {
                            boolean aa249 = authLike249(
                                    a249[0]);
                            boolean bb249 = authLike249(
                                    b249[0]);
                            if (aa249 != bb249) {
                                return aa249 ? -1 : 1;
                            }
                            return a249[0].compareTo(b249[0]);
                        }
                    });
            java.util.List<String> entries248 =
                    new java.util.ArrayList<>();
            for (int i248 = 0; i248 < pairs249.size()
                    && i248 < 60; i248++) {
                entries248.add(pairs249.get(i248)[1]);
            }
            sb248.append(" encrypted=0 total=")
                    .append(count248).append(" shown=")
                    .append(entries248.size())
                    .append(" keys=[");
            for (int i248 = 0; i248 < entries248.size();
                 i248++) {
                String e248 = entries248.get(i248);
                if (sb248.length() + e248.length() > 360) {
                    sb248.append("]");
                    HookAudit.recordPine("Patch248.PrefsKeys",
                            "BY_DESIGN", sb248.toString());
                    sb248 = new StringBuilder();
                    sb248.append("file=")
                            .append(cleanName248(name248))
                            .append(" cont keys=[");
                }
                if (i248 > 0 && sb248.charAt(
                        sb248.length() - 1) != '[') {
                    sb248.append(',');
                }
                sb248.append(e248);
            }
            sb248.append("]");
            HookAudit.recordPine("Patch248.PrefsKeys",
                    "BY_DESIGN", sb248.toString());
        } catch (Throwable t248) {
            initErr248("prefsKeys", t248);
        }
    }

    // --------------------------------------------------
    // Patch249: GetStorage .gs parse + store hydration.
    // Log-only, fail-open, background thread (probe body
    // / hydration thread). Key names + length bucket /
    // type / bool / exception class ONLY. Values and
    // hashes are never logged. org.json is in the
    // Android SDK since API 1 (compileSdk 28, minSdk 21
    // safe; already used in BActivityThread).
    // --------------------------------------------------

    private static final java.util.concurrent
            .ConcurrentHashMap<String, String>
            sHydra249 = new java.util.concurrent
                    .ConcurrentHashMap<>();
    private static final java.util.concurrent.atomic
            .AtomicInteger sHydraRuns249 =
            new java.util.concurrent.atomic.AtomicInteger();

    private static void initErr249(String section249,
                                   Throwable t249) {
        try {
            HookAudit.recordPine("Patch249.InitErr",
                    "BY_DESIGN", "section=" + section249
                            + " ex=" + (t249 == null ? "?"
                            : t249.getClass()
                                    .getSimpleName()));
        } catch (Throwable ignored249) {
        }
    }

    // Value shape only: type + length bucket, nested
    // object key names one level (two for a JSON string
    // value, e.g. a stored user object). Never a value.
    private static String gsDesc249(Object v249,
                                    int depth249) {
        try {
            if (v249 == null
                    || v249 == org.json.JSONObject.NULL) {
                return "null";
            }
            if (v249 instanceof String) {
                String s249 = (String) v249;
                String out249 = "str:"
                        + bucket248(s249.length());
                String t249 = s249.trim();
                if (depth249 < 2 && t249.startsWith("{")) {
                    try {
                        out249 += " json{"
                                + gsObj249(
                                        new org.json
                                                .JSONObject(
                                                        t249),
                                        depth249 + 1)
                                + "}";
                    } catch (Throwable ignored249) {
                        out249 += " json:err";
                    }
                }
                return out249;
            }
            if (v249 instanceof org.json.JSONObject) {
                if (depth249 >= 2) return "obj";
                return "obj{" + gsObj249(
                        (org.json.JSONObject) v249,
                        depth249 + 1) + "}";
            }
            if (v249 instanceof org.json.JSONArray) {
                return "arr:" + ((org.json.JSONArray)
                        v249).length();
            }
            if (v249 instanceof Boolean) return "bool";
            if (v249 instanceof Number) return "num";
            return cleanName248(v249.getClass()
                    .getSimpleName());
        } catch (Throwable t249) {
            return "err:" + t249.getClass()
                    .getSimpleName();
        }
    }

    private static String gsObj249(
            org.json.JSONObject obj249, int depth249) {
        java.util.List<String> keys249 =
                new java.util.ArrayList<>();
        java.util.Iterator<String> it249 = obj249.keys();
        while (it249.hasNext() && keys249.size() < 500) {
            keys249.add(it249.next());
        }
        java.util.Collections.sort(keys249,
                new java.util.Comparator<String>() {
                    @Override
                    public int compare(String a249,
                                       String b249) {
                        boolean aa249 = authLike249(a249);
                        boolean bb249 = authLike249(b249);
                        if (aa249 != bb249) {
                            return aa249 ? -1 : 1;
                        }
                        return a249.compareTo(b249);
                    }
                });
        StringBuilder sb249 = new StringBuilder();
        int cap249 = depth249 == 0 ? 60 : 12;
        for (int i249 = 0; i249 < keys249.size()
                && i249 < cap249; i249++) {
            if (i249 > 0) sb249.append(',');
            String k249 = keys249.get(i249);
            Object v249 = null;
            try {
                v249 = obj249.opt(k249);
            } catch (Throwable ignored249) {
            }
            sb249.append(cleanName248(k249)).append('(')
                    .append(gsDesc249(v249, depth249))
                    .append(')');
        }
        if (keys249.size() > cap249) {
            sb249.append(",+")
                    .append(keys249.size() - cap249)
                    .append("more");
        }
        return sb249.toString();
    }

    // One .gs file: GetStorage container, normally a
    // plain JSON map. Parse failure reports exception
    // class + first-char category only (brace/bracket/
    // quote/other/empty), never content.
    private static void gsKeys249(String stage249,
                                  File f249) {
        try {
            long size249 = f249.length();
            String text249 = readSmall248(f249, 524288);
            boolean trunc249 = size249 > 524288;
            String t249 = text249 == null ? ""
                    : text249.trim();
            String first249 = t249.isEmpty() ? "empty"
                    : t249.startsWith("{") ? "brace"
                    : t249.startsWith("[") ? "bracket"
                    : t249.startsWith("\"") ? "quote"
                    : "other";
            String head249 = "stage=" + stage249
                    + " file=" + cleanName248(f249.getName())
                    + " size=" + size249
                    + " trunc=" + (trunc249 ? 1 : 0)
                    + " first=" + first249;
            org.json.JSONObject obj249 = null;
            try {
                obj249 = new org.json.JSONObject(t249);
            } catch (Throwable e249) {
                String top249 = "parseErr=" + e249
                        .getClass().getSimpleName();
                try {
                    org.json.JSONArray arr249 =
                            new org.json.JSONArray(t249);
                    top249 = "topArr=" + arr249.length();
                } catch (Throwable ignored249) {
                }
                HookAudit.recordPine("Patch249.GsKeys",
                        "BY_DESIGN", head249 + " " + top249);
                return;
            }
            String body249 = gsObj249(obj249, 0);
            String prefix249 = head249 + " keys=[";
            while (true) {
                if (prefix249.length() + body249.length()
                        + 1 <= 380) {
                    HookAudit.recordPine("Patch249.GsKeys",
                            "BY_DESIGN", prefix249 + body249
                                    + "]");
                    break;
                }
                int cut249 = body249.lastIndexOf(',',
                        380 - prefix249.length() - 1);
                if (cut249 <= 0) {
                    HookAudit.recordPine("Patch249.GsKeys",
                            "BY_DESIGN", prefix249
                                    + cap248(body249, 300)
                                    + "]");
                    break;
                }
                HookAudit.recordPine("Patch249.GsKeys",
                        "BY_DESIGN", prefix249
                                + body249.substring(0,
                                        cut249) + "]");
                body249 = body249.substring(cut249 + 1);
                prefix249 = head249 + " cont keys=[";
            }
        } catch (Throwable t249) {
            initErr249("gsKeys", t249);
        }
    }

    // Virtual tree only (host store stays name+size
    // only, isolation preserved). base.gs first, then
    // other .gs in app_flutter/ and files/, cap 8.
    private static void scanGs249(String stage249,
                                  File vData249) {
        try {
            if (vData249 == null) {
                HookAudit.recordPine("Patch249.GsKeys",
                        "BY_DESIGN", "stage=" + stage249
                                + " vData=null");
                return;
            }
            java.util.List<File> gs249 =
                    new java.util.ArrayList<>();
            String[] dirs249 = new String[]{
                    "app_flutter", "files"};
            StringBuilder dirInfo249 = new StringBuilder();
            for (int d249 = 0; d249 < dirs249.length;
                 d249++) {
                File dir249 = new File(vData249,
                        dirs249[d249]);
                File[] kids249 = dir249.isDirectory()
                        ? dir249.listFiles() : null;
                if (dirInfo249.length() > 0) {
                    dirInfo249.append(' ');
                }
                dirInfo249.append(dirs249[d249])
                        .append('=')
                        .append(kids249 == null ? "absent"
                                : String.valueOf(
                                        kids249.length));
                if (kids249 == null) continue;
                for (int i249 = 0; i249 < kids249.length;
                     i249++) {
                    File k249 = kids249[i249];
                    if (k249.isFile() && k249.getName()
                            .toLowerCase(
                                    java.util.Locale.ROOT)
                            .endsWith(".gs")) {
                        gs249.add(k249);
                    }
                }
            }
            if (gs249.isEmpty()) {
                HookAudit.recordPine("Patch249.GsKeys",
                        "BY_DESIGN", "stage=" + stage249
                                + " none=1 " + dirInfo249);
                return;
            }
            java.util.Collections.sort(gs249,
                    new java.util.Comparator<File>() {
                        @Override
                        public int compare(File a249,
                                           File b249) {
                            boolean ab249 = a249.getName()
                                    .equals("base.gs");
                            boolean bb249 = b249.getName()
                                    .equals("base.gs");
                            if (ab249 != bb249) {
                                return ab249 ? -1 : 1;
                            }
                            return a249.getName().compareTo(
                                    b249.getName());
                        }
                    });
            for (int i249 = 0; i249 < gs249.size()
                    && i249 < 8; i249++) {
                gsKeys249(stage249, gs249.get(i249));
            }
        } catch (Throwable t249) {
            initErr249("scanGs", t249);
        }
    }

    // Hydration: size + mtime age of the three store
    // files per stage, chg=1 when size/mtime moved
    // since the previous stage in this process.
    private static String hydraOne249(String label249,
                                      File f249,
                                      long now249) {
        try {
            if (f249 == null || !f249.isFile()) {
                String prev249 = sHydra249.put(label249,
                        "absent");
                return label249 + "[exists=0 chg="
                        + (prev249 == null ? "first"
                                : "absent".equals(prev249)
                                        ? "0" : "1")
                        + "]";
            }
            long size249 = f249.length();
            long mtime249 = f249.lastModified();
            long age249 = mtime249 > 0
                    ? (now249 - mtime249) / 1000L : -1L;
            String snap249 = size249 + ":" + mtime249;
            String prev249 = sHydra249.put(label249,
                    snap249);
            return label249 + "[exists=1 size=" + size249
                    + " ageSec=" + age249 + " chg="
                    + (prev249 == null ? "first"
                            : snap249.equals(prev249)
                                    ? "0" : "1")
                    + "]";
        } catch (Throwable t249) {
            return label249 + "[err=" + t249.getClass()
                    .getSimpleName() + "]";
        }
    }

    private static void hydration249(String stage249,
                                     File vData249) {
        try {
            if (vData249 == null) {
                HookAudit.recordPine("Patch249.Hydration",
                        "BY_DESIGN", "stage=" + stage249
                                + " vData=null");
                return;
            }
            long now249 = System.currentTimeMillis();
            HookAudit.recordPine("Patch249.Hydration",
                    "BY_DESIGN", "stage=" + stage249 + " "
                            + hydraOne249("base.gs",
                                    new File(vData249,
                                            "app_flutter"
                                                    + "/base.gs"),
                                    now249)
                            + " " + hydraOne249(
                                    "machat_preferences",
                                    new File(vData249,
                                            "shared_prefs/com"
                                                    + ".matchu"
                                                    + ".machat"
                                                    + "_preferences"
                                                    + ".xml"),
                                    now249)
                            + " " + hydraOne249(
                                    "deviceId.sp",
                                    new File(vData249,
                                            "shared_prefs"
                                                    + "/deviceId"
                                                    + ".sp.xml"),
                                    now249));
        } catch (Throwable t249) {
            initErr249("hydration", t249);
        }
    }

    // Lightweight hydration-only stages (+2s/+10s/+25s
    // after page finish), capped 12/process, own
    // background thread, independent of probe budget.
    private static void hydrationOnly249(
            final String stage249) {
        try {
            if (sHydraRuns249.incrementAndGet() > 12) {
                return;
            }
            Thread th249 = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        String guest249 = top.niunaijun
                                .blackbox.app.BActivityThread
                                .getAppPackageName();
                        int user249 = top.niunaijun.blackbox
                                .app.BActivityThread
                                .getUserId();
                        File vData249 = guest249 == null
                                ? null : top.niunaijun
                                        .blackbox.core.env
                                        .BEnvironment
                                        .getDataDir(guest249,
                                                user249);
                        hydration249(stage249, vData249);
                        storeStage252(stage249, vData249);
                    } catch (Throwable t249) {
                        initErr249("hydraOnly", t249);
                    }
                }
            }, "cl249-hydra");
            th249.setDaemon(true);
            th249.start();
        } catch (Throwable t249) {
            initErr249("hydraStart", t249);
        }
    }

    private static void probe248(final WebView view248,
                                 final String stage248) {
        try {
            // Budget: max 6 runs/process, >=15s apart for
            // page-finish runs so early pages cannot starve
            // the Task page; late10 always allowed.
            long nowMs248 = System.currentTimeMillis();
            if (sProbe248Runs.get() >= 6) return;
            if (!"late10".equals(stage248)
                    && nowMs248 - sProbe248LastMs < 15000L) {
                return;
            }
            if (!sProbe248Busy.compareAndSet(false, true)) {
                return;
            }
            sProbe248LastMs = nowMs248;
            sProbe248Runs.incrementAndGet();
            // Capture UI-side facts on the calling thread.
            final StringBuilder ctxChain248 =
                    new StringBuilder();
            String activity248 = "none";
            try {
                android.content.Context c248 = view248 == null
                        ? null : view248.getContext();
                int hops248 = 0;
                while (c248 != null && hops248 < 5) {
                    if (ctxChain248.length() > 0) {
                        ctxChain248.append('>');
                    }
                    ctxChain248.append(cleanName248(
                            c248.getClass().getSimpleName()));
                    if (c248 instanceof android.app.Activity) {
                        activity248 = cleanName248(c248
                                .getClass().getName());
                        break;
                    }
                    if (c248 instanceof
                            android.content.ContextWrapper) {
                        c248 = ((android.content
                                .ContextWrapper) c248)
                                .getBaseContext();
                    } else {
                        break;
                    }
                    hops248++;
                }
            } catch (Throwable t248) {
                initErr248("ctxChain", t248);
            }
            final String activityF248 = activity248;
            Thread th248 = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        probe248Body(stage248, ctxChain248
                                .toString(), activityF248);
                    } catch (Throwable t248) {
                        initErr248("body", t248);
                    } finally {
                        sProbe248Busy.set(false);
                    }
                }
            }, "cl248-probe");
            th248.setDaemon(true);
            th248.start();
        } catch (Throwable t248) {
            sProbe248Busy.set(false);
            initErr248("probeStart", t248);
        }
    }

    private static void probe248Body(String stage248,
                                     String ctxChain248,
                                     String activity248) {
        String guest248 = null;
        String host248 = null;
        int user248 = -1;
        android.app.Application app248 = null;
        try {
            guest248 = top.niunaijun.blackbox.app
                    .BActivityThread.getAppPackageName();
            user248 = top.niunaijun.blackbox.app
                    .BActivityThread.getUserId();
            app248 = top.niunaijun.blackbox.app
                    .BActivityThread.getApplication();
            host248 = BlackBoxCore.getHostPkg();
        } catch (Throwable t248) {
            initErr248("identity", t248);
        }
        // --- process / engine / activity ---
        try {
            String procCat248 = "unknown";
            String suffix248 = "none";
            try {
                String cmd248 = readSmall248(
                        new File("/proc/self/cmdline"), 256);
                int nul248 = cmd248.indexOf(0);
                if (nul248 >= 0) {
                    cmd248 = cmd248.substring(0, nul248);
                }
                cmd248 = cmd248.trim();
                int colon248 = cmd248.lastIndexOf(':');
                if (colon248 >= 0 && colon248 + 1
                        < cmd248.length()) {
                    String suf248 = cmd248.substring(
                            colon248 + 1);
                    suffix248 = suf248.matches(
                            "[A-Za-z0-9_]{1,20}")
                            ? suf248 : "other";
                }
                if (cmd248.contains("sandboxed_process")) {
                    procCat248 = "webview-sandbox";
                } else if (guest248 != null
                        && cmd248.equals(guest248)) {
                    procCat248 = "guest-main";
                } else if (host248 != null
                        && cmd248.equals(host248)) {
                    procCat248 = "host-main";
                } else if (colon248 >= 0) {
                    procCat248 = "subprocess";
                } else {
                    procCat248 = "other-main";
                }
            } catch (Throwable t248) {
                initErr248("cmdline", t248);
            }
            String appClass248 = app248 == null ? "null"
                    : cleanName248(app248.getClass()
                            .getSimpleName());
            int flutter248 = (activity248 != null
                    && activity248.toLowerCase(
                            java.util.Locale.ROOT)
                            .contains("flutter"))
                    || ctxChain248.toLowerCase(
                            java.util.Locale.ROOT)
                            .contains("flutter") ? 1 : 0;
            HookAudit.recordPine("Patch248.Proc", "BY_DESIGN",
                    "stage=" + stage248
                            + " pid=" + android.os.Process
                                    .myPid()
                            + " procCat=" + procCat248
                            + " suffix=" + suffix248
                            + " vUser=" + user248
                            + " activity=" + cap248(
                                    activity248, 80)
                            + " ctx=" + cap248(ctxChain248, 120)
                            + " appClass=" + appClass248
                            + " flutter=" + flutter248);
        } catch (Throwable t248) {
            initErr248("proc", t248);
        }
        // --- paths category ---
        File vData248 = null;
        File hostData248 = null;
        try {
            if (guest248 != null) {
                vData248 = top.niunaijun.blackbox.core.env
                        .BEnvironment.getDataDir(guest248,
                                user248);
            }
            android.content.Context hostCtx248 =
                    BlackBoxCore.getContext();
            if (hostCtx248 != null
                    && hostCtx248.getCacheDir() != null) {
                hostData248 = hostCtx248.getCacheDir()
                        .getParentFile();
            }
            String filesCat248 = "na";
            String filesTail248 = "na";
            String dataDirCat248 = "na";
            String dataDirTail248 = "na";
            String sourceCat248 = "na";
            if (app248 != null) {
                try {
                    File fd248 = app248.getFilesDir();
                    if (fd248 != null) {
                        filesCat248 = cat248(fd248
                                .getAbsolutePath(), guest248,
                                host248);
                        filesTail248 = tail248(fd248
                                .getAbsolutePath());
                    }
                } catch (Throwable t248) {
                    initErr248("filesDir", t248);
                }
                try {
                    android.content.pm.ApplicationInfo ai248 =
                            app248.getApplicationInfo();
                    if (ai248 != null) {
                        dataDirCat248 = cat248(ai248.dataDir,
                                guest248, host248);
                        dataDirTail248 = tail248(ai248.dataDir);
                        sourceCat248 = cat248(ai248.sourceDir,
                                guest248, host248);
                    }
                } catch (Throwable t248) {
                    initErr248("appInfoPath", t248);
                }
            }
            HookAudit.recordPine("Patch248.Paths", "BY_DESIGN",
                    "stage=" + stage248
                            + " filesCat=" + filesCat248
                            + " filesTail=" + filesTail248
                            + " dataDirCat=" + dataDirCat248
                            + " dataDirTail=" + dataDirTail248
                            + " sourceCat=" + sourceCat248
                            + " vDataExists=" + (vData248 != null
                                    && vData248.isDirectory()
                                    ? 1 : 0)
                            + " hostDataExists="
                            + (hostData248 != null
                                    && hostData248.isDirectory()
                                    ? 1 : 0));
        } catch (Throwable t248) {
            initErr248("paths", t248);
        }
        // --- store inventory: virtual (keys) + host
        // (name/size only) + other virtual users ---
        try {
            String[] subs248 = new String[]{
                    "shared_prefs", "files/datastore",
                    "files/mmkv", "databases", "app_flutter",
                    "files"};
            if (vData248 != null) {
                for (int i248 = 0; i248 < subs248.length;
                     i248++) {
                    listDir248("Patch248.StoreV",
                            "stage=" + stage248 + " v/"
                                    + subs248[i248],
                            new File(vData248, subs248[i248]),
                            "shared_prefs".equals(
                                    subs248[i248]));
                }
            } else {
                HookAudit.recordPine("Patch248.StoreV",
                        "BY_DESIGN", "stage=" + stage248
                                + " vData=null");
            }
            // Patch249: .gs contents (key names only)
            // + hydration snapshot, virtual tree only.
            scanGs249(stage248, vData248);
            hydration249(stage248, vData248);
            storeStage252(stage248, vData248);
            if (hostData248 != null) {
                for (int i248 = 0; i248 < subs248.length;
                     i248++) {
                    listDir248("Patch248.StoreH",
                            "stage=" + stage248 + " h/"
                                    + subs248[i248],
                            new File(hostData248, subs248[i248]),
                            false);
                }
            }
            if (guest248 != null) {
                for (int u248 = 0; u248 <= 3; u248++) {
                    if (u248 == user248) continue;
                    File other248 = top.niunaijun.blackbox
                            .core.env.BEnvironment
                            .getDataDir(guest248, u248);
                    if (other248 != null
                            && other248.isDirectory()) {
                        listDir248("Patch248.StoreOtherU",
                                "stage=" + stage248 + " u"
                                        + u248
                                        + "/shared_prefs",
                                new File(other248,
                                        "shared_prefs"),
                                false);
                    }
                }
            }
        } catch (Throwable t248) {
            initErr248("store", t248);
        }
        // --- PackageManager (guest view) ---
        try {
            String pm248 = "na";
            if (app248 != null && guest248 != null) {
                android.content.pm.PackageManager mgr248 =
                        app248.getPackageManager();
                String vn248 = "na";
                String vc248 = "na";
                String sig248 = "na";
                String meta248 = "na";
                String chan248 = "none";
                String inst248 = "na";
                try {
                    android.content.pm.PackageInfo pi248 =
                            mgr248.getPackageInfo(guest248,
                                    android.content.pm
                                            .PackageManager
                                            .GET_SIGNATURES
                                            | android.content.pm
                                                    .PackageManager
                                                    .GET_META_DATA);
                    if (pi248 != null) {
                        vn248 = pi248.versionName == null
                                ? "null" : "len"
                                        + pi248.versionName
                                                .length();
                        vc248 = String.valueOf(
                                pi248.versionCode);
                        sig248 = pi248.signatures == null
                                ? "null" : String.valueOf(
                                        pi248.signatures.length);
                    } else {
                        vn248 = "pi-null";
                    }
                } catch (Throwable t248) {
                    vn248 = "err:" + t248.getClass()
                            .getSimpleName();
                }
                try {
                    android.content.pm.ApplicationInfo ai248 =
                            mgr248.getApplicationInfo(guest248,
                                    android.content.pm
                                            .PackageManager
                                            .GET_META_DATA);
                    if (ai248 == null) {
                        meta248 = "ai-null";
                    } else if (ai248.metaData == null) {
                        meta248 = "null";
                    } else {
                        java.util.Set<String> keys248 =
                                ai248.metaData.keySet();
                        meta248 = String.valueOf(
                                keys248.size());
                        StringBuilder cb248 =
                                new StringBuilder();
                        for (String k248 : keys248) {
                            if (k248 != null && k248
                                    .toLowerCase(
                                            java.util.Locale
                                                    .ROOT)
                                    .contains("channel")) {
                                Object v248 = ai248.metaData
                                        .get(k248);
                                if (cb248.length() > 0) {
                                    cb248.append(',');
                                }
                                cb248.append(cleanName248(k248))
                                        .append(':')
                                        .append(v248 == null
                                                ? "null"
                                                : v248 instanceof
                                                        String
                                                ? "len" + ((String)
                                                        v248)
                                                        .length()
                                                : v248.getClass()
                                                        .getSimpleName());
                            }
                        }
                        if (cb248.length() > 0) {
                            chan248 = cap248(cb248.toString(),
                                    160);
                        }
                    }
                } catch (Throwable t248) {
                    meta248 = "err:" + t248.getClass()
                            .getSimpleName();
                }
                try {
                    String installer248 = mgr248
                            .getInstallerPackageName(guest248);
                    inst248 = installer248 == null ? "null"
                            : "len" + installer248.length();
                } catch (Throwable t248) {
                    inst248 = "err:" + t248.getClass()
                            .getSimpleName();
                }
                pm248 = "versionName=" + vn248
                        + " versionCode=" + vc248
                        + " sigCount=" + sig248
                        + " metaKeys=" + meta248
                        + " channelMeta=" + chan248
                        + " installer=" + inst248;
            }
            HookAudit.recordPine("Patch248.Pm", "BY_DESIGN",
                    "stage=" + stage248 + " " + pm248);
        } catch (Throwable t248) {
            initErr248("pm", t248);
        }
        // --- device id sources + Build lengths ---
        try {
            String aid248 = "na";
            try {
                if (app248 != null) {
                    String v248 = android.provider.Settings
                            .Secure.getString(app248
                                    .getContentResolver(),
                                    android.provider.Settings
                                            .Secure.ANDROID_ID);
                    if (v248 == null) {
                        aid248 = "null";
                    } else {
                        boolean zero248 = v248.length() > 0;
                        for (int i248 = 0; i248 < v248
                                .length(); i248++) {
                            if (v248.charAt(i248) != '0') {
                                zero248 = false;
                                break;
                            }
                        }
                        aid248 = "len" + v248.length()
                                + " zero=" + (zero248 ? 1 : 0);
                    }
                }
            } catch (Throwable t248) {
                aid248 = "err:" + t248.getClass()
                        .getSimpleName();
            }
            String gaid248 = "unavailable";
            try {
                ClassLoader cl248 = app248 == null
                        ? WebViewClientWrapper.class.getClassLoader()
                        : app248.getClassLoader();
                Class<?> client248 = Class.forName(
                        "com.google.android.gms.ads.identifier"
                                + ".AdvertisingIdClient",
                        false, cl248);
                java.lang.reflect.Method m248 = client248
                        .getMethod("getAdvertisingIdInfo",
                                android.content.Context.class);
                Object info248 = m248.invoke(null, app248);
                if (info248 == null) {
                    gaid248 = "null";
                } else {
                    Object id248 = info248.getClass()
                            .getMethod("getId")
                            .invoke(info248);
                    Object limit248 = info248.getClass()
                            .getMethod(
                                    "isLimitAdTrackingEnabled")
                            .invoke(info248);
                    String ids248 = id248 == null ? null
                            : id248.toString();
                    boolean zero248 = ids248 != null
                            && ids248.replace("-", "")
                                    .replace("0", "")
                                    .isEmpty()
                            && ids248.length() > 0;
                    gaid248 = ids248 == null ? "null"
                            : "len" + ids248.length()
                                    + " zero=" + (zero248 ? 1 : 0)
                                    + " limit=" + limit248;
                }
            } catch (Throwable t248) {
                Throwable cause248 = t248 instanceof
                        java.lang.reflect
                                .InvocationTargetException
                        && ((java.lang.reflect
                                .InvocationTargetException)
                                t248).getCause() != null
                        ? ((java.lang.reflect
                                .InvocationTargetException)
                                t248).getCause() : t248;
                gaid248 = "unavailable:" + cause248.getClass()
                        .getSimpleName();
            }
            HookAudit.recordPine("Patch248.Ids", "BY_DESIGN",
                    "stage=" + stage248
                            + " androidId=" + aid248
                            + " gaid=" + gaid248
                            + " modelLen=" + len248(
                                    android.os.Build.MODEL)
                            + " brandLen=" + len248(
                                    android.os.Build.BRAND)
                            + " manufLen=" + len248(
                                    android.os.Build
                                            .MANUFACTURER));
        } catch (Throwable t248) {
            initErr248("ids", t248);
        }
        // --- KeyStore alias presence (counts only) ---
        try {
            java.security.KeyStore ks248 =
                    java.security.KeyStore.getInstance(
                            "AndroidKeyStore");
            ks248.load(null);
            int total248 = 0;
            int secure248 = 0;
            int master248 = 0;
            int tink248 = 0;
            java.util.Enumeration<String> aliases248 =
                    ks248.aliases();
            while (aliases248.hasMoreElements()) {
                String a248 = aliases248.nextElement();
                total248++;
                if (a248 == null) continue;
                String low248 = a248.toLowerCase(
                        java.util.Locale.ROOT);
                if (low248.contains("secure")
                        || low248.contains("flutter")) {
                    secure248++;
                }
                if (low248.contains("master")) master248++;
                if (low248.contains("tink")
                        || low248.contains("androidx")) {
                    tink248++;
                }
            }
            HookAudit.recordPine("Patch248.KeyStore",
                    "BY_DESIGN", "stage=" + stage248
                            + " aliasCount=" + total248
                            + " secureLike=" + secure248
                            + " masterLike=" + master248
                            + " tinkLike=" + tink248);
        } catch (Throwable t248) {
            initErr248("keystore", t248);
        }
        try {
            HookAudit.recordPine("Patch248.Build",
                    "BY_DESIGN", "stage=" + stage248
                            + " probe-done store pm ids"
                            + " keystore armed");
            HookAudit.recordPine("Patch249.Build",
                    "BY_DESIGN", "stage=" + stage248
                            + " probe-done prefs-prio"
                            + " gs-keys hydration armed");
            HookAudit.recordPine("Patch250.Build",
                    "BY_DESIGN", "stage=" + stage248
                            + " ua-merge mode-marker armed");
            HookAudit.recordPine("Patch251.Build",
                    "BY_DESIGN", "stage=" + stage248
                            + " seq eval globals prompt"
                            + " override gate ua-shape"
                            + " armed");
            HookAudit.recordPine("Patch252.Build",
                    "BY_DESIGN", "stage=" + stage248
                            + " pigeon channel plugin"
                            + " dart-err route settings"
                            + " store-stage armed");
            WebViewUserAgentHook.summary252(
                    "probe:" + stage248);
        } catch (Throwable ignored248) {
        }
    }

    private static int len248(String s248) {
        return s248 == null ? -1 : s248.length();
    }

    // Patch248 JS: late bridge rescan +2s/+5s/+10s and on
    // reinject; window candidate names; direct getAppUser
    // call per candidate, field lengths only. Log-only,
    // fail-open; original bridge untouched (no wrapping).
    private static void inject248(WebView view248) {
        try {
            if (view248 == null) return;
            view248.evaluateJavascript(
                    "(function(){try{"
                    + "if(window.__cl248&&window.__cl248scan){window.__cl248scan('reinject');return 'rearmed248';}"
                    + "window.__cl248=1;var t0=Date.now();"
                    + "function now(){return Date.now()-t0;}"
                    + "function clean(s){try{return String(s).replace(/[^\\x20-\\x7e]/g,'?').replace(/[0-9a-fA-F]{16,}/g,'<hex>').substring(0,32);}catch(e){return '?';}}"
                    + "function desc(o,d){try{"
                    + " if(o===null)return 'null';var t=typeof o;"
                    + " if(t==='string'){try{var j=JSON.parse(o);return 'str:'+o.length+' json{'+desc(j,0)+'}';}catch(e){return 'str:'+o.length+' json:err';}}"
                    + " if(t!=='object')return t;"
                    + " if(Array.isArray(o))return 'arr:'+o.length;"
                    + " var ks=Object.keys(o).slice(0,20),out=[];"
                    + " for(var i=0;i<ks.length;i++){var k=ks[i],v;"
                    + "  try{v=o[k];}catch(e){out.push(k+'(err)');continue;}"
                    + "  if(typeof v==='string')out.push(k+'(str:'+v.length+')');"
                    + "  else if(Array.isArray(v))out.push(k+'(arr:'+v.length+')');"
                    + "  else if(v&&typeof v==='object'&&d<1)out.push(k+'{'+desc(v,d+1)+'}');"
                    + "  else out.push(k+'('+typeof v+')');}"
                    + " return out.join(',');"
                    + "}catch(e){return 'err';}}"
                    + "function cands(){var out=[];try{"
                    + " var names=Object.getOwnPropertyNames(window);"
                    + " for(var i=0;i<names.length&&out.length<12;i++){var nm=names[i],obj=null;"
                    + "  try{obj=window[nm];}catch(e){continue;}"
                    + "  if(!obj||(typeof obj!=='object'&&typeof obj!=='function'))continue;"
                    + "  var has=false;try{has=('callHandler' in obj)||('callHander' in obj)||('getAppUser' in obj);}catch(e){}"
                    + "  var nameHit=/flutter|bridge|native|android|webkit|handler|appuser/i.test(nm);"
                    + "  if(has||nameHit)out.push({name:nm,obj:obj,has:has});}"
                    + "}catch(e){}return out;}"
                    + "function report(tag,via,v){try{console.log('Patch248Bridge '+tag+' via='+clean(via)+' t='+now()+' '+desc(v,0));}catch(e){}}"
                    + "function scan(tag){try{"
                    + " var cs=cands();var names=[];var called=0;"
                    + " for(var i=0;i<cs.length;i++)names.push(clean(cs[i].name)+(cs[i].has?'*':''));"
                    + " console.log('Patch248Win '+tag+' t='+now()+' cands='+(names.length?names.join(','):'none'));"
                    + " for(var j=0;j<cs.length&&called<3;j++){var c=cs[j];if(!c.has)continue;"
                    + "  try{var meth=null,r;"
                    + "   if(typeof c.obj.getAppUser==='function'){meth='getAppUser';r=c.obj.getAppUser();}"
                    + "   else if(typeof c.obj.callHandler==='function'){meth='callHandler';r=c.obj.callHandler('getAppUser');}"
                    + "   else if(typeof c.obj.callHander==='function'){meth='callHander';r=c.obj.callHander('getAppUser');}"
                    + "   else continue;"
                    + "   called++;"
                    + "   (function(via,rr){"
                    + "    if(rr&&typeof rr.then==='function'){rr.then(function(v){report(tag,via,v);},function(e){try{console.log('Patch248Bridge '+tag+' via='+clean(via)+' rejected '+(e&&e.name?e.name:'err'));}catch(x){}});}"
                    + "    else report(tag,via,rr);"
                    + "   })(c.name+'.'+meth,r);"
                    + "  }catch(e){try{console.log('Patch248Bridge '+tag+' via='+clean(c.name)+' err='+(e&&e.name?e.name:'err'));}catch(x){}}"
                    + " }"
                    + " if(!called)console.log('Patch248Bridge '+tag+' t='+now()+' none=1');"
                    + "}catch(e){try{console.log('Patch248Bridge '+tag+' err='+(e&&e.name?e.name:'err'));}catch(x){}}}"
                    + "window.__cl248scan=scan;"
                    + "scan('t0');"
                    + "try{setTimeout(function(){scan('plus2s');},2000);}catch(e){}"
                    + "try{setTimeout(function(){scan('plus5s');},5000);}catch(e){}"
                    + "try{setTimeout(function(){scan('plus10s');},10000);}catch(e){}"
                    + "return 'armed248';}catch(e){return 'err248';}})()",
                    null);
        } catch (Throwable ignored248) {
        }
    }

    // Patch249 JS: (a) console hook catching
    // getAppUser-related objects the page itself logs
    // (bridge lives in a closure, not on window, log
    // __30) -- field lengths only, original console
    // call forwarded unchanged; (b) direct read-only
    // window.flutter_inappwebview.callHandler(
    // 'getAppUser') at t0/+2s/+5s/+10s, on
    // flutterInAppWebViewPlatformReady and on reinject.
    // Secret values are never logged: key names +
    // string lengths only.
    private static void inject249(WebView view249) {
        try {
            if (view249 == null) return;
            view249.evaluateJavascript(
                    "(function(){try{"
                    + "if(window.__cl249&&window.__cl249scan){window.__cl249scan('reinject');return 'rearmed249';}"
                    + "window.__cl249=1;var t0=Date.now();var capN=0;var seen={};var emitting=false;var hooked=0;"
                    + "function now(){return Date.now()-t0;}"
                    + "function clean(s){try{return String(s).replace(/[^\\x20-\\x7e]/g,'?').replace(/[0-9a-fA-F]{16,}/g,'<hex>').substring(0,32);}catch(e){return '?';}}"
                    + "function desc(o,d){try{"
                    + " if(o===null)return 'null';var t=typeof o;"
                    + " if(t==='string'){try{var j=JSON.parse(o);return 'str:'+o.length+' json{'+desc(j,0)+'}';}catch(e){return 'str:'+o.length+' json:err';}}"
                    + " if(t!=='object')return t;"
                    + " if(Array.isArray(o))return 'arr:'+o.length;"
                    + " var ks=Object.keys(o).slice(0,20),out=[];"
                    + " for(var i=0;i<ks.length;i++){var k=ks[i],v;"
                    + "  try{v=o[k];}catch(e){out.push(clean(k)+'(err)');continue;}"
                    + "  if(typeof v==='string')out.push(clean(k)+'(str:'+v.length+')');"
                    + "  else if(Array.isArray(v))out.push(clean(k)+'(arr:'+v.length+')');"
                    + "  else if(v&&typeof v==='object'&&d<1)out.push(clean(k)+'{'+desc(v,d+1)+'}');"
                    + "  else out.push(clean(k)+'('+typeof v+')');}"
                    + " return out.join(',');"
                    + "}catch(e){return 'err';}}"
                    + "var origLog=console.log;"
                    + "function emit(line){if(emitting||capN>=80)return;capN++;emitting=true;try{origLog.call(console,line);}catch(e){}emitting=false;}"
                    + "function inspect(args,level){try{"
                    + " if(emitting)return;var hit=false,parts=[];"
                    + " for(var i=0;i<args.length&&i<6;i++){var a=args[i];"
                    + "  if(typeof a==='string'){if(/^Patch2[0-9][0-9]/.test(a))return;"
                    + "   if(/getAppUser|appUser/i.test(a)){hit=true;parts.push('str:'+a.length);}}"
                    + "  else if(a&&typeof a==='object'){var d=desc(a,0);"
                    + "   if(/token|deviceId|channel|appVersion|userId/i.test(d)){hit=true;parts.push(d);}}}"
                    + " if(!hit)return;"
                    + " var sig=level+'|'+parts.join('|');if(seen[sig])return;seen[sig]=1;"
                    + " emit('Patch249Console '+level+' t='+now()+' '+parts.join(' '));"
                    + "}catch(e){}}"
                    + "var levels=['log','info','warn','error','debug'];"
                    + "for(var li=0;li<levels.length;li++){(function(lv){try{"
                    + " var orig=console[lv];if(typeof orig!=='function')return;"
                    + " console[lv]=function(){try{inspect(arguments,lv);}catch(e){}return orig.apply(console,arguments);};"
                    + " if(console[lv]!==orig)hooked++;"
                    + "}catch(e){}})(levels[li]);}"
                    + "var calls=0;"
                    + "function flutterCall(tag){try{"
                    + " var f=window.flutter_inappwebview;"
                    + " if(!f||typeof f.callHandler!=='function'){emit('Patch249Flutter '+tag+' t='+now()+' absent=1');return;}"
                    + " if(calls>=12)return;calls++;"
                    + " var settled=false;var r=f.callHandler('getAppUser');"
                    + " if(r&&typeof r.then==='function'){"
                    + "  r.then(function(v){settled=true;emit('Patch249Flutter '+tag+' t='+now()+' '+desc(v,0));},"
                    + "   function(e){settled=true;emit('Patch249Flutter '+tag+' t='+now()+' rejected='+(e&&e.name?clean(e.name):'err'));});"
                    + "  try{setTimeout(function(){if(!settled)emit('Patch249Flutter '+tag+' t='+now()+' pending3s=1');},3000);}catch(e){}"
                    + " }else{emit('Patch249Flutter '+tag+' t='+now()+' sync '+desc(r,0));}"
                    + "}catch(e){emit('Patch249Flutter '+tag+' t='+now()+' err='+(e&&e.name?clean(e.name):'err'));}}"
                    + "function mode250(tag){try{var ua=navigator.userAgent||'';var toks=ua.split(/\\s+/);var names=[];for(var i=0;i<toks.length&&names.length<10;i++){var tk=toks[i].replace(/^[();,]+|[();,]+$/g,'');var cut=tk.length;var sl=tk.indexOf('/');if(sl>0)cut=Math.min(cut,sl);var eq=tk.indexOf('=');if(eq>0)cut=Math.min(cut,eq);var nm=tk.substring(0,cut);if(nm&&!/^(Mozilla|AppleWebKit|Chrome|Safari|Version|Mobile|Linux|Android|Build|wv|KHTML|Gecko|like)$/.test(nm))names.push(clean(nm)+':'+(tk.length-cut));}"
                    + " var br=[];var cand=['flutter_inappwebview','Android','JSBridge','JsBridge','webkit','callHander','getAppUser','isNeedToken'];for(var j=0;j<cand.length;j++){try{if(typeof window[cand[j]]!=='undefined')br.push(cand[j]+':'+typeof window[cand[j]]);}catch(e){}}"
                    + " var ls=0;try{ls=localStorage.length;}catch(e){ls=-1;}"
                    + " var ck='';try{ck=document.cookie.split(';').map(function(c){return clean(c.split('=')[0].trim());}).filter(function(x){return x;}).slice(0,10).join(',');}catch(e){ck='err';}"
                    + " var need='na';try{if(typeof window.isNeedToken==='boolean')need=String(window.isNeedToken);}catch(e){}"
                    + " emit('Patch250Mode '+tag+' t='+now()+' uaLen='+ua.length+' uaNames=['+names.join(',')+'] bridge=['+br.join(',')+'] needFlag='+need+' lsCount='+ls+' cookieNames=['+ck+']');}catch(e){emit('Patch250Mode '+tag+' err=1');}}"
                    + "window.__cl249scan=flutterCall;"
                    + "try{window.addEventListener('flutterInAppWebViewPlatformReady',function(){flutterCall('ready');});}catch(e){}"
                    + "emit('Patch249Console armed t=0 hooked='+hooked);"
                    + "flutterCall('t0');mode250('t0');"
                    + "try{setTimeout(function(){flutterCall('plus2s');},2000);}catch(e){}"
                    + "try{setTimeout(function(){flutterCall('plus5s');mode250('plus5s');},5000);}catch(e){}"
                    + "try{setTimeout(function(){flutterCall('plus10s');},10000);}catch(e){}"
                    + "return 'armed249';}catch(e){return 'err249';}})()",
                    null);
        } catch (Throwable ignored249) {
        }
    }



    // ---- Patch252: channel-add condition clues ----
    // Login-state / GetStorage token presence per stage
    // (ctor, load, channel-add attempt, probe, hydration)
    // plus channel/appVersion source summary. Length
    // bucket / bool / key name / exception class only;
    // values and hashes are never logged. Virtual tree
    // only, host prefs isolation unchanged.
    private static final java.util.concurrent.atomic
            .AtomicInteger sStore252 =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic
            .AtomicInteger sStorePrio252 =
            new java.util.concurrent.atomic.AtomicInteger();
    // channelAdd stages have a RESERVED cap: load/ctor
    // flood can never starve the decisive stage.
    private static final java.util.concurrent.atomic
            .AtomicInteger sStoreChannel252 =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic
            .AtomicInteger sStoreSuppressed252 =
            new java.util.concurrent.atomic.AtomicInteger();
    // Suppressed lines are themselves capped, and
    // postMessage store stages keep only the first
    // few so a message flood cannot burn the whole
    // channelAdd reserve before a real add arrives.
    private static final java.util.concurrent.atomic
            .AtomicInteger sStoreSuppressedLines252 =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic
            .AtomicInteger sStorePost252 =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final long sT0_252 =
            System.currentTimeMillis();

    // Exception simple name, whitelist-validated.
    private static String errName252(Throwable t252) {
        try {
            String n252 = t252 == null ? "null"
                    : t252.getClass().getSimpleName();
            if (n252.length() == 0 || n252.length() > 48) {
                return "err";
            }
            for (int i252 = 0; i252 < n252.length();
                    i252++) {
                char c252 = n252.charAt(i252);
                boolean ok252 = (c252 >= 'A' && c252 <= 'Z')
                        || (c252 >= 'a' && c252 <= 'z')
                        || (c252 >= '0' && c252 <= '9')
                        || c252 == '_' || c252 == '$';
                if (!ok252) return "err";
            }
            return n252;
        } catch (Throwable ignored252) {
            return "err";
        }
    }

    // Store key name: LAST segment only, validated as a
    // plain key token, else length/invalid. A key could
    // itself be a secret value used as a map key, and
    // parent path segments are never logged.
    private static String safeKey252(String key252) {
        try {
            if (key252 == null) return "null";
            String seg252 = key252;
            int cut252 = Math.max(seg252.lastIndexOf('.'),
                    seg252.lastIndexOf('/'));
            if (cut252 >= 0 && cut252 < seg252.length()
                    - 1) {
                seg252 = seg252.substring(cut252 + 1);
            }
            int len252 = seg252.length();
            if (len252 == 0 || len252 > 48) {
                return "len" + len252 + ":invalid";
            }
            char f252 = seg252.charAt(0);
            if (!((f252 >= 'A' && f252 <= 'Z')
                    || (f252 >= 'a' && f252 <= 'z')
                    || f252 == '_')) {
                return "len" + len252 + ":invalid";
            }
            int digitRun252 = 0;
            for (int i252 = 0; i252 < len252; i252++) {
                char c252 = seg252.charAt(i252);
                boolean digit252 = c252 >= '0'
                        && c252 <= '9';
                digitRun252 = digit252 ? digitRun252 + 1
                        : 0;
                if (digitRun252 > 8) {
                    return "len" + len252 + ":invalid";
                }
                boolean ok252 = digit252
                        || (c252 >= 'A' && c252 <= 'Z')
                        || (c252 >= 'a' && c252 <= 'z')
                        || c252 == '_' || c252 == '-';
                if (!ok252) {
                    return "len" + len252 + ":invalid";
                }
            }
            return seg252;
        } catch (Throwable ignored252) {
            return "invalid";
        }
    }

    private static void storeSuppressed252(
            String bucket252) {
        try {
            int n252 = sStoreSuppressed252
                    .incrementAndGet();
            // First suppressed line plus every 20th,
            // at most 10 such lines in total, so
            // suppression itself is visible without
            // flooding the export.
            if ((n252 == 1 || n252 % 20 == 0)
                    && sStoreSuppressedLines252
                            .incrementAndGet() <= 10) {
                HookAudit.recordPine(
                        "Patch252.StoreStage", "BY_DESIGN",
                        "stage=suppressed bucket="
                        + bucket252 + " suppressedCount="
                        + n252 + " tMs=" + (System
                                .currentTimeMillis()
                                - sT0_252));
            }
        } catch (Throwable ignored252) {
        }
    }

    public static void storeStage252Async(
            final String stage252) {
        try {
            boolean channel252 = stage252 != null
                    && stage252.startsWith("channelAdd");
            boolean prio252 = stage252 != null
                    && stage252.startsWith("load:");
            boolean post252 = "channelAdd:postMessage"
                    .equals(stage252);
            if (post252) {
                if (sStorePost252.incrementAndGet() > 2) {
                    storeSuppressed252("postMessage");
                    return;
                }
            } else if (channel252) {
                if (sStoreChannel252.incrementAndGet()
                        > 8) {
                    storeSuppressed252("channelAdd");
                    return;
                }
            } else if (prio252) {
                if (sStorePrio252.incrementAndGet() > 8) {
                    storeSuppressed252("load");
                    return;
                }
            } else if (sStore252.incrementAndGet() > 12) {
                storeSuppressed252("ordinary");
                return;
            }
            Thread th252 = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        String guest252 = top.niunaijun
                                .blackbox.app.BActivityThread
                                .getAppPackageName();
                        int user252 = top.niunaijun
                                .blackbox.app.BActivityThread
                                .getUserId();
                        File vData252 = guest252 == null
                                ? null : top.niunaijun
                                        .blackbox.core.env
                                        .BEnvironment
                                        .getDataDir(guest252,
                                                user252);
                        storeStage252(stage252, vData252);
                    } catch (Throwable t252) {
                        HookAudit.recordPine(
                                "Patch252.StoreStage",
                                "BY_DESIGN", "stage="
                                + stage252 + " err="
                                + errName252(t252));
                    }
                }
            }, "cl252-store");
            th252.setDaemon(true);
            th252.start();
        } catch (Throwable ignored252) {
        }
    }

    // flags252: [found, token, user,
    // loginBool(-1 unknown/0/1/2 conflict), channel,
    // appVersion, device, trunc, loginConflict]
    private static void collect252(Object value252,
            String path252, int depth252,
            StringBuilder entries252, int[] flags252) {
        try {
            if (depth252 > 3 || flags252[0] > 200) {
                flags252[7] = 1;
                return;
            }
            if (value252 instanceof org.json.JSONObject) {
                org.json.JSONObject obj252 =
                        (org.json.JSONObject) value252;
                java.util.Iterator<String> it252 =
                        obj252.keys();
                int seen252 = 0;
                while (it252.hasNext()) {
                    if (seen252++ >= 200) {
                        flags252[7] = 1;
                        break;
                    }
                    String key252 = it252.next();
                    Object child252 = obj252.opt(key252);
                    String low252 = key252 == null ? ""
                            : key252.toLowerCase(
                                    java.util.Locale.ROOT);
                    // FCM/push/CSRF tokens are not the
                    // login token.
                    boolean isToken252 = low252
                            .contains("token")
                            && !low252.contains("fcm")
                            && !low252.contains("push")
                            && !low252.contains("csrf")
                            && !low252.contains("firebase");
                    boolean isUser252 = low252
                            .contains("userid")
                            || low252.equals("uid")
                            || low252.contains("user_id");
                    boolean isLogin252 = low252
                            .contains("login")
                            || low252.contains("logged");
                    boolean isChannel252 = low252
                            .contains("channel");
                    boolean isVersion252 = low252
                            .contains("appversion")
                            || low252.contains("app_version")
                            || low252.equals("version");
                    boolean isDevice252 = low252
                            .contains("deviceid")
                            || low252.contains("device_id");
                    if (isToken252 || isUser252
                            || isLogin252 || isChannel252
                            || isVersion252 || isDevice252) {
                        flags252[0]++;
                        String shape252;
                        if (child252 == null
                                || child252 == org.json
                                        .JSONObject.NULL) {
                            shape252 = "null";
                        } else if (child252 instanceof
                                String) {
                            shape252 = "str:" + bucket248(
                                    ((String) child252)
                                            .length());
                            String trimmed252 =
                                    ((String) child252)
                                            .trim();
                            // Blank / "null" / "undefined"
                            // strings are absent, not
                            // present.
                            if (trimmed252.length() > 0
                                    && !"null".equalsIgnoreCase(
                                            trimmed252)
                                    && !"undefined"
                                            .equalsIgnoreCase(
                                                    trimmed252)) {
                                // tokenType/expire/count
                                // keys are not the token.
                                if (isToken252
                                        && !low252.contains(
                                                "type")
                                        && !low252.contains(
                                                "expire")
                                        && !low252.contains(
                                                "count")
                                        && !low252.contains(
                                                "time")) {
                                    flags252[1] = 1;
                                }
                                if (isUser252) {
                                    flags252[2] = 1;
                                }
                                if (isChannel252) {
                                    flags252[4] = 1;
                                }
                                if (isVersion252) {
                                    flags252[5] = 1;
                                }
                                if (isDevice252) {
                                    flags252[6] = 1;
                                }
                            }
                        } else if (child252 instanceof
                                Boolean) {
                            // Login state bool only;
                            // other bools stay shape-only.
                            shape252 = isLogin252
                                    ? "bool=" + (((Boolean)
                                            child252)
                                            .booleanValue()
                                            ? 1 : 0)
                                    : "bool";
                            if (isLogin252) {
                                int v252 = ((Boolean)
                                        child252)
                                        .booleanValue()
                                        ? 1 : 0;
                                if (flags252[3] == -1) {
                                    flags252[3] = v252;
                                } else if (flags252[3]
                                        != v252) {
                                    // Conflicting login
                                    // bools: say so
                                    // (2), never silently
                                    // keep the last.
                                    flags252[3] = 2;
                                    flags252[8] = 1;
                                }
                            }
                        } else if (child252 instanceof
                                Number) {
                            shape252 = "num";
                            if (isUser252) flags252[2] = 1;
                        } else if (child252 instanceof
                                org.json.JSONObject) {
                            shape252 = "obj";
                        } else if (child252 instanceof
                                org.json.JSONArray) {
                            shape252 = "arr:"
                                    + ((org.json.JSONArray)
                                            child252).length();
                        } else {
                            shape252 = safeKey252(
                                    child252.getClass()
                                            .getSimpleName());
                        }
                        // Entries cap is small (120) and
                        // entries go LAST in the line, so
                        // decisive fields survive
                        // truncation; overflow sets trunc.
                        if (entries252.length() < 120) {
                            if (entries252.length() > 0) {
                                entries252.append(',');
                            }
                            entries252.append(
                                    safeKey252(key252))
                                    .append("@d")
                                    .append(depth252)
                                    .append(':')
                                    .append(shape252);
                        } else {
                            flags252[7] = 1;
                        }
                    }
                    collect252(child252, path252,
                            depth252 + 1, entries252,
                            flags252);
                }
                return;
            }
            if (value252 instanceof org.json.JSONArray) {
                org.json.JSONArray arr252 =
                        (org.json.JSONArray) value252;
                if (arr252.length() > 20) {
                    flags252[7] = 1;
                }
                for (int i252 = 0; i252 < arr252.length()
                        && i252 < 20; i252++) {
                    collect252(arr252.opt(i252), path252,
                            depth252 + 1, entries252,
                            flags252);
                }
                return;
            }
            if (value252 instanceof String
                    && depth252 < 3) {
                String text252 = ((String) value252)
                        .trim();
                if (text252.startsWith("{")) {
                    try {
                        collect252(new org.json.JSONObject(
                                text252), path252,
                                depth252 + 1, entries252,
                                flags252);
                    } catch (Throwable ignored252) {
                        flags252[7] = 1;
                    }
                }
            }
        } catch (Throwable ignored252) {
            try {
                flags252[7] = 1;
            } catch (Throwable ignored252b) {
            }
        }
    }

    // Patch253: names which key(s) fed loginBool.
    // Only login bools are written as "key@dN:bool=0/1".
    private static String loginKeys253(CharSequence entries) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("([^,\\[\\] ]+)@d[0-9]:bool=([01])")
                .matcher(entries);
        StringBuilder out = new StringBuilder();
        while (m.find() && out.length() < 60) {
            if (out.length() > 0) out.append(',');
            out.append(m.group(1)).append('=').append(m.group(2));
        }
        return out.length() == 0 ? "none" : out.toString();
    }

    private static void storeStage252(String stage252,
            File vData252) {
        try {
            String base252 = "absent";
            int[] flags252 = new int[]{0, 0, 0, -1, 0, 0,
                    0, 0, 0};
            int parsePartial252 = 0;
            StringBuilder entries252 = new StringBuilder();
            String parse252 = "na";
            if (vData252 != null) {
                File gs252 = new File(vData252,
                        "app_flutter/base.gs");
                if (gs252.isFile()) {
                    long age252 = gs252.lastModified() > 0
                            ? (System.currentTimeMillis()
                                    - gs252.lastModified())
                                    / 1000L : -1L;
                    base252 = "exists=1 size="
                            + gs252.length() + " ageSec="
                            + age252;
                    try {
                        String text252 = readSmall248(
                                gs252, 524288);
                        String trimmed252 = text252 == null
                                ? "{}" : text252.trim();
                        // Partial read (file larger than
                        // the cap) or a truncated tail:
                        // presence flags may under-report.
                        if (gs252.length() > 524288
                                || (trimmed252.length() > 0
                                        && !trimmed252
                                                .endsWith(
                                                        "}"))) {
                            parsePartial252 = 1;
                        }
                        collect252(new org.json.JSONObject(
                                trimmed252),
                                "", 0, entries252,
                                flags252);
                        parse252 = "ok";
                    } catch (Throwable t252) {
                        parse252 = "err=" + errName252(t252);
                        parsePartial252 = 1;
                    }
                } else {
                    base252 = "exists=0";
                }
            } else {
                base252 = "vData=null";
            }
            // Channel/appVersion source summary (see also
            // Patch251.Gate meta names + Patch248.Pm).
            String meta252 = "na";
            String version252 = "na";
            String installer252 = "na";
            try {
                android.app.Application app252 = top
                        .niunaijun.blackbox.app
                        .BActivityThread.getApplication();
                String guest252 = top.niunaijun.blackbox
                        .app.BActivityThread
                        .getAppPackageName();
                if (app252 != null && guest252 != null) {
                    android.content.pm.PackageManager
                            pm252 = app252
                                    .getPackageManager();
                    android.content.pm.PackageInfo pi252 =
                            pm252.getPackageInfo(guest252,
                                    android.content.pm
                                            .PackageManager
                                            .GET_META_DATA);
                    if (pi252 != null) {
                        version252 = pi252.versionName
                                == null ? "null" : "len"
                                        + pi252.versionName
                                                .length();
                        if (pi252.applicationInfo != null
                                && pi252.applicationInfo
                                        .metaData != null) {
                            StringBuilder mb252 =
                                    new StringBuilder();
                            for (String k252 : pi252
                                    .applicationInfo
                                    .metaData.keySet()) {
                                if (k252 != null && k252
                                        .toLowerCase(
                                                java.util
                                                        .Locale
                                                        .ROOT)
                                        .contains(
                                                "channel")) {
                                    Object v252 = pi252
                                            .applicationInfo
                                            .metaData.get(k252);
                                    if (mb252.length() > 0) {
                                        mb252.append(',');
                                    }
                                    mb252.append(
                                            safeKey252(k252))
                                            .append(':')
                                            .append(v252
                                                    instanceof
                                                            String
                                                    ? bucket248(
                                                            ((String)
                                                                    v252)
                                                                    .length())
                                                    : v252 == null
                                                    ? "null"
                                                    : "nonStr");
                                }
                            }
                            meta252 = mb252.length() == 0
                                    ? "none" : mb252
                                            .toString();
                        } else {
                            meta252 = "null";
                        }
                    }
                    String inst252 = pm252
                            .getInstallerPackageName(
                                    guest252);
                    installer252 = inst252 == null ? "null"
                            : inst252.contains("vending")
                            ? "vending" : "other:len"
                                    + inst252.length();
                }
            } catch (Throwable t252) {
                meta252 = "err=" + errName252(t252);
            }
            // Decisive fields first (meta/version/
            // installer before entries); entries last so
            // truncation can only cut entries.
            String line252 = "stage=" + stage252
                    + " tMs=" + (System
                            .currentTimeMillis() - sT0_252)
                    + " baseGs[" + base252 + "] parse="
                    + parse252
                    + " parsePartial=" + parsePartial252
                    + " tokenPresent=" + flags252[1]
                    + " userPresent=" + flags252[2]
                    + " loginBool=" + flags252[3]
                    + " loginKeys=[" + loginKeys253(entries252) + "]"
                    + " loginConflict=" + flags252[8]
                    + " channelPresent=" + flags252[4]
                    + " appVersionPresent=" + flags252[5]
                    + " devicePresent=" + flags252[6]
                    + " found=" + flags252[0]
                    + " trunc=" + flags252[7]
                    + " metaChannel=" + meta252
                    + " versionName=" + version252
                    + " installer=" + installer252
                    + " entries=[" + (entries252.length()
                            == 0 ? "none" : entries252
                                    .toString()) + "]";
            if (line252.length() > 380) {
                line252 = line252.substring(0, 372)
                        + " trunc=1]";
            }
            HookAudit.recordPine("Patch252.StoreStage",
                    "BY_DESIGN", line252);
        } catch (Throwable t252) {
            try {
                HookAudit.recordPine("Patch252.StoreStage",
                        "BY_DESIGN", "stage=" + stage252
                        + " err=" + errName252(t252));
            } catch (Throwable ignored252) {
            }
        }
    }

    // Patch252 JS: window error + unhandled rejection
    // census. Category, error name and message length /
    // keyword booleans only; the script is designed
    // not to send message text. Original handlers are
    // untouched (plain addEventListener, no
    // preventDefault). If installing the second
    // listener (or the armed line) throws, the first
    // listener is removed again, so a retry cannot
    // double-register it.
    private static final java.util.concurrent.atomic
            .AtomicInteger sJsInject252 =
            new java.util.concurrent.atomic.AtomicInteger();

    private static void inject252(WebView view252) {
        try {
            if (view252 == null) return;
            view252.evaluateJavascript(
                    "(function(){try{"
                    + "if(window.__cl252)return 'armed252';"
                    + "var t0=Date.now();var n=0;var seq=0;"
                    + "function clean(s){try{s=String(s);return /^[A-Za-z][A-Za-z0-9_.-]{0,31}$/.test(s)?s:'other:len'+s.length;}catch(e){return '?';}}"
                    + "function kw(m){var s='';try{s=String(m||'').toLowerCase();}catch(e){}return 'token='+(s.indexOf('token')>=0?1:0)+' channel='+(s.indexOf('channel')>=0?1:0)+' bridge='+(s.indexOf('bridge')>=0?1:0)+' flutter='+(s.indexOf('flutter')>=0?1:0)+' undefined='+(s.indexOf('undefined')>=0?1:0)+' notFunction='+(s.indexOf('not a function')>=0?1:0);}"
                    + "function emit(kind,err,msg){try{if(n++>=40)return;console.log('Patch252JsErr kind='+kind+' seq='+(++seq)+' t='+(Date.now()-t0)+' errName='+clean(err&&err.name?err.name:'none')+' msgLen='+(msg?String(msg).length:0)+' '+kw(msg));}catch(e){}}"
                    + "var h1=function(e){try{emit('error',e&&e.error,e&&e.message);}catch(x){}};"
                    + "var h2=function(e){try{var r=e&&e.reason;emit('rejection',r,r&&r.message?r.message:r);}catch(x){}};"
                    + "window.addEventListener('error',h1);"
                    + "window.addEventListener('unhandledrejection',h2);"
                    // Flag set only AFTER listeners are
                    // installed; a failure above leaves
                    // the page re-armable.
                    + "window.__cl252=1;"
                    + "console.log('Patch252JsErr armed seq=0 t=0');"
                    + "return 'armed252';}catch(e){try{window.removeEventListener('error',h1);}catch(x){}try{window.removeEventListener('unhandledrejection',h2);}catch(x){}try{delete window.__cl252;}catch(x){}return 'err252';}})()",
                    new android.webkit
                            .ValueCallback<String>() {
                        @Override
                        public void onReceiveValue(
                                String value252) {
                            try {
                                if (sJsInject252
                                        .incrementAndGet()
                                        > 20) {
                                    return;
                                }
                                String result252 =
                                        value252 == null
                                                ? "null"
                                                : value252
                                                        .contains(
                                                                "armed252")
                                                ? "armed"
                                                : value252
                                                        .contains(
                                                                "err252")
                                                ? "err"
                                                : "other:len"
                                                        + value252
                                                                .length();
                                HookAudit.recordPine(
                                        "Patch252.JsErr",
                                        "BY_DESIGN",
                                        "kind=inject result="
                                        + result252
                                        + " tMs=" + (System
                                                .currentTimeMillis()
                                                - sT0_252));
                            } catch (Throwable ignored252) {
                            }
                        }
                    });
        } catch (Throwable ignored252) {
        }
    }

    // Patch251 JS: full bridge-global census. Known
    // bridge globals with typeof, own window keys
    // matching bridge/postMessage/callHandler/flutter/
    // dsbridge/wvjb/uni/plus/cordova (names only), and
    // bridge-ready event listeners. Stages t0/+2s/+5s/
    // +10s and reinject (same page) vs fresh t0 (new
    // page / reload). No values are read or logged.
    private static void inject251(WebView view251,
            String stage251) {
        try {
            if (view251 == null) return;
            view251.evaluateJavascript(
                    "(function(){try{"
                    + "if(window.__cl251&&window.__cl251scan){window.__cl251scan('reinject-" + stage251 + "');if(window.__cl251arm)window.__cl251arm();return 'rearmed251';}"
                    + "window.__cl251=1;var t0=Date.now();"
                    + "function now(){return Date.now()-t0;}"
                    + "function clean(s){try{return String(s).replace(/[^\\x20-\\x7e]/g,'?').replace(/[0-9a-fA-F]{16,}/g,'<hex>').substring(0,24);}catch(e){return '?';}}"
                    + "var known=['dsBridge','_dsbridge','_dsb','WebViewJavascriptBridge','WVJBCallbacks','uni','plus','__dcloud_weex_','__dcloud_weex_postMessage','UniAppJSBridge','cordova','_cordovaNative','flutter_inappwebview','flutter_webview','flutter_adeeinappwebview','Android','JSBridge','JsBridge','callHander','callHandler','getAppUser','isNeedToken','webkit'];"
                    + "function scan251(tag){try{"
                    + " var present=[];"
                    + " for(var i=0;i<known.length;i++){try{var v=window[known[i]];if(typeof v!=='undefined')present.push(known[i]+':'+typeof v);}catch(e){}}"
                    + " var hits=[];try{var names=Object.getOwnPropertyNames(window);"
                    + "  for(var j=0;j<names.length&&hits.length<40;j++){var nm=names[j];"
                    + "   if(/bridge|postmessage|callhandler|callhander|flutter|dsbridge|wvjb|uniapp|uni-app|cordova|dcloud|html5plus/i.test(nm))hits.push(clean(nm));}"
                    + "  hits.sort(function(a,b){function p(x){return /dsbridge|wvjb|bridge/i.test(x)?0:/flutter|cordova/i.test(x)?1:2;}return p(a)-p(b);});hits=hits.slice(0,8);}catch(e){}"
                    + " var mh='na';try{mh=(window.webkit&&window.webkit.messageHandlers)?Object.keys(window.webkit.messageHandlers).slice(0,12).map(clean).join(','):'none';}catch(e){mh='err';}"
                    + " console.log('Patch251Globals '+tag+' t='+now()+' known=['+present.join(',')+'] msgHandlers=['+mh+'] hits=['+hits.join(',')+']');"
                    + "}catch(e){try{console.log('Patch251Globals '+tag+' err='+(e&&e.name?clean(e.name):'err'));}catch(x){}}}"
                    + "window.__cl251scan=scan251;"
                    + "window.__cl251arm=function(){try{if(window.__cl251timers)return;window.__cl251timers=1;"
                    + "try{setTimeout(function(){scan251('plus2s');},2000);}catch(e){}"
                    + "try{setTimeout(function(){scan251('plus5s');},5000);}catch(e){}"
                    + "try{setTimeout(function(){scan251('plus10s');},10000);}catch(e){}"
                    + "var evs=['flutterInAppWebViewPlatformReady','UniAppJSBridgeReady','WebViewJavascriptBridgeReady','deviceready'];"
                    + "for(var k=0;k<evs.length;k++){(function(ev){try{window.addEventListener(ev,function(){console.log('Patch251Globals ready:'+ev+' t='+now());scan251('ready:'+ev);});}catch(e){}})(evs[k]);}"
                    + "}catch(e){}};"
                    + "scan251('t0-" + stage251 + "');window.__cl251arm();"
                    + "return 'armed251';}catch(e){return 'err251';}})()",
                    null);
        } catch (Throwable ignored251) {
        }
    }

    private static final java.util.concurrent.atomic
            .AtomicInteger sOverride251 =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic
            .AtomicInteger sOverridePrio251 =
            new java.util.concurrent.atomic.AtomicInteger();

    // shouldOverrideUrlLoading scheme census: scheme and
    // length only (query may carry a token). Bridge
    // schemes (wvjbscheme/dsbridge/gap) prove a URL-
    // scheme bridge is firing.
    private static void override251(String url251) {
        try {
            String scheme251 = WebViewUserAgentHook
                    .scheme251(url251);
            int len251 = url251 == null ? -1
                    : url251.length();
            String low251 = scheme251.toLowerCase(
                    java.util.Locale.ROOT);
            boolean bridge251 = low251.contains("wvjb")
                    || low251.contains("dsbridge")
                    || low251.equals("gap")
                    || low251.contains("bridge");
            // Bridge schemes must not be crowded out by
            // ordinary link-click overrides.
            if (bridge251) {
                if (sOverridePrio251.incrementAndGet()
                        > 40) {
                    return;
                }
            } else if (sOverride251.incrementAndGet()
                    > 60) {
                return;
            }
            HookAudit.recordPine("Patch251.Override",
                    "BY_DESIGN", "scheme=" + scheme251
                    + " urlLen=" + len251
                    + " bridgeScheme="
                    + (bridge251 ? 1 : 0));
        } catch (Throwable ignored251) {
        }
    }

    private static void inject247(WebView view247) {
        try {
            if (view247 == null) return;
            view247.evaluateJavascript(
                    "(function(){try{"
                    + "var again247=window.__cl247;window.__cl247=1;"
                    + "var S=window.__cl247s||(window.__cl247s={t0:(window.performance?performance.now():0),seq:0,calls:0,nonces:[],caps:{},btok:null,bdev:null,firstXhr:0});"
                    + "function now(){try{return Math.round(performance.now()-S.t0);}catch(e){return -1;}}"
                    + "function cap(k,n){S.caps[k]=(S.caps[k]||0)+1;return S.caps[k]<=n;}"
                    + "function api(u){try{return new URL(u,location.href).hostname==='api.matchu.app';}catch(e){return false;}}"
                    + "function pth(u){try{var p=new URL(u,location.href).pathname;return p.length>60?p.substring(0,60):p;}catch(e){return '?';}}"
                    + "function clean(s){try{return String(s).replace(/[^\\x20-\\x7e]/g,'?').replace(/[0-9a-fA-F]{16,}/g,'<hex>').substring(0,60);}catch(e){return '?';}}"
                    + "function tlog(ev){if(cap('time',30))console.log('Patch247Time seq='+(++S.seq)+' t='+now()+' ev='+ev);}"
                    + "if(!again247){tlog('inject ready='+(document?document.readyState:'?'));"
                    + " try{if(document&&document.readyState==='loading')document.addEventListener('DOMContentLoaded',function(){tlog('domcontentloaded');});else tlog('dom-already');}catch(e){}"
                    + " try{window.addEventListener('load',function(){tlog('window-load');});}catch(e){}}"
                    + "function desc(o,d){try{"
                    + " if(o===null)return 'null';var t=typeof o;"
                    + " if(t==='string')return 'str:'+o.length;"
                    + " if(t!=='object')return t;"
                    + " if(Array.isArray(o))return 'arr:'+o.length;"
                    + " var ks=Object.keys(o).slice(0,20),out=[];"
                    + " for(var i=0;i<ks.length;i++){var k=ks[i],v;"
                    + "  try{v=o[k];}catch(e){out.push(k+'(err)');continue;}"
                    + "  if(typeof v==='string')out.push(k+'(str:'+v.length+')');"
                    + "  else if(Array.isArray(v))out.push(k+'(arr:'+v.length+')');"
                    + "  else if(v&&typeof v==='object'&&d<1)out.push(k+'{'+desc(v,d+1)+'}');"
                    + "  else out.push(k+'('+typeof v+')');}"
                    + " return out.join(',');"
                    + "}catch(e){return 'err';}}"
                    + "function pick(o,re,d){try{"
                    + " if(!o||typeof o!=='object')return null;"
                    + " var ks=Object.keys(o);"
                    + " for(var i=0;i<ks.length;i++){if(re.test(ks[i])&&typeof o[ks[i]]==='string'&&o[ks[i]].length>0)return o[ks[i]];}"
                    + " if(d<1)for(var j=0;j<ks.length;j++){var v=o[ks[j]];if(v&&typeof v==='object'){var r=pick(v,re,d+1);if(r)return r;}}"
                    + "}catch(e){}return null;}"
                    + "function remember(o){try{"
                    + " var t=pick(o,/token|auth|session/i,0);if(t)S.btok=t;"
                    + " var dv=pick(o,/device|uid|uuid|android.?id/i,0);if(dv)S.bdev=dv;"
                    + "}catch(e){}}"
                    + "function logBridge(tag,r,t0){try{"
                    + " S.calls++;"
                    + " function done(v){try{"
                    + "  var extra='';"
                    + "  if(typeof v==='string'){try{var j=JSON.parse(v);extra=' json=ok '+desc(j,0);remember(j);}catch(e){extra=' json=err:'+(e&&e.name?e.name:'err');}}"
                    + "  else remember(v);"
                    + "  if(cap('bridge',30))console.log('Patch247Bridge '+tag+' call='+S.calls+' t='+t0+' dur='+(now()-t0)+' typeof='+(v===null?'null':typeof v)+' '+desc(v,0)+extra);"
                    + " }catch(e){}}"
                    + " if(r&&typeof r.then==='function'){r.then(done,function(e){if(cap('bridge',30))console.log('Patch247Bridge '+tag+' call='+S.calls+' rejected '+(e&&e.name?e.name:'err'));});}"
                    + " else done(r);"
                    + "}catch(e){}}"
                    + "try{"
                    + " var names=[];try{names=Object.getOwnPropertyNames(window);}catch(e){}"
                    + " var wrapped=0;"
                    + " for(var ni=0;ni<names.length&&wrapped<8;ni++){"
                    + "  var nm=names[ni],obj=null;"
                    + "  try{obj=window[nm];}catch(e){continue;}"
                    + "  if(!obj||(typeof obj!=='object'&&typeof obj!=='function'))continue;"
                    + "  var meths=['callHandler','callHander','getAppUser'];"
                    + "  for(var mi=0;mi<meths.length;mi++){"
                    + "   var mn=meths[mi],fn=null;"
                    + "   try{fn=obj[mn];}catch(e){continue;}"
                    + "   if(typeof fn!=='function'||fn.__cl247)continue;"
                    + "   (function(o,m,orig,owner){"
                    + "    var w=function(){"
                    + "     var t0=now();"
                    + "     var a0=arguments.length?String(arguments[0]):'';"
                    + "     var isGU=(m==='getAppUser'||a0==='getAppUser');"
                    + "     if(isGU)tlog('bridge-call '+owner+'.'+m);"
                    + "     var r=orig.apply(this,arguments);"
                    + "     try{if(isGU){logBridge(owner+'.'+m,r,t0);tlog('bridge-return');}}catch(e){}"
                    + "     return r;};"
                    + "    w.__cl247=1;"
                    + "    try{o[m]=w;wrapped++;}catch(e){}"
                    + "   })(obj,mn,fn,nm);"
                    + "  }"
                    + " }"
                    + " if(cap('bridge',30))console.log('Patch247Bridge scan t='+now()+' wrapped='+wrapped+' calls='+S.calls);"
                    + "}catch(e){}"
                    + "function hdrPairs(h){var out=[];"
                    + " try{"
                    + "  if(!h)return out;"
                    + "  if(typeof h.forEach==='function'&&typeof h.get==='function'){h.forEach(function(v,k){out.push([String(k),String(v)]);});}"
                    + "  else if(Array.isArray(h)){for(var i=0;i<h.length;i++){if(h[i])out.push([String(h[i][0]),String(h[i][1])]);}}"
                    + "  else{for(var k in h){out.push([String(k),String(h[k])]);}}"
                    + " }catch(e){}"
                    + " return out;}"
                    + "function special(pairs){var out=[];"
                    + " var res=[['auth',/auth|token|bearer|session/i],['device',/device|uid|uuid|android/i],['sign',/sign/i],['ts',/time|timestamp/i],['nonce',/nonce|random/i],['app',/app|version|channel|platform/i]];"
                    + " for(var i=0;i<pairs.length;i++){for(var j=0;j<res.length;j++){if(res[j][1].test(pairs[i][0])){out.push(pairs[i][0]+'(len'+pairs[i][1].length+')');break;}}}"
                    + " return out;}"
                    + "function findHdr(pairs,re){for(var i=0;i<pairs.length;i++){if(re.test(pairs[i][0]))return pairs[i][1];}return null;}"
                    + "function storageTok(){try{"
                    + " var stores=[window.localStorage,window.sessionStorage];"
                    + " for(var s=0;s<stores.length;s++){var st=stores[s];if(!st)continue;"
                    + "  for(var i=0;i<st.length&&i<40;i++){var k=st.key(i);if(!k)continue;var v=st.getItem(k);if(!v)continue;"
                    + "   try{var j=JSON.parse(v);var t=pick(j,/token|auth|session/i,0);if(t)return t;}catch(e){}"
                    + "   if(/token|auth|session/i.test(k)&&v.length>10)return v;}}"
                    + "}catch(e){}return null;}"
                    + "function equalLog(tag,headerTok){try{"
                    + " if(!cap('equal',30))return;"
                    + " var st=storageTok();"
                    + " console.log('Patch247Equal '+tag+' bridgeLen='+(S.btok?S.btok.length:0)+' storageLen='+(st?st.length:0)+' headerLen='+(headerTok?headerTok.length:0)"
                    + "  +' bridgeEqStorage='+(S.btok&&st?(S.btok===st?1:0):-1)+' bridgeEqHeader='+(S.btok&&headerTok?(S.btok===headerTok?1:0):-1)"
                    + "  +' storageEqHeader='+(st&&headerTok?(st===headerTok?1:0):-1)+' bridgeDevLen='+(S.bdev?S.bdev.length:0));"
                    + "}catch(e){}}"
                    + "function reqLog(m,u,pairs,cred,body){try{"
                    + " if(!cap('req',60))return;"
                    + " var names=pairs.map(function(p){return p[0].toLowerCase();}).sort();"
                    + " var ts=findHdr(pairs,/time|timestamp/i),tsd='na';"
                    + " if(ts){var n=Number(ts);if(!isNaN(n)&&n>0){if(n<1e12)n=n*1000;tsd=Math.round(Date.now()-n);}}"
                    + " var nonce=findHdr(pairs,/nonce|random/i),reuse='na';"
                    + " if(nonce){reuse=(S.nonces.indexOf(nonce)>=0)?1:0;if(S.nonces.length<40)S.nonces.push(nonce);}"
                    + " var bl='na',bt='na';"
                    + " try{if(body!=null){bt=(typeof body);bl=(typeof body==='string'?body.length:(body.length!==undefined?body.length:'?'));}}catch(e){}"
                    + " if(!S.firstXhr){S.firstXhr=1;tlog('first-xhr');}"
                    + " console.log('Patch247Req '+m+' '+pth(u)+' t='+now()+' hdrNames='+(names.length?names.join(','):'none')"
                    + "  +' special='+((special(pairs).join(','))||'none')+' cred='+cred+' tsDelta='+tsd+' nonceLen='+(nonce?nonce.length:0)+' nonceReuse='+reuse+' body='+bt+':'+bl);"
                    + " var ah=findHdr(pairs,/auth|token|bearer/i);if(ah)ah=ah.replace(/^Bearer\\s+/i,'');equalLog(pth(u),ah);"
                    + "}catch(e){}}"
                    + "function target(u){var p=pth(u);return /exchange_convert|withdraw\\/record|mine\\/income|user\\/info/.test(p);}"
                    + "function respLog(u,st,txt,rh){try{"
                    + " if(!cap('resp',60))return;"
                    + " var code='?',msg='',shape='?';"
                    + " try{"
                    + "  var j=JSON.parse(txt);"
                    + "  if(j&&typeof j==='object'){"
                    + "   if(j.code!==undefined)code=clean(j.code);"
                    + "   else if(j.status!==undefined)code=clean(j.status);"
                    + "   if(j.msg!==undefined)msg=clean(j.msg);"
                    + "   else if(j.message!==undefined)msg=clean(j.message);"
                    + "   var d=j.data;"
                    + "   shape=(d===null?'null':Array.isArray(d)?'arr:'+d.length:typeof d==='object'?'obj:'+Object.keys(d).length:typeof d);"
                    + "  }else shape=typeof j;"
                    + " }catch(e){shape='nonjson:'+(txt?txt.length:0);}"
                    + " var extra='';"
                    + " try{if(rh){"
                    + "  var ct=rh('content-type'),dt=rh('date'),sc=rh('set-cookie'),ao=rh('access-control-allow-origin'),ac=rh('access-control-allow-credentials'),rid=rh('x-request-id')||rh('request-id');"
                    + "  var dd='na';if(dt){var dn=Date.parse(dt);if(!isNaN(dn))dd=Math.round(Date.now()-dn);}"
                    + "  var scn='none';if(sc){scn=sc.split(';')[0].split('=')[0]+'[samesite='+( /samesite/i.test(sc)?1:0)+' secure='+( /secure/i.test(sc)?1:0)+' httponly='+( /httponly/i.test(sc)?1:0)+' partitioned='+( /partitioned/i.test(sc)?1:0)+' domain='+( /domain=/i.test(sc)?1:0)+' path='+( /path=/i.test(sc)?1:0)+']';}"
                    + "  extra=' ct='+clean(ct||'none')+' dateDelta='+dd+' setCookie='+scn+' corsOrigin='+(ao?1:0)+' corsCred='+(ac?1:0)+' reqIdLen='+(rid?rid.length:0);"
                    + " }}catch(e){}"
                    + " console.log('Patch247Resp '+pth(u)+' http='+st+' code='+code+' msg='+msg+' data='+shape+extra);"
                    + "}catch(e){}}"
                    + "var of=again247?null:window.fetch;"
                    + "if(of){window.fetch=function(input,init){"
                    + " var u=(input&&input.url)?input.url:input;"
                    + " var m=(init&&init.method)||(input&&input.method)||'GET';"
                    + " try{"
                    + "  if(api(u)){"
                    + "   var pairs=hdrPairs(init&&init.headers);"
                    + "   if(!pairs.length&&input&&input.headers)pairs=hdrPairs(input.headers);"
                    + "   var cred=(init&&init.credentials)||(input&&input.credentials)||'default';"
                    + "   reqLog(m,u,pairs,cred,init?init.body:null);"
                    + "  }"
                    + " }catch(e){}"
                    + " var pr=of.apply(this,arguments);"
                    + " try{"
                    + "  if(api(u)&&target(u)&&pr&&pr.then){"
                    + "   pr.then(function(r){"
                    + "    try{var c=r.clone();c.text().then(function(t){respLog(u,r.status,t,function(n){try{return r.headers.get(n);}catch(e){return null;}});},function(){});}catch(e){}"
                    + "   },function(){});"
                    + "  }"
                    + " }catch(e){}"
                    + " return pr;};}"
                    + "var X=again247?null:window.XMLHttpRequest;"
                    + "if(X&&X.prototype){"
                    + " var oo=X.prototype.open,os=X.prototype.send,oh=X.prototype.setRequestHeader;"
                    + " X.prototype.open=function(m,u){"
                    + "  try{this.__cl247m=m;this.__cl247u=u;this.__cl247h=[];}catch(e){}"
                    + "  return oo.apply(this,arguments);};"
                    + " if(oh){X.prototype.setRequestHeader=function(n,v){"
                    + "  try{if(!this.__cl247h)this.__cl247h=[];this.__cl247h.push([String(n),String(v)]);}catch(e){}"
                    + "  return oh.apply(this,arguments);};}"
                    + " X.prototype.send=function(body){"
                    + "  var x=this;"
                    + "  try{"
                    + "   if(api(x.__cl247u)){"
                    + "    reqLog(x.__cl247m||'?',x.__cl247u,x.__cl247h||[],'withCred='+(x.withCredentials?1:0),body);"
                    + "    if(target(x.__cl247u)){"
                    + "     x.addEventListener('loadend',function(){"
                    + "      try{respLog(x.__cl247u,x.status,x.responseText||'',function(n){try{return x.getResponseHeader(n);}catch(e){return null;}});}catch(e){}"
                    + "     });"
                    + "    }"
                    + "   }"
                    + "  }catch(e){}"
                    + "  return os.apply(this,arguments);};}"
                    + "function storeProbe(tag){try{"
                    + " if(!cap('store',20))return;"
                    + " function dump(st,label){var out=[];"
                    + "  try{for(var i=0;i<st.length&&i<40;i++){var k=st.key(i);if(!k)continue;var v=st.getItem(k)||'';"
                    + "   var po='-';try{JSON.parse(v);po='ok';}catch(e){po='no';}"
                    + "   out.push(k+'(len'+v.length+',json:'+po+')');}}catch(e){return label+'=err';}"
                    + "  return label+'='+(out.length?out.join(','):'none');}"
                    + " console.log('Patch247Store '+tag+' t='+now()+' '+dump(window.localStorage,'ls')+' '+dump(window.sessionStorage,'ss'));"
                    + " equalLog(tag,null);"
                    + " try{"
                    + "  var ck=[];var raw=document.cookie||'';"
                    + "  if(raw){var parts=raw.split(';');for(var i=0;i<parts.length;i++){var nm=parts[i].split('=')[0].trim();if(nm)ck.push(nm);}}"
                    + "  console.log('Patch247Cookie '+tag+' docNames='+(ck.length?ck.join(','):'none'));"
                    + " }catch(e){}"
                    + " try{"
                    + "  if(window.indexedDB&&indexedDB.databases){indexedDB.databases().then(function(ds){"
                    + "   var out=ds.map(function(d){return (d.name||'?')+':v'+(d.version||0);});"
                    + "   console.log('Patch247Store idbDbs='+(out.length?out.join(','):'none'));"
                    + "  },function(e){console.log('Patch247Store idbDbs=err:'+(e&&e.name?e.name:'err'));});}"
                    + "  else console.log('Patch247Store idbDbs=unsupported');"
                    + " }catch(e){console.log('Patch247Store idbDbs=err');}"
                    + " try{"
                    + "  var lf=window.localforage;"
                    + "  if(lf&&lf.driver){console.log('Patch247Store localForage driver='+clean(lf.driver()));"
                    + "   if(lf.ready){lf.ready().then(function(){console.log('Patch247Store localForage ready=ok driver='+clean(lf.driver()));},"
                    + "    function(e){console.log('Patch247Store localForage ready=err:'+(e&&e.name?e.name:'err'));});}}"
                    + "  else console.log('Patch247Store localForage=absent');"
                    + " }catch(e){console.log('Patch247Store localForage=err');}"
                    + "}catch(e){}}"
                    + "function lsProbe(tag){storeProbe(tag);}"
                    + "storeProbe(again247?'again':'inject');"
                    + "try{setTimeout(function(){storeProbe('plus5s');},5000);}catch(e){}"
                    + "try{setTimeout(function(){storeProbe('plus20s');},20000);}catch(e){}"
                    + "try{"
                    + " if(cap('env',6)){"
                    + "  var tz='?';try{tz=Intl.DateTimeFormat().resolvedOptions().timeZone||'?';}catch(e){}"
                    + "  var swc=0;try{swc=(navigator.serviceWorker&&navigator.serviceWorker.controller)?1:0;}catch(e){}"
                    + "  console.log('Patch247Env t='+now()+' origin='+clean(location.origin)+' top='+(window.top===window?1:0)"
                    + "   +' iframes='+(document?document.getElementsByTagName('iframe').length:-1)+' vis='+(document?document.visibilityState:'?')"
                    + "   +' lang='+clean(navigator.language||'?')+' langs='+clean((navigator.languages||[]).join('/'))"
                    + "   +' tz='+clean(tz)+' tzOff='+(new Date().getTimezoneOffset())"
                    + "   +' screen='+(window.screen?screen.width+'x'+screen.height:'?')+' dpr='+(window.devicePixelRatio||'?')"
                    + "   +' cookieEnabled='+(navigator.cookieEnabled?1:0)+' online='+(navigator.onLine?1:0)+' swController='+swc);"
                    + "  console.log('Patch247Env ua='+String(navigator.userAgent||'?').replace(/[^\\x20-\\x7e]/g,'?').substring(0,200));"
                    + "  try{"
                    + "   if(navigator.serviceWorker&&navigator.serviceWorker.getRegistration){"
                    + "    navigator.serviceWorker.getRegistration().then(function(r){"
                    + "     if(!r){console.log('Patch247Env swReg=none');return;}"
                    + "     console.log('Patch247Env swReg scope='+clean(r.scope)+' active='+(r.active?1:0)+' waiting='+(r.waiting?1:0)+' installing='+(r.installing?1:0));"
                    + "    },function(){console.log('Patch247Env swReg=err');});"
                    + "   }"
                    + "   if(window.caches&&caches.keys){caches.keys().then(function(ks){"
                    + "    console.log('Patch247Env cacheNames='+(ks.length?ks.map(clean).join(','):'none'));"
                    + "   },function(){});}"
                    + "  }catch(e){}"
                    + " }"
                    + "}catch(e){}"
                    + "return 'armed';}catch(e){return 'err';}})()",
                    null);
        } catch (Throwable ignored247) {
        }
    }

    private static volatile String sToken245 = null;
    private static volatile long sTokenFirstMs245 = 0L;

    private static void tokenAge245(String stage245) {
        try {
            android.webkit.CookieManager cm245 =
                    android.webkit.CookieManager.getInstance();
            String cookies245 = cm245.getCookie(
                    "https://api.matchu.app");
            String token245 = null;
            if (cookies245 != null) {
                for (String part245 : cookies245.split(";")) {
                    String t245 = part245.trim();
                    if (t245.startsWith("token=")) {
                        token245 = t245.substring(6);
                        break;
                    }
                }
            }
            long now245 = System.currentTimeMillis();
            if (token245 == null || token245.isEmpty()) {
                HookAudit.recordPine("Patch245.TokenAge",
                        "BY_DESIGN", "stage=" + stage245
                                + " present=0");
                return;
            }
            boolean changed245 = sToken245 != null
                    && !sToken245.equals(token245);
            if (sToken245 == null || changed245) {
                sToken245 = token245;
                sTokenFirstMs245 = now245;
            }
            HookAudit.recordPine("Patch245.TokenAge",
                    "BY_DESIGN", "stage=" + stage245
                            + " present=1 len="
                            + token245.length()
                            + " ageMs=" + (now245
                                    - sTokenFirstMs245)
                            + " changed="
                            + (changed245 ? 1 : 0));
        } catch (Throwable ignored245) {
        }
    }

    // Patch244 amend: read-only visible-text probe. The
    // "network error try again" string never reached any
    // log channel in __25; this asks the page itself.
    // Keyword + short snippet only, redacted in Java
    // (redact243) before HookAudit, capped. No DOM
    // mutation, no behaviour change; innerText forces a
    // layout read at +2s/+5s/+20s and on error-report.
    private static void evalVisibleError244(
            WebView view244, String marker244) {
        try {
            if (view244 == null) return;
            view244.evaluateJavascript(
                    "(function(){try{var t=(document.body"
                    + "?document.body.innerText:'')||'';"
                    + "var low=t.toLowerCase();"
                    + "var ks=['network error','try again',"
                    + "'login expired','session expired',"
                    + "'offline','failed','error'];"
                    + "for(var i=0;i<ks.length;i++){"
                    + "var p=low.indexOf(ks[i]);"
                    + "if(p>=0){return ks[i]+' @'+p+' len='"
                    + "+t.length+' ctx='+t.substring("
                    + "Math.max(0,p-20),p+60)"
                    + ".replace(/\\s+/g,' ');}}"
                    + "return 'none len='+t.length;}"
                    + "catch(e){return 'err';}})()",
                    value244 -> {
                        try {
                            String v244 = String.valueOf(
                                    value244);
                            // evaluateJavascript returns a
                            // JSON-quoted string; strip the
                            // outer quotes for readability.
                            if (v244.length() > 1
                                    && v244.startsWith("\"")
                                    && v244.endsWith("\"")) {
                                v244 = v244.substring(1,
                                        v244.length() - 1);
                            }
                            HookAudit.recordPine(marker244,
                                    "BY_DESIGN",
                                    WebChromeClientWrapper
                                            .redact243(v244));
                        } catch (Throwable ignored244) {
                        }
                    });
        } catch (Throwable ignored244) {
        }
    }

    private static String safePath243(String path243) {
        if (path243 == null) return "";
        StringBuilder out243 = new StringBuilder();
        for (String seg243 : path243.split("/")) {
            if (seg243.isEmpty()) continue;
            boolean numeric243 = true;
            for (int i243 = 0; i243 < seg243.length();
                    i243++) {
                if (!Character.isDigit(seg243.charAt(i243))) {
                    numeric243 = false;
                    break;
                }
            }
            out243.append('/');
            out243.append(seg243.length() > 24 || numeric243
                    ? "<id>" : seg243);
            if (out243.length() > 80) break;
        }
        String r243 = out243.toString();
        return r243.length() > 80
                ? r243.substring(0, 80) : r243;
    }

    private static void countIntercept243(Uri uri243,
                                          String method243,
                                          boolean main243) {
        try {
            if (uri243 == null) return;
            String host243 = uri243.getHost();
            if (host243 == null) return;
            sInterceptTotal243.incrementAndGet();
            boolean detailed243 =
                    "api.matchu.app".equals(host243)
                    || "web.matchu.app".equals(host243);
            String key243 = detailed243
                    ? host243 + safePath243(uri243.getPath())
                            + " " + (method243 == null
                                    ? "?" : method243)
                            + (main243 ? " main" : "")
                    : host243;
            java.util.concurrent.atomic.AtomicInteger c243 =
                    sIntercept243.get(key243);
            if (c243 == null) {
                if (sIntercept243.size() >= 200) {
                    key243 = "overflow";
                    c243 = sIntercept243.get(key243);
                }
                if (c243 == null) {
                    c243 = new java.util.concurrent.atomic
                            .AtomicInteger();
                    java.util.concurrent.atomic.AtomicInteger
                            prev243 = sIntercept243
                                    .putIfAbsent(key243, c243);
                    if (prev243 != null) c243 = prev243;
                }
            }
            int n243 = c243.incrementAndGet();
            if (n243 == 1 && detailed243
                    && sIntercept243.size() <= 100) {
                long t243 = sPageStartMs243 == 0L ? -1L
                        : System.currentTimeMillis()
                                - sPageStartMs243;
                HookAudit.recordPine(
                        "Patch243.InterceptFirst", "BY_DESIGN",
                        key243 + " t=+" + t243 + "ms");
            }
        } catch (Throwable ignored243) {
        }
    }

    private static String interceptSummary243() {
        int api243 = 0, web243 = 0, other243 = 0;
        StringBuilder paths243 = new StringBuilder();
        for (java.util.Map.Entry<String,
                java.util.concurrent.atomic.AtomicInteger>
                e243 : sIntercept243.entrySet()) {
            String k243 = e243.getKey();
            int v243 = e243.getValue().get();
            if (k243.startsWith("api.matchu.app")) {
                api243 += v243;
                if (paths243.length() < 80) {
                    if (paths243.length() > 0) {
                        paths243.append(',');
                    }
                    paths243.append(k243).append(':')
                            .append(v243);
                }
            } else if (k243.startsWith("web.matchu.app")) {
                web243 += v243;
            } else {
                other243 += v243;
            }
        }
        String out243 = "api=" + api243 + " web=" + web243
                + " other=" + other243 + " total="
                + sInterceptTotal243.get() + " paths="
                + paths243;
        return out243.length() > 160
                ? out243.substring(0, 160) : out243;
    }

    // Patch243: clone-visible network snapshot. DNS list is
    // never logged raw (count + public-set only: a real DNS
    // would be a network-identity leak), proxy host never
    // logged (present/absent only). Reading through
    // ConnectivityManager triggers the existing hooks, which
    // is the point: this is what the clone sees.
    private static String netState243() {
        try {
            android.content.Context ctx243 =
                    BlackBoxCore.getContext();
            if (ctx243 == null) return "no-context";
            android.net.ConnectivityManager cm243 =
                    (android.net.ConnectivityManager) ctx243
                            .getSystemService(
                                    android.content.Context
                                            .CONNECTIVITY_SERVICE);
            if (cm243 == null) return "no-cm";
            long t0_243 = System.currentTimeMillis();
            android.net.Network net243 =
                    cm243.getActiveNetwork();
            android.net.NetworkCapabilities caps243 =
                    net243 == null ? null
                            : cm243.getNetworkCapabilities(
                                    net243);
            android.net.LinkProperties lp243 = net243 == null
                    ? null : cm243.getLinkProperties(net243);
            StringBuilder out243 = new StringBuilder();
            out243.append("net=").append(net243 == null
                    ? "none" : "active");
            if (caps243 != null) {
                out243.append(" internet=").append(caps243
                        .hasCapability(android.net
                                .NetworkCapabilities
                                .NET_CAPABILITY_INTERNET)
                        ? 1 : 0);
                if (android.os.Build.VERSION.SDK_INT >= 23) {
                    out243.append(" validated=").append(
                            caps243.hasCapability(android.net
                                    .NetworkCapabilities
                                    .NET_CAPABILITY_VALIDATED)
                                    ? 1 : 0);
                }
                out243.append(" wifi=").append(caps243
                        .hasTransport(android.net
                                .NetworkCapabilities
                                .TRANSPORT_WIFI) ? 1 : 0);
                out243.append(" cell=").append(caps243
                        .hasTransport(android.net
                                .NetworkCapabilities
                                .TRANSPORT_CELLULAR) ? 1 : 0);
                out243.append(" vpn=").append(caps243
                        .hasTransport(android.net
                                .NetworkCapabilities
                                .TRANSPORT_VPN) ? 1 : 0);
            }
            if (lp243 != null) {
                java.util.List<java.net.InetAddress> dns243 =
                        lp243.getDnsServers();
                int dnsN243 = dns243 == null ? 0
                        : dns243.size();
                boolean public243 = dnsN243 > 0;
                // Patch244 amend#2: DNS server family counts
                // only (never the raw server IPs: a real DNS
                // would be a network-identity leak; public-set
                // boolean above already says whether the clone
                // sees the faked 8.8.8.8/1.1.1.1 list).
                int dnsV4_244 = 0, dnsV6_244 = 0;
                if (dns243 != null) {
                    for (java.net.InetAddress a243 : dns243) {
                        String h243 = a243.getHostAddress();
                        if (a243 instanceof java.net.Inet4Address) {
                            dnsV4_244++;
                        } else if (a243 instanceof
                                java.net.Inet6Address) {
                            dnsV6_244++;
                        }
                        if (!"8.8.8.8".equals(h243)
                                && !"1.1.1.1".equals(h243)
                                && !"8.8.4.4".equals(h243)
                                && !"1.0.0.1".equals(h243)) {
                            public243 = false;
                        }
                    }
                }
                out243.append(" dnsCount=").append(dnsN243)
                        .append(" dnsV4=").append(dnsV4_244)
                        .append(" dnsV6=").append(dnsV6_244)
                        .append(" dnsPublic=")
                        .append(public243 ? 1 : 0)
                        .append(" httpProxy=")
                        .append(lp243.getHttpProxy() == null
                                ? "null" : "present")
                        .append(" iface=")
                        .append(lp243.getInterfaceName());
                if (android.os.Build.VERSION.SDK_INT >= 28) {
                    out243.append(" privDns=").append(
                            lp243.isPrivateDnsActive()
                                    ? 1 : 0);
                }
            }
            out243.append(" elapsedMs=").append(
                    System.currentTimeMillis() - t0_243);
            String r243 = out243.toString();
            return r243.length() > 160
                    ? r243.substring(0, 160) : r243;
        } catch (Throwable t243) {
            return "error:"
                    + t243.getClass().getSimpleName();
        }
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
        // Patch243: LiveTrace is tracing-gated; HookAudit
        // always reaches the export. Count included so
        // repeat deaths (log __24: x12) stay visible.
        try {
            HookAudit.recordPine("Patch243.RenderGone",
                    "BY_DESIGN", "crashed=" + crashed
                            + " count="
                            + sRenderGone243.incrementAndGet());
        } catch (Throwable ignored243) {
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
        override251(url);
        // Fail-closed UA guard: internal link navigation does
        // not pass through loadUrl, so re-verify here too.
        WebViewUserAgentHook.ensureFakeUserAgentOrBlock(
                view, "shouldOverrideUrlLoading");
        return mOriginal.shouldOverrideUrlLoading(view, url);
    }

    @Override
    public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
        try {
            override251(request == null
                    || request.getUrl() == null ? null
                    : request.getUrl().toString());
        } catch (Throwable ignored251) {
        }
        WebViewUserAgentHook.ensureFakeUserAgentOrBlock(
                view, "shouldOverrideUrlLoading");
        return mOriginal.shouldOverrideUrlLoading(view, request);
    }

    @Override
    public void onPageStarted(WebView view, String url, Bitmap favicon) {
        sPageStartMs243 = System.currentTimeMillis();
        WebViewUserAgentHook.seq251("pageStarted",
                "host=" + hostAndPath(url));
        WebViewUserAgentHook.route252(view, url,
                "pageStarted");
        WebViewUserAgentHook.settings252(view,
                "pageStarted");
        try {
            mOriginal.onPageStarted(view, url, favicon);
        } finally {
            inject251(view, "started");
            inject252(view);
        }
        // Patch245: arm ApiStatus as early as the client
        // API allows (see injectApiStatus245 timing note).
        injectApiStatus245(view);
        inject247(view);
        inject248(view);
        inject249(view);
    }

    @Override
    public void onPageFinished(WebView view, String url) {
        markWebViewUsed225();
        WebViewUserAgentHook.seq251("pageFinished",
                "host=" + hostAndPath(url));
        WebViewUserAgentHook.route252(view, url,
                "pageFinished");
        WebViewUserAgentHook.summary252("pageFinished");
        try {
            mOriginal.onPageFinished(view, url);
        } finally {
            inject251(view, "finished");
            inject252(view);
        }
        injectApiStatus245(view);
        inject247(view);
        inject248(view);
        inject249(view);
        native247(view);
        probe248(view, "finish");
        try {
            final WebView view248f = view;
            android.os.Handler handler249 =
                    new android.os.Handler(
                            android.os.Looper
                                    .getMainLooper());
            handler249.postDelayed(new Runnable() {
                @Override
                public void run() {
                    probe248(view248f, "late10");
                }
            }, 10000);
            // Patch249 hydration stages: store file
            // size/mtime movement after page finish.
            handler249.postDelayed(new Runnable() {
                @Override
                public void run() {
                    hydrationOnly249("plus2s");
                }
            }, 2000);
            handler249.postDelayed(new Runnable() {
                @Override
                public void run() {
                    hydrationOnly249("plus10s");
                }
            }, 10000);
            handler249.postDelayed(new Runnable() {
                @Override
                public void run() {
                    hydrationOnly249("plus25s");
                }
            }, 25000);
        } catch (Throwable ignored248) {
        }
        tokenAge245("pageFinished");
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
            // Patch244 amend: error UI appears sub-second
            // (log __25) and the user reloads fast, so
            // probe visible text at +2s as well as in the
            // +5s/+20s handlers below.
            handler240.postDelayed(() ->
                    evalVisibleError244(view,
                            "Patch244.VisibleError2"), 2000);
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
                    tokenAge245("plus5s");
                    // Patch243 summaries at +5s.
                    HookAudit.recordPine(
                            "Patch243.InterceptSummary5",
                            "BY_DESIGN",
                            interceptSummary243());
                    HookAudit.recordPine(
                            "Patch243.ConsoleSummary5",
                            "BY_DESIGN",
                            WebChromeClientWrapper
                                    .consoleSummary243());
                    HookAudit.recordPine(
                            "Patch243.NetState5", "BY_DESIGN",
                            netState243());
                    evalLocalStorage243(view,
                            "Patch243.LocalStorageKeys5");
                    evalVisibleError244(view,
                            "Patch244.VisibleError5");
                    // Patch244: settings snapshot (what Flutter
                    // actually set) + IndexedDB/localStorage
                    // live test via console capture. Log-only.
                    try {
                        android.webkit.WebSettings ws244 =
                                view.getSettings();
                        HookAudit.recordPine(
                                "Patch244.Settings", "BY_DESIGN",
                                "mixed=" + ws244
                                        .getMixedContentMode()
                                + " cache=" + ws244.getCacheMode()
                                + " blockNet=" + ws244
                                        .getBlockNetworkLoads()
                                + " dom=" + ws244
                                        .getDomStorageEnabled()
                                + " js=" + ws244
                                        .getJavaScriptEnabled()
                                + " safeBrowsing=" + (android.os
                                        .Build.VERSION.SDK_INT >= 26
                                        ? String.valueOf(ws244
                                                .getSafeBrowsingEnabled())
                                        : "n/a"));
                    } catch (Throwable ignored244) {
                    }
                    try {
                        view.evaluateJavascript(
                                "(function(){try{var r=indexedDB"
                                + ".open('__cl244',1);r.onsuccess="
                                + "function(){console.log("
                                + "'Patch244Idb ok');r.result"
                                + ".close();};r.onerror=function(){"
                                + "console.log('Patch244Idb err '+"
                                + "(r.error?r.error.name:'?'))};"
                                + "}catch(e){console.log("
                                + "'Patch244Idb throw '+e.name)}"
                                + "try{if(location.hostname==="
                                + "'web.matchu.app'){var prev246="
                                + "localStorage.getItem('__cl246');"
                                + "var age246=prev246?Math.round("
                                + "(Date.now()-parseInt(prev246,"
                                + "10))/1000):-1;console.log("
                                + "'Patch246Persist lsPrevSec='"
                                + "+(age246>=0?age246:'none'));"
                                + "if(!(age246>=0))localStorage"
                                + ".setItem('__cl246',String("
                                + "Date.now()));}"
                                + "console.log('Patch244Ls ok')}"
                                + "catch(e){console.log("
                                + "'Patch244Ls err '+e.name)}})()",
                                null);
                    } catch (Throwable ignored244) {
                    }
                } catch (Throwable ignored240) {
                }
            }, 5000);
            // Patch244: +20s summary too. Log __25 exported
            // ~32s after first load, so +35s never fired and
            // the timeout window had no summary at all.
            handler240.postDelayed(() -> {
                try {
                    HookAudit.recordPine(
                            "Patch244.InterceptSummary20",
                            "BY_DESIGN",
                            interceptSummary243());
                    HookAudit.recordPine(
                            "Patch244.ConsoleSummary20",
                            "BY_DESIGN",
                            WebChromeClientWrapper
                                    .consoleSummary243());
                    evalVisibleError244(view,
                            "Patch244.VisibleError20");
                    HookAudit.recordPine(
                            "Patch244.Build", "BY_DESIGN",
                            "stage=summary20 mss-clamp "
                                    + "intercept-return armed"
                                    + " visible-error"
                                    + " app-error-report");
                    HookAudit.recordPine(
                            "Patch245.Build", "BY_DESIGN",
                            "stage=summary20 api-status"
                                    + " token-age quota armed");
                    HookAudit.recordPine(
                            "Patch246.Build", "BY_DESIGN",
                            "stage=summary20 quota-path"
                                    + " webstorage-dir"
                                    + " intercept-timing"
                                    + " persist armed");
                    HookAudit.recordPine(
                            "Patch247.Build", "BY_DESIGN",
                            "stage=summary20 bridge auth"
                                    + " resp-code ls-keys"
                                    + " quota-path armed");
                    HookAudit.recordPine(
                            "Patch248.Build", "BY_DESIGN",
                            "stage=summary20 late-rescan"
                                    + " store-inventory pm ids"
                                    + " keystore armed");
                    HookAudit.recordPine(
                            "Patch249.Build", "BY_DESIGN",
                            "stage=summary20 prefs-prio"
                                    + " gs-keys console-hook"
                                    + " flutter-call hydration"
                                    + " armed");
                    HookAudit.recordPine(
                            "Patch250.Build", "BY_DESIGN",
                            "stage=summary20 ua-merge"
                                    + " mode-marker armed");
                    HookAudit.recordPine(
                            "Patch251.Build", "BY_DESIGN",
                            "stage=summary20 seq eval"
                                    + " globals prompt"
                                    + " override gate"
                                    + " ua-shape armed");
                    HookAudit.recordPine(
                            "Patch252.Build", "BY_DESIGN",
                            "stage=summary20 pigeon"
                            + " channel plugin dart-err"
                            + " route settings"
                            + " store-stage armed");
                    WebViewUserAgentHook.summary252(
                            "summary20");
                } catch (Throwable ignored244) {
                }
            }, 20000);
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
                    // Patch243 summaries at +35s (past the
                    // app's 30000ms API timeout).
                    HookAudit.recordPine(
                            "Patch243.InterceptSummary35",
                            "BY_DESIGN",
                            interceptSummary243());
                    HookAudit.recordPine(
                            "Patch243.ConsoleSummary35",
                            "BY_DESIGN",
                            WebChromeClientWrapper
                                    .consoleSummary243());
                    HookAudit.recordPine(
                            "Patch243.NetState35", "BY_DESIGN",
                            netState243());
                    HookAudit.recordPine(
                            "Patch243.Build", "BY_DESIGN",
                            "stage=summary35 java layers armed");
                    evalLocalStorage243(view,
                            "Patch243.LocalStorageKeys35");
                } catch (Throwable ignored240) {
                }
            }, 35000);
        } catch (Throwable ignored223) {
        }
    }

    // Patch243: localStorage key names + value lengths at
    // +5s/+35s (SPA login may write after onPageFinished).
    // Values never read into the log. Absent marker can mean
    // destroyed WebView/dead renderer, not empty storage.
    private static void evalLocalStorage243(
            WebView view243, String marker243) {
        try {
            if (view243 == null) return;
            final String origin243 =
                    hostAndPath(view243.getUrl());
            view243.evaluateJavascript(
                    "(function(){try{var k=[];"
                    + "for(var i=0;i<localStorage.length"
                    + "&&k.length<20;i++)"
                    + "{var n=localStorage.key(i);"
                    + "k.push((n.length>32"
                    + "?'longkey':n)+':'+"
                    + "(localStorage.getItem(n)||'')"
                    + ".length);}return k.join(',');}"
                    + "catch(e){return 'err';}})()",
                    value243 -> {
                        try {
                            String v243 = String.valueOf(
                                    value243);
                            if (v243.length() > 110) {
                                v243 = v243.substring(0, 110);
                            }
                            HookAudit.recordPine(marker243,
                                    "BY_DESIGN",
                                    "origin=" + origin243
                                            + " keys=" + v243);
                        } catch (Throwable ignored243) {
                        }
                    });
        } catch (Throwable ignored243) {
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
        Uri uri244 = url == null ? null : Uri.parse(url);
        if (view != null) {
            sLastView244 = new java.lang.ref
                    .WeakReference<>(view);
        }
        countIntercept243(uri244, null, false);
        trackApi244(uri244, null);
        logInterceptEntry246(uri244, null);
        long start246 = System.nanoTime();
        try {
            WebResourceResponse resp244 =
                    mOriginal.shouldInterceptRequest(view, url);
            logInterceptReturn244(uri244, null, resp244);
            return resp244;
        } finally {
            logInterceptMs246(uri244, null, start246);
        }
    }

    @Override
    public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
        String method243 = null;
        if (request != null) {
            boolean main243 = false;
            try {
                method243 = request.getMethod();
            } catch (Throwable ignored243) {
            }
            try {
                main243 = request.isForMainFrame();
            } catch (Throwable ignored243) {
            }
            if (view != null) {
                sLastView244 = new java.lang.ref
                        .WeakReference<>(view);
            }
            countIntercept243(request.getUrl(), method243,
                    main243);
            trackApi244(request.getUrl(), method243);
            logInterceptEntry246(request.getUrl(),
                    method243);
        }
        long start246 = System.nanoTime();
        Uri uri246 = request == null ? null
                : request.getUrl();
        try {
            WebResourceResponse resp244 =
                    mOriginal.shouldInterceptRequest(view,
                            request);
            if (request != null) {
                logInterceptReturn244(request.getUrl(),
                        method243, resp244);
            }
            return resp244;
        } finally {
            logInterceptMs246(uri246, method243, start246);
        }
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
            if (sWebError243.incrementAndGet() <= 50) {
                HookAudit.recordPine("Patch243.WebError",
                        "ERROR", "code=" + errorCode
                                + " url="
                                + hostAndPath(failingUrl));
            }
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
            if (sWebError243.incrementAndGet() <= 50) {
                HookAudit.recordPine("Patch243.WebError",
                        "ERROR", "code=" + code + " url="
                                + hostAndPath(request == null
                                        ? null
                                        : request.getUrl())
                                + " mainFrame="
                                + (mainFrameKnown
                                        ? String.valueOf(
                                                mainFrame)
                                        : "unknown"));
            }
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
            if (sWebError243.incrementAndGet() <= 50) {
                HookAudit.recordPine("Patch243.WebHttpError",
                        "ERROR", "status=" + status + " url="
                                + hostAndPath(request == null
                                        ? null
                                        : request.getUrl())
                                + " mainFrame="
                                + (mainFrameKnown
                                        ? String.valueOf(
                                                mainFrame)
                                        : "unknown"));
            }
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
        // Patch243: log only. handler.proceed()/cancel() are
        // NEVER called here; the original's decision stands
        // (default cancel is the safe one). Certificate is
        // never logged.
        try {
            int primary243 = -1;
            String url243 = null;
            if (error != null) {
                try {
                    primary243 = error.getPrimaryError();
                } catch (Throwable ignored243) {
                }
                try {
                    url243 = error.getUrl();
                } catch (Throwable ignored243) {
                }
            }
            HookAudit.recordPine("Patch243.WebSslError",
                    "ERROR", "primary=" + primary243
                            + " url=" + hostAndPath(url243));
        } catch (Throwable ignored243) {
        }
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
        // Patch244: was forwarded with no marker; a Safe
        // Browsing block would have been invisible.
        try {
            HookAudit.recordPine("Patch244.SafeBrowsingHit",
                    "BY_DESIGN", "threat=" + threatType
                            + " host=" + (request == null
                                    || request.getUrl() == null
                                    ? "?" : String.valueOf(
                                            request.getUrl()
                                                    .getHost())));
        } catch (Throwable ignored244) {
        }
        mOriginal.onSafeBrowsingHit(view, request, threatType, callback);
    }
}
