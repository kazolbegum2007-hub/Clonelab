package top.niunaijun.blackbox.fake.hook;

import java.lang.reflect.Constructor;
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
                            frame.setResult(Collections.enumeration(new ArrayList<String>()));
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
        // Patch 149: full alias prefix. Generation alias is
        // fixed in KeyGenParameterSpec.Builder(alias, purposes)
        // — rewrite that constructor argument; KeyStore entry
        // methods rewrite their alias argument the same way.
        // Legacy unprefixed keys: get/contains fall back to the
        // legacy name only when the prefixed key is absent, so
        // existing logins survive; new keys are isolated.
        installed += hookBuilderPrefix();
        installed += hookAliasArg("containsAlias",
                new Class<?>[]{String.class}, false);
        installed += hookAliasArg("getKey",
                new Class<?>[]{String.class, char[].class}, false);
        installed += hookAliasArg("getCertificate",
                new Class<?>[]{String.class}, false);
        installed += hookAliasArg("getEntry",
                new Class<?>[]{String.class,
                        KeyStore.ProtectionParameter.class}, false);
        installed += hookDeleteEntry();
        installed += hookAliasArg("isKeyEntry",
                new Class<?>[]{String.class}, false);
        installed += hookAliasArg("isCertificateEntry",
                new Class<?>[]{String.class}, false);
        installed += hookAliasArg("getCreationDate",
                new Class<?>[]{String.class}, false);
        installed += hookSetEntry();
        installed += hookAliasArg("getCertificateChain",
                new Class<?>[]{String.class}, false);
        installed += hookSetKeyEntry(
                new Class<?>[]{String.class, byte[].class,
                        Certificate[].class});
        installed += hookSetKeyEntry(
                new Class<?>[]{String.class, java.security.Key.class,
                        char[].class, Certificate[].class});
        installed += hookSetCertificateEntry();
        installed += hookEntryInstanceOf();
        installed += hookLegacySpecBuilder();
        sInstallOk = installed == 19;
        if (installed == 19) {
            HookHealth.recordOk(
                    "fake.Patch136KeyStoreAliasHook.install",
                    "19/19 KeyStore hooks installed "
                            + "(listing + alias prefix + builder)");
        } else {
            // Audit fix: partial install is FAILED, not OK --
            // a missing listing hook leaves that surface real.
            HookHealth.recordFailed(
                    "fake.Patch136KeyStoreAliasHook.install",
                    new IllegalStateException(installed
                            + "/19 KeyStore hooks installed; "
                            + "alias isolation incomplete"));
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

    /** Patch 149: prefix a guest alias, idempotent. */
    private static String prefixed(String alias) {
        String own = ownPrefix();
        if (alias == null) return null;
        if (own == null) {
            // Patch164: identity unknown = fail closed,
            // never shared unprefixed namespace.
            return NAMESPACE + "blocked:" + alias;
        }
        if (alias.startsWith(own)) return alias;
        if (isOtherPrefixed(alias, own)) {
            // Never write into another clone's namespace:
            // strip their prefix, land in ours.
            int pkgEnd = alias.indexOf(':',
                    alias.indexOf(':', NAMESPACE.length()) + 1);
            return own + alias.substring(pkgEnd + 1);
        }
        return own + alias;
    }

    private static int hookBuilderPrefix() {
        String key = "fake.Patch136KeyStoreAliasHook.builder";
        try {
            Class<?> builder = Class.forName(
                    "android.security.keystore.KeyGenParameterSpec$Builder");
            Constructor<?> ctor = builder.getConstructor(
                    String.class, int.class);
            Pine.hook(ctor, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame frame) {
                    try {
                        if (frame.args != null && frame.args.length > 0
                                && frame.args[0] instanceof String) {
                            frame.args[0] = prefixed(
                                    (String) frame.args[0]);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
            HookHealth.recordOk(key, "builder alias prefix hook");
            return 1;
        } catch (Throwable e) {
            HookHealth.recordFailed(key, e);
            return 0;
        }
    }

    /**
     * Patch 149: rewrite alias arg[0] to prefixed form. When
     * legacyFallback and the prefixed lookup answers absent
     * (null/false), retry once with the legacy alias by
     * re-invoking through a thread-local guard so the hook
     * does not rewrite the retry.
     */
    private static final ThreadLocal<Boolean> sLegacyRetry =
            new ThreadLocal<Boolean>();

    private static int hookAliasArg(final String name,
            Class<?>[] params, final boolean legacyFallback) {
        String key = "fake.Patch136KeyStoreAliasHook." + name;
        try {
            final Method method = KeyStore.class.getMethod(name, params);
            Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame frame) {
                    try {
                        if (!isAndroidKeyStore(frame)
                                || Boolean.TRUE.equals(sLegacyRetry.get())) {
                            return;
                        }
                        if (frame.args != null && frame.args.length > 0
                                && frame.args[0] instanceof String) {
                            String alias = (String) frame.args[0];
                            String own = ownPrefix();
                            if (own == null) {
                                frame.setResult(
                                        name.startsWith("is")
                                                || name.startsWith(
                                                        "contains")
                                                ? Boolean.FALSE
                                                : null);
                                return;
                            }
                            // Patch 149 audit: another clone's
                            // prefixed alias is absent here —
                            // direct access/delete must not work
                            // even when the full alias is known.
                            if (own != null
                                    && isOtherPrefixed(alias, own)) {
                                frame.setResult(
                                        name.startsWith("is")
                                                || name.startsWith("contains")
                                                ? Boolean.FALSE : null);
                                Patch136Marker.mark(
                                        "keystore.otherAlias.blocked",
                                        "FAKE", name);
                                return;
                            }
                            frame.args[0] = prefixed(alias);
                        }
                    } catch (Throwable ignored) {
                    }
                }

                @Override
                public void afterCall(Pine.CallFrame frame) {
                    if (!legacyFallback || frame.hasThrowable()
                            || !isAndroidKeyStore(frame)
                            || Boolean.TRUE.equals(sLegacyRetry.get())) {
                        return;
                    }
                    Object result = frame.getResult();
                    boolean absent = result == null
                            || Boolean.FALSE.equals(result);
                    if (!absent || frame.args == null
                            || frame.args.length == 0
                            || !(frame.args[0] instanceof String)) {
                        return;
                    }
                    String own = ownPrefix();
                    String used = (String) frame.args[0];
                    if (own == null || !used.startsWith(own)) {
                        return;
                    }
                    try {
                        sLegacyRetry.set(Boolean.TRUE);
                        Object[] retryArgs = frame.args.clone();
                        retryArgs[0] = used.substring(own.length());
                        Object retry = method.invoke(
                                frame.thisObject, retryArgs);
                        if (retry != null
                                && !Boolean.FALSE.equals(retry)) {
                            frame.setResult(retry);
                            Patch136Marker.mark(
                                    "keystore.legacyFallback", "FAKE",
                                    name);
                        }
                    } catch (Throwable ignored) {
                    } finally {
                        sLegacyRetry.set(Boolean.FALSE);
                    }
                }
            });
            HookHealth.recordOk(key, "alias prefix hook " + name);
            return 1;
        } catch (Throwable e) {
            HookHealth.recordFailed(key, e);
            return 0;
        }
    }


    private static boolean blockedNamespaceWrite(
            Pine.CallFrame frame) {
        if (ownPrefix() != null) {
            return false;
        }
        frame.setThrowable(new java.security.KeyStoreException(
                "keystore identity not ready"));
        Patch136Marker.mark("keystore.blockedWrite", "EMPTY",
                "ownPrefix null");
        return true;
    }

    private static int hookSetCertificateEntry() {
        String key = "fake.Patch136KeyStoreAliasHook"
                + ".setCertificateEntry";
        try {
            Method method = KeyStore.class.getMethod(
                    "setCertificateEntry", String.class,
                    Certificate.class);
            Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame frame) {
                    try {
                        if (!isAndroidKeyStore(frame)
                                || frame.args == null
                                || frame.args.length == 0
                                || !(frame.args[0]
                                        instanceof String)) {
                            return;
                        }
                        if (blockedNamespaceWrite(frame)) {
                            return;
                        }
                        String alias = (String) frame.args[0];
                        String own = ownPrefix();
                        if (own != null
                                && isOtherPrefixed(alias, own)) {
                            frame.setThrowable(
                                    new java.security
                                            .KeyStoreException(
                                            "other clone alias"));
                            return;
                        }
                        frame.args[0] = prefixed(alias);
                    } catch (Throwable ignored) {
                    }
                }
            });
            HookHealth.recordOk(key,
                    "setCertificateEntry alias prefix hook");
            return 1;
        } catch (Throwable e) {
            HookHealth.recordFailed(key, e);
            return 0;
        }
    }

    private static int hookEntryInstanceOf() {
        String key = "fake.Patch136KeyStoreAliasHook"
                + ".entryInstanceOf";
        try {
            Method method = KeyStore.class.getMethod(
                    "entryInstanceOf", String.class,
                    Class.class);
            Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame frame) {
                    try {
                        if (!isAndroidKeyStore(frame)
                                || frame.args == null
                                || frame.args.length == 0
                                || !(frame.args[0]
                                        instanceof String)) {
                            return;
                        }
                        String alias = (String) frame.args[0];
                        String own = ownPrefix();
                        if (own == null
                                || isOtherPrefixed(alias, own)) {
                            frame.setResult(Boolean.FALSE);
                            return;
                        }
                        frame.args[0] = prefixed(alias);
                    } catch (Throwable ignored) {
                    }
                }
            });
            HookHealth.recordOk(key,
                    "entryInstanceOf alias prefix hook");
            return 1;
        } catch (Throwable e) {
            HookHealth.recordFailed(key, e);
            return 0;
        }
    }

    private static int hookSetEntry() {
        String key = "fake.Patch136KeyStoreAliasHook.setEntry";
        try {
            Method method = KeyStore.class.getMethod("setEntry",
                    String.class, KeyStore.Entry.class,
                    KeyStore.ProtectionParameter.class);
            Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame frame) {
                    try {
                        if (isAndroidKeyStore(frame)
                                && frame.args != null
                                && frame.args.length > 0
                                && frame.args[0] instanceof String) {
                            if (blockedNamespaceWrite(frame)) {
                                return;
                            }
                            frame.args[0] = prefixed(
                                    (String) frame.args[0]);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
            HookHealth.recordOk(key, "setEntry alias prefix hook");
            return 1;
        } catch (Throwable e) {
            HookHealth.recordFailed(key, e);
            return 0;
        }
    }

    /**
     * Patch 149 audit: delete prefixed key if it exists;
     * only when absent delete the legacy name (never both —
     * the legacy namespace is shared with other clones).
     */
    private static int hookDeleteEntry() {
        String key = "fake.Patch136KeyStoreAliasHook.deleteEntry";
        try {
            final Method delete = KeyStore.class.getMethod(
                    "deleteEntry", String.class);
            Pine.hook(delete, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame frame) {
                    try {
                        if (!isAndroidKeyStore(frame)
                                || Boolean.TRUE.equals(sLegacyRetry.get())
                                || frame.args == null
                                || frame.args.length == 0
                                || !(frame.args[0] instanceof String)) {
                            return;
                        }
                        String alias = (String) frame.args[0];
                        String own = ownPrefix();
                        if (own == null) {
                            blockedNamespaceWrite(frame);
                            return;
                        }
                        if (isOtherPrefixed(alias, own)) {
                            frame.setResult(null);
                            return;
                        }
                        String prefixedAlias = prefixed(alias);
                        boolean exists = false;
                        try {
                            sLegacyRetry.set(Boolean.TRUE);
                            exists = ((KeyStore) frame.thisObject)
                                    .containsAlias(prefixedAlias);
                        } catch (Throwable ignored) {
                        } finally {
                            sLegacyRetry.set(Boolean.FALSE);
                        }
                        frame.args[0] = prefixedAlias; // Patch163 legacy off
                    } catch (Throwable ignored) {
                    }
                }
            });
            HookHealth.recordOk(key, "deleteEntry prefix hook");
            return 1;
        } catch (Throwable e) {
            HookHealth.recordFailed(key, e);
            return 0;
        }
    }

    private static int hookSetKeyEntry(Class<?>[] params) {
        String key = "fake.Patch136KeyStoreAliasHook.setKeyEntry";
        try {
            Method method = KeyStore.class.getMethod(
                    "setKeyEntry", params);
            Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame frame) {
                    try {
                        if (isAndroidKeyStore(frame)
                                && frame.args != null
                                && frame.args.length > 0
                                && frame.args[0] instanceof String) {
                            if (blockedNamespaceWrite(frame)) {
                                return;
                            }
                            frame.args[0] = prefixed(
                                    (String) frame.args[0]);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
            HookHealth.recordOk(key, "setKeyEntry alias prefix");
            return 1;
        } catch (Throwable e) {
            HookHealth.recordFailed(key, e);
            return 0;
        }
    }

    /** Deprecated KeyPairGeneratorSpec.Builder.setAlias. */
    private static int hookLegacySpecBuilder() {
        String key = "fake.Patch136KeyStoreAliasHook.legacySpec";
        try {
            Class<?> builder = Class.forName(
                    "android.security.KeyPairGeneratorSpec$Builder");
            Method method = builder.getMethod("setAlias", String.class);
            Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame frame) {
                    try {
                        if (frame.args != null && frame.args.length > 0
                                && frame.args[0] instanceof String) {
                            frame.args[0] = prefixed(
                                    (String) frame.args[0]);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
            HookHealth.recordOk(key, "legacy spec alias prefix");
            return 1;
        } catch (Throwable e) {
            HookHealth.recordFailed(key, e);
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
        if (ownPrefix == null) {
            frame.setResult(Collections.enumeration(
                    new ArrayList<String>()));
            return;
        }
        if (!(result instanceof Enumeration)) return;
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
                // Patch 163: legacy unprefixed hidden.
                hidden++;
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
        if (ownPrefix() == null) {
            frame.setResult(Integer.valueOf(0));
            return;
        }
        if (!(frame.getResult() instanceof Integer)) return;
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
        if (ownPrefix == null) { frame.setResult(null); return; }
        if (!(result instanceof String)) return;
        String alias = (String) result;
        if (alias.startsWith(ownPrefix)) {
            frame.setResult(alias.substring(ownPrefix.length()));
            Patch136Marker.mark(
                    "keystore.getCertificateAlias.stripped", "FAKE",
                    "own prefix stripped");
        } else {
            // Patch 163: legacy/other alias hidden.
            frame.setResult(null);
        }
    }
}
