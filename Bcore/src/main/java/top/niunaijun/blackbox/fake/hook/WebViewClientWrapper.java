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
        sPageStartMs243 = System.currentTimeMillis();
        mOriginal.onPageStarted(view, url, favicon);
        // Patch245: arm ApiStatus as early as the client
        // API allows (see injectApiStatus245 timing note).
        injectApiStatus245(view);
        inject247(view);
    }

    @Override
    public void onPageFinished(WebView view, String url) {
        markWebViewUsed225();
        mOriginal.onPageFinished(view, url);
        injectApiStatus245(view);
        inject247(view);
        native247(view);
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
