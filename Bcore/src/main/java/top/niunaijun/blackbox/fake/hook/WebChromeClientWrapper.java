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
    private static final AtomicInteger sDart252 =
            new AtomicInteger();
    private static final AtomicInteger sDartPrio252 =
            new AtomicInteger();
    // MissingPlugin reserve: other Dart kinds cannot
    // burn its console-channel budget.
    private static final AtomicInteger sDartMissing252 =
            new AtomicInteger();
    private static final AtomicInteger sJsErr252 =
            new AtomicInteger();
    // Patch252 audit: armed lines get their own cap so
    // page-load re-arms cannot burn the error cap, and
    // every JsErr line carries seq/tMs so HookAudit
    // value-dedup cannot swallow a repeat.
    private static final AtomicInteger sJsErrArmed252 =
            new AtomicInteger();
    private static final AtomicInteger sJsErrSeq252 =
            new AtomicInteger();
    private static final long sT0_252 =
            System.currentTimeMillis();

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
            // Patch252: JS window error / unhandled
            // rejection census (category/length only by
            // design in the injected script). Armed lines
            // use a separate cap; seq/tMs defeat dedup.
            boolean isJsErr252 = low244.contains(
                    "patch252jserr");
            if (isJsErr252) {
                boolean armed252 = low244.contains(
                        "patch252jserr armed");
                boolean underJs252 = armed252
                        ? sJsErrArmed252.incrementAndGet()
                                <= 20
                        : sJsErr252.incrementAndGet() <= 60;
                if (underJs252) {
                    HookAudit.recordPine("Patch252.JsErr",
                            "BY_DESIGN", "seq="
                            + sJsErrSeq252.incrementAndGet()
                            + " tMs=" + (System
                                    .currentTimeMillis()
                                    - sT0_252)
                            + " " + redact247(message243));
                }
            }
            // Patch252: Dart/Flutter error categories on
            // the JS console channel. Kinds here are
            // priority-capped, missingPlugin on its own
            // reserve, and carry kind flags plus
            // explicitly extracted, validated
            // method/channel names. Message text is
            // NOT logged: redact+truncate could leak a
            // fragment and cut the decisive
            // method/channel tail. Our own JsErr lines
            // are excluded from DartErr.
            if (!isJsErr252) {
                String kind252 = null;
                if (low244.contains(
                        "missingpluginexception")) {
                    kind252 = "missingPlugin";
                } else if (low244.contains(
                        "error registering plugin")) {
                    kind252 = "registeringPlugin";
                } else if (low244.contains(
                        "generatedpluginregistrant")) {
                    kind252 = "registrant";
                } else if (low244.contains(
                        "platformexception")) {
                    kind252 = "platformException";
                } else if (low244.contains("fluttererror")) {
                    kind252 = "flutterError";
                } else if (low244.contains(
                        "unhandled exception")) {
                    kind252 = "unhandled";
                } else if (low244.contains(
                        "lateinitializationerror")) {
                    kind252 = "lateInit";
                } else if (low244.contains(
                        "null check operator")) {
                    kind252 = "nullCheck";
                } else if (low244.contains("is not a subtype")
                        || low244.contains("typeerror")) {
                    kind252 = "typeError";
                } else if (low244.contains(
                        "failed assertion")) {
                    kind252 = "assertion";
                } else if (low244.contains(
                        "addjavascriptchannel")
                        || low244.contains(
                                "javascriptchannel")) {
                    kind252 = "jsChannel";
                } else if (low244.contains("zone")
                        && low244.contains("error")) {
                    kind252 = "zoneError";
                }
                boolean dartUnder252 = kind252 != null
                        && ("missingPlugin".equals(kind252)
                                ? sDartMissing252
                                        .incrementAndGet()
                                        <= 20
                                : sDartPrio252
                                        .incrementAndGet()
                                        <= 60);
                if (dartUnder252) {
                    HookAudit.recordPine(
                            "Patch252.DartErr", "BY_DESIGN",
                            "kind=" + kind252
                            + " via=console level=" + level243
                            + " msgLen=" + message243.length()
                            + " " + WebViewUserAgentHook
                                    .dartNames252(message243));
                }
            }
            // Patch251: plugin/Dart error console lines.
            // Absence proves nothing (Dart errors may
            // never reach the JS console); presence is
            // decisive for registrant/aux-plugin failure.
            if (!isJsErr252
                    && (low244.contains("missingpluginexception")
                    || low244.contains(
                            "error registering plugin")
                    || low244.contains("platformexception")
                    || low244.contains(
                            "generatedpluginregistrant")
                    || low244.contains("fluttererror"))) {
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
                            + " msgLen=" + message243.length()
                            + " " + WebViewUserAgentHook
                                    .dartNames252(message243));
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
    // Shared redaction passes (Patch252 re-audit).
    // Heuristic, not a guarantee: an unquoted secret
    // under an unknown key, a spaced phrase value, or
    // cookie segments past the pair limit below can
    // still survive generic console lines, and prose
    // after a secret key can be over-redacted. Order:
    // flatten, hex, URL collapse (http/ws/ftp/file/
    // data/blob/content/javascript and protocol-
    // relative incl. IP/localhost), XML-ish secret
    // elements, Bearer/Basic, quoted secret values
    // (escaped quotes honoured), cookie (bounded
    // segment count), exact code=, other secret
    // key=value, then no-separator key-space-value.
    // Digit whitelist is narrow: exact code= keeps
    // 1-6 digits (API code 100005); token= and other
    // secret keys keep only 0/1-style flags and
    // bounded str: length buckets (token=str:0), so
    // verificationCode/authCode/otp digits redact.
    // A whitelist value followed by a suffix tail
    // (1-SECRET, trueSECRET, 100005-SECRET) is not
    // whitelisted: the whole value redacts. Secret
    // values consume , ; } ] tails instead of
    // stopping at them. Suffix keys (tokenValue,
    // passwordHash, secretKey, privateKey,
    // credential, jwt, authCode) match via a bounded
    // suffix list, so cookieNames/tokenPresent-style
    // diagnostic keys are not treated as secrets.
    private static String redactCore252(String text252) {
        String out252 = text252.replace('\n', ' ')
                .replace('\r', ' ');
        String suffix252 = "(?:[_-]?(?:value|hash|key"
                + "|code|id|string|text|data|secret"
                + "|token|credential|auth|signature"
                + "|session|cookie|password|jwt|otp))"
                + "{0,3}[0-9]*";
        String stem252 = "(?:token|authorization|cookie"
                + "|password|passwd|secret|session"
                + "|api[_-]?key|auth|signature|sign|otp"
                + "|credential|jwt|private)";
        String key252 = "[A-Za-z0-9_-]*" + stem252
                + "s?" + suffix252;
        String codeKey252 = "(?:[A-Za-z0-9_-]+code"
                + suffix252 + "|[A-Za-z0-9_-]*code"
                + "(?:[_-]?(?:value|hash|key|code|id"
                + "|string|text|data|secret|token"
                + "|credential|auth|signature|session"
                + "|cookie|password|jwt|otp)){1,3}"
                + "[0-9]*)";
        String secretKey252 = "(?:" + key252 + "|"
                + codeKey252 + ")";
        String flag252 = "(?:0|1|true|false|null|none)";
        String str252 = "str:(?:0|[0-9]{1,6}"
                + "|[0-9]{1,3}-[0-9]{1,4}"
                + "|[0-9]{1,4}\\+)";
        String term252 = "(?:$|[\\s\"',;}\\]\\)])";
        String white252 = "(?!(?:" + flag252 + "|"
                + str252 + ")" + term252 + ")";
        out252 = java.util.regex.Pattern.compile(
                "[0-9a-fA-F]{16,}").matcher(out252)
                .replaceAll("<hex>");
        out252 = java.util.regex.Pattern.compile(
                "(?i)\\b(?:https?|wss?|ftp|file|data"
                        + "|blob|content|javascript)"
                        + ":[^\\s\\\"'<>]+")
                .matcher(out252).replaceAll("URL");
        out252 = java.util.regex.Pattern.compile(
                "(?<![\\w:/])//(?:localhost"
                        + "|(?:[0-9]{1,3}\\.){3}[0-9]{1,3}"
                        + "|\\[[0-9a-fA-F:]+\\]"
                        + "|[A-Za-z0-9.-]+\\.[A-Za-z]{2,})"
                        + "(?::[0-9]+)?"
                        + "(?:[/?#][^\\s\\\"'<>]*)?")
                .matcher(out252).replaceAll("URL");
        // XML-ish: <code>100005</code> keeps its digits;
        // <verificationCode>123456</...> does not.
        out252 = java.util.regex.Pattern.compile(
                "(?i)(<code(?:\\s[^>]*)?>)"
                        + "(?![0-9]{1,6}</)[^<]+")
                .matcher(out252)
                .replaceAll("$1[REDACTED]");
        out252 = java.util.regex.Pattern.compile(
                "(?i)(<(?![Cc]ode>)"
                        + "[A-Za-z0-9_.-]*"
                        + "(?:token|authorization|cookie"
                        + "|password|passwd|secret|session"
                        + "|api[_-]?key|auth|signature"
                        + "|sign|otp|credential|jwt|private"
                        + "|code)s?" + suffix252 + ">)"
                        + "(?!(?:" + flag252 + "|" + str252
                        + ")</)[^<]+")
                .matcher(out252)
                .replaceAll("$1[REDACTED]");
        // Bearer/Basic, quoted or as short as 3 chars.
        out252 = java.util.regex.Pattern.compile(
                "(?i)\\b(Bearer|Basic)"
                        + "(?:\\s*[:=]\\s*|\\s+)"
                        + "(?:\"(?:\\\\.|[^\"\\\\])*\""
                        + "|'(?:\\\\.|[^'\\\\])*'"
                        + "|[A-Za-z0-9._\\-+/=%:]{3,})")
                .matcher(out252)
                .replaceAll("$1 [REDACTED]");
        // Quoted secret values may contain spaces and
        // escaped quotes: "token":"a\"tail" redacts
        // through the real closing quote.
        out252 = java.util.regex.Pattern.compile(
                "(?i)([\\\"']?" + secretKey252
                        + "[\\\"']?\\s*[:=]\\s*\\\")"
                        + "(?!(?:" + flag252 + "|" + str252
                        + ")\\\")(?:\\\\.|[^\"\\\\])*"
                        + "(\\\")")
                .matcher(out252)
                .replaceAll("$1[REDACTED]$2");
        out252 = java.util.regex.Pattern.compile(
                "(?i)([\\\"']?" + secretKey252
                        + "[\\\"']?\\s*[:=]\\s*')"
                        + "(?!(?:" + flag252 + "|" + str252
                        + ")')(?:\\\\.|[^'\\\\])*(')")
                .matcher(out252)
                .replaceAll("$1[REDACTED]$2");
        // Cookie: first segment plus at most 8 further
        // ';' segments, so a long cookie line cannot
        // eat every following diagnostic field. Later
        // segments can survive -- see header note.
        out252 = java.util.regex.Pattern.compile(
                "(?i)([A-Za-z0-9_-]*cookies?" + suffix252
                        + ")([\\\"']?\\s*[:=]\\s*[\\\"']?)"
                        + "(?!(?:" + flag252 + "|" + str252
                        + ")(?:$|[\\s\"',}\\]\\)]))"
                        + "(?!\\[REDACTED\\])"
                        + "[^\\s;\\\"'<>]+"
                        + "(?:\\s*;\\s*[^\\s;\\\"'<>]+)"
                        + "{0,8}")
                .matcher(out252)
                .replaceAll("$1$2[REDACTED]");
        // Exact code= only: bounded API-status digits.
        out252 = java.util.regex.Pattern.compile(
                "(?i)((?<![A-Za-z0-9_-])code"
                        + "[\\\"']?\\s*[:=]\\s*[\\\"']?)"
                        + "(?!(?:[0-9]{1,6}|" + str252 + ")"
                        + term252 + ")"
                        + "(?!\\[REDACTED\\])"
                        + "[^\\s\\\"'<>]+")
                .matcher(out252)
                .replaceAll("$1[REDACTED]");
        // Other secret keys, separator form. Value
        // consumes , ; } ] tails whole.
        out252 = java.util.regex.Pattern.compile(
                "(?i)(" + secretKey252 + ")"
                        + "([\\\"']?\\s*[:=]\\s*[\\\"']?)"
                        + white252
                        + "(?!\\[REDACTED\\])"
                        + "[^\\s\\\"'<>]+")
                .matcher(out252)
                .replaceAll("$1$2[REDACTED]");
        // No-separator form: key space value (an
        // optional "is" may intervene). Bare sign/auth
        // prose ("sign in", "auth failed") is left
        // alone; authCode/authToken still match via
        // the code/token key shapes.
        String noSepKey252 = "(?:[A-Za-z0-9_-]*"
                + "(?:token|authorization|cookie"
                + "|password|passwd|secret|session"
                + "|api[_-]?key|otp|credential|jwt"
                + "|signature)s?" + suffix252 + "|"
                + codeKey252
                + "|[A-Za-z0-9_-]*private"
                + "(?:[_-]?(?:key|value|token|secret"
                + "|credential|auth|code|id|string"
                + "|text|data|hash|password|jwt|otp"
                + "|session|cookie|signature)){1,3}"
                + "[0-9]*)";
        out252 = java.util.regex.Pattern.compile(
                "(?i)((?<![A-Za-z0-9_-])code[\\\"']?"
                        + "\\s+(?:is\\s+)?)"
                        + "(?!(?:[0-9]{1,6}|" + str252 + ")"
                        + term252 + ")"
                        + "(?!\\[REDACTED\\]|[:=])"
                        + "[^\\s\\\"'<>]+")
                .matcher(out252)
                .replaceAll("$1[REDACTED]");
        out252 = java.util.regex.Pattern.compile(
                "(?i)(" + noSepKey252 + "[\\\"']?"
                        + "\\s+(?:is\\s+)?\\\")"
                        + "(?!(?:" + flag252 + "|" + str252
                        + ")\\\")(?:\\\\.|[^\"\\\\])*"
                        + "(\\\")")
                .matcher(out252)
                .replaceAll("$1[REDACTED]$2");
        out252 = java.util.regex.Pattern.compile(
                "(?i)(" + noSepKey252 + "[\\\"']?"
                        + "\\s+(?:is\\s+)?')"
                        + "(?!(?:" + flag252 + "|" + str252
                        + ")')(?:\\\\.|[^'\\\\])*(')")
                .matcher(out252)
                .replaceAll("$1[REDACTED]$2");
        out252 = java.util.regex.Pattern.compile(
                "(?i)(" + noSepKey252 + "[\\\"']?"
                        + "\\s+(?:is\\s+)?)"
                        + white252
                        + "(?!\\[REDACTED\\]|[:=]"
                        + "|names?=|accept=|present="
                        + "|count=|len=|found=|exists=)"
                        + "[^\\s\\\"'<>]+")
                .matcher(out252)
                .replaceAll("$1[REDACTED]");
        return out252;
    }

    static String redact247(String text247) {
        if (text247 == null) return "null";
        String out247 = redactCore252(text247);
        out247 = java.util.regex.Pattern.compile(
                "[A-Za-z0-9_\\-+/=]{32,}").matcher(out247)
                .replaceAll("<redacted>");
        return out247.length() > 400
                ? out247.substring(0, 400) : out247;
    }

    static String redact243(String text243) {
        if (text243 == null) return "null";
        String out243 = redactCore252(text243);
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
