package top.niunaijun.blackbox.fake.hook;

import java.lang.reflect.Method;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;

import top.canyie.pine.Pine;
import top.canyie.pine.callback.MethodHook;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.app.HookHealth;
import top.niunaijun.blackbox.entity.AppConfig;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Patch 136 step 11 (partial): AndroidKeyStore alias listing
 * isolation. Every clone runs under the host UID, so the real
 * AndroidKeyStore is one shared namespace for the host and all
 * virtual users/packages: aliases() today enumerates every
 * other clone's (and the host's) key aliases to any guest that
 * asks.
 *
 * Why only the listing surface in this step — the full
 * per-user+package alias prefix is NOT safe as a small change:
 *  - Key generation never passes through java.security.KeyStore.
 *    The alias is fixed inside the immutable
 *    android.security.keystore.KeyGenParameterSpec handed to
 *    KeyGenerator/KeyPairGenerator, and the AndroidKeyStore
 *    generator SPIs talk to keystore2 directly. Prefixing only
 *    the KeyStore methods would store setEntry keys under the
 *    prefix while generated keys stay unprefixed, so the two
 *    halves would disagree about where a key lives.
 *  - Existing clones already hold keys under unprefixed
 *    aliases (master keys for encrypted preferences, login
 *    tokens). Prefixing getKey/containsAlias without a legacy
 *    fallback makes those keys vanish — a login break. With a
 *    fallback, another clone's same-named legacy key is still
 *    readable, so the isolation would be an illusion.
 *  - Rebuilding a KeyGenParameterSpec with a prefixed alias
 *    risks dropping spec fields (purposes, digests, paddings,
 *    user-auth, validity, attestation challenge, StrongBox);
 *    mutating its private alias field is hidden-API reflection
 *    on a boot-classpath class. Either needs its own step with
 *    a phone test, not a rider on this one.
 *
 * What this step does instead, with zero interference in the
 * get/generate/delete paths (afterCall only, fail open):
 *  - Defines the reserved alias namespace for the future full
 *    prefix: "cl136:u<userId>:<packageName>:<alias>".
 *  - aliases(): strips this clone's own prefix, hides aliases
 *    carrying another user/package prefix, and passes legacy
 *    unprefixed aliases through untouched (they cannot be
 *    attributed to an owner, and hiding them would break
 *    existing logins).
 *  - size(): recounts through the filtered aliases() so the
 *    two answers agree.
 *  - getCertificateAlias(): same strip/hide rule.
 * Today no prefixed alias exists yet, so behaviour is
 * unchanged; the moment a later step starts generating
 * prefixed keys, no clone can enumerate another clone's keys
 * or see the prefix (and therefore the clone marker) in its
 * own listing.
 *
 * Identity resolves at call time from the current AppConfig,
 * never captured at install time, so a reused slot process
 * serving a different guest filters for that guest. No
 * AppConfig (identity not known yet) means pass through.
 * Only the "AndroidKeyStore" type is touched; file keystores
 * (BKS/PKCS12/...) already live in per-clone redirected files
 * and must not be rewritten.
 *
 * KeyStore's alias methods are final. Unlike the Patch 125/126
 * helpers this installer deliberately does not skip final
 * methods — the whole surface is final, and Pine.hook only
 * rejects abstract methods (Pine.java hook()). Each hook
 * installs or fails on its own and records its own HookHealth
 * line; a failure cannot break bind, login or calls, and this
 * hook is deliberately not gate-critical.
 */
public final class Patch136KeyStoreAliasHook {
    private static final String TAG = "Patch136KeyStoreAliasHook";
    private static final String NAMESPACE = "cl136:u";
    private static volatile boolean sInstalled;
    private static volatile boolean sInstallOk;

    private Patch136KeyStoreAliasHook() {
    }

    public static synchronized void install() {
        if (sInstalled) {
            // Reused slot process: hooks are process-wide and
            // identity resolves at call time, so nothing to redo.
            if (sInstallOk) { HookHealth.recordOk("fake.Patch136KeyStoreAliasHook.install", "already installed, verified ok"); } else { HookHealth.recordFailed("fake.Patch136KeyStoreAliasHook.install", new IllegalStateException("previous install incomplete")); } return;
        }
        sInstalled = true;
        int installed = 0;
        installed += hookOne("aliases", new Class<?>[0],
                new MethodHook() {
                    @Override
                    public void afterCall(Pine.CallFrame frame) {
                        try {
                            filterAliases(frame);
                        } catch (Throwable e) {
                            // Fail open: original result stands.
                            Patch136Marker.mark("keystore.aliases.fallback",
                                    "REAL", e.getClass().getSimpleName());
                        }
                    }
                });
        installed += hookOne("size", new Class<?>[0],
                new MethodHook() {
                    @Override
                    public void afterCall(Pine.CallFrame frame) {
                        try {
                            recountSize(frame);
                        } catch (Throwable e) {
                            Patch136Marker.mark("keystore.size.fallback",
                                    "REAL", e.getClass().getSimpleName());
                        }
                    }
                });
        installed += hookOne("getCertificateAlias",
                new Class<?>[]{Certificate.class},
                new MethodHook() {
                    @Override
                    public void afterCall(Pine.CallFrame frame) {
                        try {
                            filterCertificateAlias(frame);
                        } catch (Throwable e) {
                            Patch136Marker.mark(
                                    "keystore.getCertificateAlias.fallback",
                                    "REAL", e.getClass().getSimpleName());
                        }
                    }
                });
        sInstallOk = installed == 3;
        if (installed == 3) {
            HookHealth.recordOk(
                    "fake.Patch136KeyStoreAliasHook.install",
                    "3/3 listing hooks installed "
                            + "(aliases/size/getCertificateAlias); "
                            + "get/generate paths untouched");
        } else {
            // Audit fix: partial install is FAILED, not OK --
            // a missing listing hook leaves that surface real.
            HookHealth.recordFailed(
                    "fake.Patch136KeyStoreAliasHook.install",
                    new IllegalStateException(installed
                            + "/3 KeyStore listing hooks installed; "
                            + "listing isolation incomplete"));
        }
    }

    private static int hookOne(String name, Class<?>[] params,
            MethodHook hook) {
        String key = "fake.Patch136KeyStoreAliasHook." + name;
        try {
            Method method = KeyStore.class.getMethod(name, params);
            Pine.hook(method, hook);
            HookHealth.recordOk(key, "Pine hook installed on "
                    + "KeyStore." + name + " (final method)");
            Patch136Marker.mark("keystore." + name + ".installed",
                    "FAKE", name);
            return 1;
        } catch (Throwable e) {
            Slog.w(TAG, "hook KeyStore." + name + " skipped: " + e);
            HookHealth.recordFailed(key, e);
            Patch136Marker.mark("keystore." + name + ".skipped",
                    "REAL", e.getClass().getSimpleName());
            return 0;
        }
    }

    /** This clone's reserved prefix, or null if identity unknown. */
    private static String ownPrefix() {
        try {
            AppConfig config = BActivityThread.getAppConfig();
            if (config == null || config.packageName == null
                    || config.packageName.isEmpty()) {
                return null;
            }
            return NAMESPACE + config.userId + ":"
                    + config.packageName + ":";
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * True for "cl136:u<digits>:<package>:<alias>" that is not
     * this clone's own prefix. Package names contain no colon,
     * so the first two colons after the namespace delimit the
     * user and package segments; the alias itself may contain
     * colons and is preserved verbatim when stripping.
     */
    private static boolean isOtherPrefixed(String alias,
            String ownPrefix) {
        if (alias == null || !alias.startsWith(NAMESPACE)
                || alias.startsWith(ownPrefix)) {
            return false;
        }
        int userEnd = alias.indexOf(':', NAMESPACE.length());
        if (userEnd <= NAMESPACE.length()) {
            return false;
        }
        for (int i = NAMESPACE.length(); i < userEnd; i++) {
            if (!Character.isDigit(alias.charAt(i))) {
                return false;
            }
        }
        int pkgEnd = alias.indexOf(':', userEnd + 1);
        return pkgEnd > userEnd + 1;
    }

    private static boolean isAndroidKeyStore(Pine.CallFrame frame) {
        Object target = frame.thisObject;
        if (!(target instanceof KeyStore)) {
            return false;
        }
        String type = ((KeyStore) target).getType();
        return type != null && "AndroidKeyStore".equalsIgnoreCase(type);
    }

    private static void filterAliases(Pine.CallFrame frame) {
        if (frame.hasThrowable() || !isAndroidKeyStore(frame)) {
            return;
        }
        String ownPrefix = ownPrefix();
        Object result = frame.getResult();
        if (ownPrefix == null || !(result instanceof Enumeration)) {
            return;
        }
        Enumeration<?> raw = (Enumeration<?>) result;
        // LinkedHashSet: raw aliases are unique, but stripping
        // our prefix can collide with a legacy alias of the
        // same name during a future migration — present it once.
        LinkedHashSet<String> visible = new LinkedHashSet<String>();
        int stripped = 0;
        int hidden = 0;
        while (raw.hasMoreElements()) {
            Object item = raw.nextElement();
            if (!(item instanceof String)) {
                continue;
            }
            String alias = (String) item;
            if (alias.startsWith(ownPrefix)) {
                visible.add(alias.substring(ownPrefix.length()));
                stripped++;
            } else if (isOtherPrefixed(alias, ownPrefix)) {
                hidden++;
            } else {
                // Legacy unprefixed: owner unattributable, keep
                // it visible so existing keys keep working.
                visible.add(alias);
            }
        }
        List<String> list = new ArrayList<String>(visible);
        frame.setResult(Collections.enumeration(list));
        if (stripped > 0 || hidden > 0) {
            // Counts only — never an alias name in diagnostics.
            Patch136Marker.mark("keystore.aliases.filtered", "FAKE",
                    "stripped=" + stripped + " hidden=" + hidden
                            + " visible=" + list.size());
        }
    }

    private static void recountSize(Pine.CallFrame frame) {
        if (frame.hasThrowable() || !isAndroidKeyStore(frame)) {
            return;
        }
        if (ownPrefix() == null
                || !(frame.getResult() instanceof Integer)) {
            return;
        }
        // Recount through aliases() so size agrees with the
        // filtered listing. That call re-enters the aliases
        // hook above, which never calls size(), so no loop.
        // If aliases() throws, the caller keeps the real size.
        Enumeration<String> visible;
        try {
            visible = ((KeyStore) frame.thisObject).aliases();
        } catch (Throwable e) {
            Patch136Marker.mark("keystore.size.fallback", "REAL",
                    e.getClass().getSimpleName());
            return;
        }
        int count = 0;
        while (visible.hasMoreElements()) {
            visible.nextElement();
            count++;
        }
        if (count != ((Integer) frame.getResult()).intValue()) {
            frame.setResult(Integer.valueOf(count));
            Patch136Marker.mark("keystore.size.recounted", "FAKE",
                    "visible=" + count);
        }
    }

    private static void filterCertificateAlias(Pine.CallFrame frame) {
        if (frame.hasThrowable() || !isAndroidKeyStore(frame)) {
            return;
        }
        String ownPrefix = ownPrefix();
        Object result = frame.getResult();
        if (ownPrefix == null || !(result instanceof String)) {
            return;
        }
        String alias = (String) result;
        if (alias.startsWith(ownPrefix)) {
            frame.setResult(alias.substring(ownPrefix.length()));
            Patch136Marker.mark(
                    "keystore.getCertificateAlias.stripped", "FAKE",
                    "own prefix stripped");
        } else if (isOtherPrefixed(alias, ownPrefix)) {
            frame.setResult(null);
            Patch136Marker.mark(
                    "keystore.getCertificateAlias.hidden", "FAKE",
                    "other clone prefix hidden");
        }
    }
}
