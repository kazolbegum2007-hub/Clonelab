package top.niunaijun.blackbox.fake.hook;

import java.io.IOException;
import java.net.Authenticator;
import java.net.InetSocketAddress;
import java.net.PasswordAuthentication;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Per-clone proxy for HttpURLConnection and OkHttp (Patch 31,
 * research Group 7).
 *
 * Why this shape — a per-process ProxySelector, not a Pine hook
 * on OkHttp:
 * <ul>
 * <li>OkHttp is app-dex (bundled in the guest app). Pine can only
 * hook a method it can resolve to a {@code Method} object, which
 * needs the class already loaded — and Pine has no class-load
 * hook, so there is no moment at which
 * {@code okhttp3.OkHttpClient.Builder.proxy()} can be hooked
 * reliably. The codebase has no precedent for hooking an
 * app-dex class. Hooking by guessing is forbidden — see
 * NOT_DONE.md for the exact reason and the unblocker.</li>
 * <li>What DOES work without any app-dex hook: OkHttp's default
 * proxy selector is {@code ProxySelector.getDefault()} — an
 * explicit {@code proxy()} on the builder wins, but a client
 * built without one asks the JVM-wide default selector
 * (OkHttpClient.Builder javadoc + source: "proxySelector, which
 * is only honored when this proxy is null"; default
 * {@code proxySelector = ProxySelector.getDefault()}). So a
 * per-process selector installed in the clone process routes
 * every default OkHttp client AND every HttpURLConnection
 * through the user's proxy. Both stacks run in the clone's own
 * {@code :p0}–{@code :p49} process, so the selector is per-user
 * in practice — two clones in DIFFERENT processes get different
 * proxies; two clones sharing ONE process share one (research
 * limit, stated in the report).</li>
 * <li>Auth: {@code java.net.Authenticator} is the JVM-wide
 * credential source. HttpURLConnection asks it for proxy (407)
 * and SOCKS challenges, and OkHttp hands SOCKS logins to the
 * JDK, so the same authenticator covers SOCKS for both stacks.
 * OkHttp HTTP-proxy auth does NOT consult it (OkHttp's default
 * {@code proxyAuthenticator} is {@code Authenticator.NONE} —
 * "If unset, no authentication will be attempted") — that gap
 * is NOT covered here, see NOT_DONE.md.</li>
 * </ul>
 *
 * Install point: {@code BlackBoxLoader.applyUserProfile()} in the
 * clone process, AFTER the profile values are pushed into
 * {@code VirtualUserSettings} and BEFORE the clone's Application
 * is created — so the first network call already sees the
 * selector. It runs in the clone process only (the callback is
 * invoked by {@code BActivityThread.onBeforeCreateApplication}),
 * never in the host app's main process, so the host app's own
 * connections are untouched. A recycled process is safe: the
 * holder is cleared first (Patch 24 lesson), and install() always
 * (re)installs from the current values — a no-proxy user gets a
 * DIRECT selector, never the previous user's proxy.
 *
 * SECURITY: the username/password are read ONLY inside
 * {@link CloneAuthenticator#getPasswordAuthentication()} and are
 * handed ONLY to the configured proxy (RequestorType.PROXY +
 * exact host + exact port — a website's 401 never receives them).
 * No log line, no audit line, no Diagnostics line in this file
 * carries them: the audit values are
 * {@code VirtualUserSettings.proxySummary()} ("host:port (TYPE)")
 * only. The password is never stored anywhere by this class.
 *
 * Tunnelling flag: the JDK disables Basic auth on HTTPS CONNECT
 * tunnels by default
 * ({@code jdk.http.auth.tunneling.disabledSchemes=Basic}). Whether
 * Android's HttpURLConnection stack honours that property is
 * UNVERIFIED (it is a JDK net.properties mechanism; Android has
 * no net.properties) — setting it to "" here is a no-op where it
 * is ignored and required where it is honoured, it is scoped to
 * this clone process only, and it is cleared again when the user
 * has no proxy credentials. The phone test (https fetch through
 * an authenticated proxy) is the proof.
 */
public final class ProxyHook {
    private static final String TAG = "ProxyHook";

    private ProxyHook() {
    }

    /**
     * Install the per-process selector + authenticator from the
     * current {@code VirtualUserSettings}. Always installs: with
     * a proxy, the selector returns it and the authenticator
     * answers proxy challenges; without one, the selector returns
     * DIRECT for everything and the authenticator answers nothing.
     * Idempotent — safe to call again on a recycled process.
     * Never throws into the caller.
     */
    public static synchronized void install() {
        try {
            ProxySelector.setDefault(new CloneProxySelector());
        } catch (Throwable e) {
            Slog.e(TAG, "cannot install proxy selector", e);
        }
        try {
            Authenticator.setDefault(new CloneAuthenticator());
        } catch (Throwable e) {
            Slog.e(TAG, "cannot install proxy authenticator", e);
        }
        try {
            // Basic on CONNECT tunnels (see the class comment):
            // clear the JDK's default disable-list only while this
            // user has proxy credentials; otherwise restore it.
            if (VirtualUserSettings.hasProxy()
                    && VirtualUserSettings.hasProxyCredentials()) {
                System.setProperty(
                        "jdk.http.auth.tunneling.disabledSchemes", "");
            } else {
                System.clearProperty(
                        "jdk.http.auth.tunneling.disabledSchemes");
            }
        } catch (Throwable e) {
            Slog.e(TAG, "cannot set tunneling auth property", e);
        }
    }

    /**
     * Drop the proxy: DIRECT selector, inert authenticator, and
     * the tunnelling flag cleared. Same effect as install() with
     * an empty profile, but without reading the holder — for
     * callers that want the proxy gone regardless of settings.
     * Never throws into the caller.
     */
    public static synchronized void clear() {
        try {
            ProxySelector.setDefault(new CloneProxySelector());
        } catch (Throwable e) {
            Slog.e(TAG, "cannot clear proxy selector", e);
        }
        try {
            Authenticator.setDefault(new CloneAuthenticator());
        } catch (Throwable e) {
            Slog.e(TAG, "cannot clear proxy authenticator", e);
        }
        try {
            System.clearProperty(
                    "jdk.http.auth.tunneling.disabledSchemes");
        } catch (Throwable e) {
            Slog.e(TAG, "cannot clear tunneling auth property", e);
        }
    }

    /** DIRECT for every URI — one shared immutable list. */
    private static List<Proxy> directList() {
        List<Proxy> direct = new ArrayList<Proxy>(1);
        direct.add(Proxy.NO_PROXY);
        return direct;
    }

    /**
     * The per-process selector. Rules, in order:
     * no proxy → DIRECT; no host (e.g. a non-hierarchical URI)
     * → DIRECT; the proxy's own host → DIRECT (never loop back
     * into the proxy); http/https → the user's proxy; anything
     * else (ftp, ws, custom schemes) → DIRECT. Never throws:
     * any failure returns DIRECT, so a bad profile value degrades
     * to a direct connection instead of breaking the request.
     * The first select() is recorded in the Hook audit at CALL
     * time (Patch 25 lesson) — host:port + type only, never
     * credentials — so a Diagnostics export proves the selector
     * actually ran for a real request, not just that it was
     * installed.
     */
    private static final class CloneProxySelector extends ProxySelector {
        private final AtomicBoolean audited = new AtomicBoolean(false);

        @Override
        public List<Proxy> select(URI uri) {
            try {
                auditOnce();
                if (!VirtualUserSettings.hasProxy()) {
                    return directList();
                }
                if (uri == null) {
                    return directList();
                }
                String host = uri.getHost();
                if (host == null || host.isEmpty()) {
                    return directList();
                }
                String proxyHost = VirtualUserSettings.getProxyHost();
                if (proxyHost != null
                        && host.equalsIgnoreCase(proxyHost.trim())) {
                    return directList();
                }
                String scheme = uri.getScheme();
                if (scheme == null) {
                    return directList();
                }
                scheme = scheme.toLowerCase(java.util.Locale.US);
                if (!"http".equals(scheme) && !"https".equals(scheme)) {
                    return directList();
                }
                Proxy proxy = VirtualUserSettings.effectiveProxy();
                if (proxy == null) {
                    return directList();
                }
                List<Proxy> result = new ArrayList<Proxy>(1);
                result.add(proxy);
                return result;
            } catch (Throwable ignored) {
                return directList();
            }
        }

        @Override
        public void connectFailed(URI uri, SocketAddress sa, IOException ioe) {
            // Host only — never credentials. The proxy address
            // itself is the configured host:port, already visible
            // in the audit line; the failing URI's host tells
            // which target could not be reached through it.
            try {
                String host = uri == null ? "-" : String.valueOf(uri.getHost());
                Slog.d(TAG, "proxy connect failed for host " + host);
            } catch (Throwable ignored) {
                // Never throw out of the selector path.
            }
        }

        private void auditOnce() {
            if (!audited.compareAndSet(false, true)) {
                return;
            }
            try {
                if (VirtualUserSettings.hasProxy()) {
                    HookAudit.recordPine("Proxy.Selector", "PROFILE",
                            VirtualUserSettings.proxySummary());
                } else {
                    HookAudit.recordPine("Proxy.Selector", "EMPTY",
                            "(no proxy)");
                }
            } catch (Throwable ignored) {
                // Audit must never break the call.
            }
        }
    }

    /**
     * The per-process authenticator. Answers ONLY proxy
     * challenges (RequestorType.PROXY) for the exact configured
     * proxy host + port — a website's 401, or a challenge from
     * any other host/port, gets null, so the proxy password can
     * never leak to an origin server. Covers HttpURLConnection
     * (407 + CONNECT) and SOCKS logins (OkHttp hands SOCKS to
     * the JDK); OkHttp HTTP-proxy auth does NOT consult this
     * (its default proxyAuthenticator is NONE) — see NOT_DONE.md.
     * The first answered challenge is recorded in the Hook audit
     * at CALL time — host:port + type only, never credentials.
     */
    private static final class CloneAuthenticator extends Authenticator {
        private final AtomicBoolean audited = new AtomicBoolean(false);

        @Override
        protected PasswordAuthentication getPasswordAuthentication() {
            try {
                if (!VirtualUserSettings.hasProxyCredentials()) {
                    return null;
                }
                if (getRequestorType() != RequestorType.PROXY) {
                    return null;
                }
                String proxyHost = VirtualUserSettings.getProxyHost();
                if (proxyHost == null
                        || !proxyHost.trim().equalsIgnoreCase(
                                getRequestingHost())) {
                    return null;
                }
                if (getRequestingPort()
                        != VirtualUserSettings.effectiveProxyPort()) {
                    return null;
                }
                String user = VirtualUserSettings.getProxyUser();
                String pass = VirtualUserSettings.getProxyPass();
                if (user == null || pass == null) {
                    return null;
                }
                auditOnce();
                return new PasswordAuthentication(
                        user.trim(), pass.toCharArray());
            } catch (Throwable ignored) {
                return null;
            }
        }

        private void auditOnce() {
            if (!audited.compareAndSet(false, true)) {
                return;
            }
            try {
                HookAudit.recordPine("Proxy.Auth", "PROFILE",
                        VirtualUserSettings.proxySummary());
            } catch (Throwable ignored) {
                // Audit must never break the call.
            }
        }
    }

    /** For tests/diagnostics: the address the selector returns, or null. */
    static InetSocketAddress proxyAddressForTest() {
        Proxy proxy = VirtualUserSettings.effectiveProxy();
        if (proxy == null) {
            return null;
        }
        SocketAddress address = proxy.address();
        if (address instanceof InetSocketAddress) {
            return (InetSocketAddress) address;
        }
        return null;
    }
}
