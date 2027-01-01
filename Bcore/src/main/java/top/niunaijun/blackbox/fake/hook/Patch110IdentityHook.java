package top.niunaijun.blackbox.fake.hook;

import android.content.Context;
import android.content.pm.FeatureInfo;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Point;
import android.graphics.Rect;
import android.util.DisplayMetrics;
import android.view.Display;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import top.canyie.pine.Pine;
import top.canyie.pine.callback.MethodHook;
import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.app.HookHealth;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Patch 110 (safe fingerprint hooks), items 1, 3 and the
 * system-feature half of item 4. Every hook here is fail-open:
 * any failure leaves the previous (real) behaviour in place and
 * never breaks app open, calls or video. Values resolve at CALL
 * time from VirtualUserSettings (the profile is not loaded yet
 * when install() runs in handleBindApplication — Patch 86 lesson).
 *
 * Item 1 — screen consistency. IDisplayManagerProxy already fakes
 * DisplayInfo from the profile preset, but Resources /
 * Configuration / Display / WindowManager read paths could still
 * report the real panel (and a user preset could contradict the
 * profile model: 1440x3200 preset vs Pixel 7a 1080x2400 panel vs
 * real 720x1612). All paths now read
 * VirtualUserSettings.effectiveScreen*(), which corrects a set
 * preset to the profile model's panel and preserves the System
 * default opt-out (no preset = no fake anywhere). Density
 * relationships stay internally consistent: density = dpi/160,
 * scaledDensity keeps the real fontScale, xdpi = ydpi = dpi,
 * Configuration dp sizes are px/density. A window whose aspect
 * ratio is far from the panel ratio (split-screen / multi-window)
 * is NOT stretched to full-panel pixels: its pixel size is scaled
 * by the density ratio instead, which preserves its dp size and
 * therefore its layout.
 *
 * Item 3 — App Set ID / FCM token / Analytics app_instance_id,
 * same Pine pattern as GAID (P71) and FID (P72): guest-dex
 * classes resolved through the guest ClassLoader, ClassNotFound
 * = SKIPPED, values deterministic per profile (see
 * VirtualUserSettings Patch 110 derivations). The FCM token is
 * format-valid but was never issued by Firebase: an app that
 * registers it with its server will not receive pushes on it.
 * That is the documented cost of a per-profile token (the real
 * token is a cross-clone correlator); foreground call/video
 * paths do not use it.
 *
 * Item 4 (feature half) — PackageManager.hasSystemFeature /
 * getSystemAvailableFeatures: only model-discriminating features
 * are overridden (VirtualUserSettings.systemFeatureOverride);
 * everything else passes through real.
 */
public final class Patch110IdentityHook {
    private static final String TAG = "Patch110IdentityHook";

    private static volatile boolean sInstalled;

    // One audit line per API per process (these are hot paths;
    // HookAudit dedups file lines but LiveTrace does not).
    private static volatile boolean sScreenAudited;
    private static volatile boolean sFeatureAudited;

    private Patch110IdentityHook() {
    }

    private static ClassLoader sGuestLoader;

    /**
     * Install all Patch 110 hooks. Never throws. Framework
     * hooks install once; guest-dex hooks (AppSet/FCM/
     * Analytics) re-run and re-record when a reused slot
     * process binds a different guest loader, so their
     * HookHealth rows never keep the previous guest's
     * status (stale SKIPPED passing an unhooked guest, or
     * stale FAILED blocking a normal one).
     */
    public static synchronized void install(ClassLoader guestLoader) {
        if (!sInstalled) {
            sInstalled = true;
            hookScreenPaths();
            hookSystemFeatures();
        }
        if (guestLoader != null && guestLoader == sGuestLoader) {
            return;
        }
        sGuestLoader = guestLoader;
        hookAppSetId(guestLoader);
        hookFcmToken(guestLoader);
        hookAnalyticsInstanceId(guestLoader);
    }

    // ------------------------------------------------------------------
    // Item 1: screen metrics consistency
    // ------------------------------------------------------------------

    /** {width, height, dpi} profile screen, any element may be null; null = no fake. */
    private static Integer[] profileScreen() {
        try {
            Integer w = VirtualUserSettings.effectiveScreenWidth();
            Integer h = VirtualUserSettings.effectiveScreenHeight();
            Integer dpi = VirtualUserSettings.effectiveScreenDensityDpi();
            if (w == null && h == null && dpi == null) {
                return null;
            }
            return new Integer[]{w, h, dpi};
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void auditScreenOnce(String api, Integer[] screen) {
        if (sScreenAudited) {
            return;
        }
        sScreenAudited = true;
        try {
            HookAudit.recordPine(api, "PROFILE",
                    screen[0] + "x" + screen[1] + "@" + screen[2] + "dpi");
        } catch (Throwable ignored) {
        }
    }

    /**
     * Rewrite a DisplayMetrics copy to the profile screen.
     * {@code real} supplies orientation, fontScale and the
     * multi-window aspect check. Returns the rewritten copy, or
     * null when there is nothing to fake.
     */
    private static DisplayMetrics fakeMetrics(DisplayMetrics real) {
        Integer[] screen = profileScreen();
        if (screen == null || real == null) {
            return null;
        }
        DisplayMetrics out = new DisplayMetrics();
        out.setTo(real);
        boolean landscape = real.widthPixels > real.heightPixels;
        Integer w = landscape ? screen[1] : screen[0];
        Integer h = landscape ? screen[0] : screen[1];
        Integer dpi = screen[2];
        float realDensity = real.density > 0 ? real.density : 1.0f;
        float fontScale = real.scaledDensity > 0
                ? real.scaledDensity / realDensity : 1.0f;
        if (dpi != null && dpi.intValue() > 0) {
            out.densityDpi = dpi.intValue();
            out.density = dpi.intValue() / 160.0f;
            out.scaledDensity = out.density * fontScale;
            out.xdpi = dpi.intValue();
            out.ydpi = dpi.intValue();
        }
        if (w != null && h != null && w.intValue() > 0 && h.intValue() > 0) {
            if (aspectClose(real.widthPixels, real.heightPixels,
                    w.intValue(), h.intValue())) {
                out.widthPixels = w.intValue();
                out.heightPixels = h.intValue();
            } else if (dpi != null && dpi.intValue() > 0) {
                // Multi-window: scale pixels by the density ratio
                // so the dp size (and layout) is unchanged.
                float ratio = out.density / realDensity;
                out.widthPixels = Math.round(real.widthPixels * ratio);
                out.heightPixels = Math.round(real.heightPixels * ratio);
            }
        } else {
            if (w != null && w.intValue() > 0) {
                out.widthPixels = w.intValue();
            }
            if (h != null && h.intValue() > 0) {
                out.heightPixels = h.intValue();
            }
        }
        auditScreenOnce("Pine.Resources.getDisplayMetrics", screen);
        return out;
    }

    /** True when two sizes have aspect ratios within 8% (full-screen vs split). */
    private static boolean aspectClose(int aw, int ah, int bw, int bh) {
        if (aw <= 0 || ah <= 0 || bw <= 0 || bh <= 0) {
            return true;
        }
        double ra = (double) aw / (double) ah;
        double rb = (double) bw / (double) bh;
        return Math.abs(ra - rb) / rb < 0.08;
    }

    private static void hookScreenPaths() {
        // Resources.getDisplayMetrics()
        try {
            Method method = Resources.class.getMethod("getDisplayMetrics");
            Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        Object result = callFrame.getResult();
                        if (result instanceof DisplayMetrics) {
                            DisplayMetrics fake =
                                    fakeMetrics((DisplayMetrics) result);
                            if (fake != null) {
                                callFrame.setResult(fake);
                            }
                        }
                    } catch (Throwable ignored) {
                        // Fail-open: real metrics stand.
                    }
                }
            });
            HookHealth.recordOk("fake.ScreenMetrics",
                    "Pine hooks installed on Resources/Display/WindowMetrics paths "
                            + "(values resolve at call time; no preset = real screen)");
        } catch (Throwable e) {
            Slog.e(TAG, "hook Resources.getDisplayMetrics failed", e);
            HookHealth.recordFailed("fake.ScreenMetrics", e);
        }
        // Resources.getConfiguration()
        try {
            Method method = Resources.class.getMethod("getConfiguration");
            Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        Object result = callFrame.getResult();
                        if (!(result instanceof Configuration)) {
                            return;
                        }
                        Integer[] screen = profileScreen();
                        if (screen == null) {
                            return;
                        }
                        Configuration config = (Configuration) result;
                        boolean landscape = config.orientation
                                == Configuration.ORIENTATION_LANDSCAPE;
                        Integer w = landscape ? screen[1] : screen[0];
                        Integer h = landscape ? screen[0] : screen[1];
                        Integer dpi = screen[2];
                        if (dpi != null && dpi.intValue() > 0) {
                            config.densityDpi = dpi.intValue();
                            if (w != null && h != null
                                    && w.intValue() > 0 && h.intValue() > 0
                                    && aspectClose(config.screenWidthDp,
                                            config.screenHeightDp,
                                            w.intValue(), h.intValue())) {
                                float density = dpi.intValue() / 160.0f;
                                config.screenWidthDp =
                                        Math.round(w.intValue() / density);
                                config.screenHeightDp =
                                        Math.round(h.intValue() / density);
                                config.smallestScreenWidthDp = Math.min(
                                        config.screenWidthDp,
                                        config.screenHeightDp);
                            }
                        }
                        auditScreenOnce("Pine.Resources.getConfiguration",
                                screen);
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "hook Resources.getConfiguration failed", e);
        }
        // Display.getRealMetrics / getMetrics (out-param rewrite)
        hookDisplayMetricsMethod("getRealMetrics");
        hookDisplayMetricsMethod("getMetrics");
        // Display.getSize / getRealSize (Point out-param)
        hookDisplaySizeMethod("getSize");
        hookDisplaySizeMethod("getRealSize");
        // Display.getWidth / getHeight (deprecated, still read by SDKs)
        hookDisplayDimensionMethod("getWidth", true);
        hookDisplayDimensionMethod("getHeight", false);
        // WindowManager.getCurrentWindowMetrics / getMaximumWindowMetrics
        // (API 30+, hidden impl class — reflection only, absent = skip)
        hookWindowMetricsMethod("getCurrentWindowMetrics");
        hookWindowMetricsMethod("getMaximumWindowMetrics");
    }

    private static void hookDisplayMetricsMethod(final String name) {
        try {
            Method method = Display.class.getMethod(name, DisplayMetrics.class);
            Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        Object[] args = callFrame.args;
                        if (args == null || args.length == 0
                                || !(args[0] instanceof DisplayMetrics)) {
                            return;
                        }
                        DisplayMetrics out = (DisplayMetrics) args[0];
                        DisplayMetrics fake = fakeMetrics(out);
                        if (fake != null) {
                            out.setTo(fake);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "hook Display." + name + " failed", e);
        }
    }

    private static void hookDisplaySizeMethod(final String name) {
        try {
            Method method = Display.class.getMethod(name, Point.class);
            Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        Object[] args = callFrame.args;
                        if (args == null || args.length == 0
                                || !(args[0] instanceof Point)) {
                            return;
                        }
                        Integer[] screen = profileScreen();
                        if (screen == null || screen[0] == null
                                || screen[1] == null) {
                            return;
                        }
                        Point point = (Point) args[0];
                        boolean landscape = point.x > point.y;
                        int w = landscape ? screen[1].intValue()
                                : screen[0].intValue();
                        int h = landscape ? screen[0].intValue()
                                : screen[1].intValue();
                        if (aspectClose(point.x, point.y, w, h)) {
                            point.x = w;
                            point.y = h;
                            auditScreenOnce("Pine.Display." + name, screen);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "hook Display." + name + " failed", e);
        }
    }

    private static void hookDisplayDimensionMethod(final String name,
            final boolean width) {
        try {
            Method method = Display.class.getMethod(name);
            Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        Integer[] screen = profileScreen();
                        if (screen == null) {
                            return;
                        }
                        boolean landscape = false;
                        if (callFrame.thisObject instanceof Display) {
                            int rotation = ((Display) callFrame.thisObject)
                                    .getRotation();
                            landscape = rotation == android.view.Surface.ROTATION_90
                                    || rotation == android.view.Surface.ROTATION_270;
                        }
                        Integer value = (width != landscape)
                                ? screen[0] : screen[1];
                        Object result = callFrame.getResult();
                        if (value != null && result instanceof Integer) {
                            callFrame.setResult(value);
                            auditScreenOnce("Pine.Display." + name, screen);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "hook Display." + name + " failed", e);
        }
    }

    private static void hookWindowMetricsMethod(final String name) {
        try {
            Class<?> impl = Class.forName("android.view.WindowManagerImpl");
            Method method = impl.getMethod(name);
            Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        Object result = callFrame.getResult();
                        if (result == null) {
                            return;
                        }
                        Integer[] screen = profileScreen();
                        if (screen == null) {
                            return;
                        }
                        // WindowMetrics.mBounds (Rect) and, on
                        // API 34+, mDensity (float). Hidden fields,
                        // each guarded: a missing field is skipped.
                        try {
                            Field boundsField = result.getClass()
                                    .getDeclaredField("mBounds");
                            boundsField.setAccessible(true);
                            Object boundsObj = boundsField.get(result);
                            if (boundsObj instanceof Rect
                                    && screen[0] != null && screen[1] != null) {
                                Rect bounds = (Rect) boundsObj;
                                boolean landscape =
                                        bounds.width() > bounds.height();
                                int w = landscape ? screen[1].intValue()
                                        : screen[0].intValue();
                                int h = landscape ? screen[0].intValue()
                                        : screen[1].intValue();
                                if (aspectClose(bounds.width(),
                                        bounds.height(), w, h)) {
                                    bounds.set(0, 0, w, h);
                                }
                            }
                        } catch (Throwable ignored) {
                        }
                        try {
                            if (screen[2] != null
                                    && screen[2].intValue() > 0) {
                                Field densityField = result.getClass()
                                        .getDeclaredField("mDensity");
                                densityField.setAccessible(true);
                                densityField.setFloat(result,
                                        screen[2].intValue() / 160.0f);
                            }
                        } catch (Throwable ignored) {
                            // mDensity exists only on API 34+.
                        }
                        auditScreenOnce("Pine.WindowManager." + name, screen);
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable e) {
            // API < 30 or impl moved: the other paths still cover.
            Slog.e(TAG, "hook WindowManager." + name + " skipped/failed", e);
        }
    }

    // ------------------------------------------------------------------
    // Item 4 (feature half): system feature list
    // ------------------------------------------------------------------

    private static void auditFeatureOnce(String detail) {
        if (sFeatureAudited) {
            return;
        }
        sFeatureAudited = true;
        try {
            HookAudit.recordPine("Pine.PackageManager.hasSystemFeature",
                    "PROFILE", detail);
        } catch (Throwable ignored) {
        }
    }

    private static void hookSystemFeatures() {
        final Class<?> pmClass;
        try {
            pmClass = Class.forName("android.app.ApplicationPackageManager");
        } catch (Throwable e) {
            HookHealth.recordFailed("fake.SystemFeatures", e);
            return;
        }
        MethodHook hasFeatureHook = new MethodHook() {
            @Override
            public void afterCall(Pine.CallFrame callFrame) {
                try {
                    Object[] args = callFrame.args;
                    if (args == null || args.length == 0
                            || !(args[0] instanceof String)) {
                        return;
                    }
                    Boolean override = VirtualUserSettings
                            .systemFeatureOverride((String) args[0]);
                    if (override != null) {
                        callFrame.setResult(override);
                        auditFeatureOnce(args[0] + "=" + override);
                    }
                } catch (Throwable ignored) {
                }
            }
        };
        boolean any = false;
        try {
            Pine.hook(pmClass.getMethod("hasSystemFeature", String.class),
                    hasFeatureHook);
            any = true;
        } catch (Throwable e) {
            Slog.e(TAG, "hook hasSystemFeature(String) failed", e);
        }
        try {
            Pine.hook(pmClass.getMethod("hasSystemFeature",
                    String.class, int.class), hasFeatureHook);
            any = true;
        } catch (Throwable e) {
            // hasSystemFeature(String,int) is API 24+; absence is fine.
            Slog.e(TAG, "hook hasSystemFeature(String,int) failed", e);
        }
        try {
            Pine.hook(pmClass.getMethod("getSystemAvailableFeatures"),
                    new MethodHook() {
                        @Override
                        public void afterCall(Pine.CallFrame callFrame) {
                            try {
                                Object result = callFrame.getResult();
                                if (!(result instanceof FeatureInfo[])) {
                                    return;
                                }
                                FeatureInfo[] rebuilt = rebuildFeatureList(
                                        (FeatureInfo[]) result);
                                if (rebuilt != null) {
                                    callFrame.setResult(rebuilt);
                                    auditFeatureOnce("list rebuilt, "
                                            + rebuilt.length + " features");
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    });
            any = true;
        } catch (Throwable e) {
            Slog.e(TAG, "hook getSystemAvailableFeatures failed", e);
        }
        if (any) {
            HookHealth.recordOk("fake.SystemFeatures",
                    "Pine hooks installed on ApplicationPackageManager feature "
                            + "paths (discriminating features only, rest real)");
        } else {
            HookHealth.recordSkipped("fake.SystemFeatures",
                    "no ApplicationPackageManager feature method could be hooked");
        }
    }

    /**
     * Real feature list with discriminating features corrected to
     * the profile model. Null when the model is unknown (no
     * opinion — real list stands) or nothing changed.
     */
    private static FeatureInfo[] rebuildFeatureList(FeatureInfo[] real) {
        String[] discriminating = VirtualUserSettings.discriminatingFeatures();
        Set<String> discriminatingSet = new HashSet<String>();
        for (int i = 0; i < discriminating.length; i++) {
            discriminatingSet.add(discriminating[i]);
        }
        // Unknown model check: any override null means no opinion.
        if (VirtualUserSettings.systemFeatureOverride(discriminating[0])
                == null) {
            return null;
        }
        List<FeatureInfo> out = new ArrayList<FeatureInfo>();
        Set<String> present = new HashSet<String>();
        for (int i = 0; i < real.length; i++) {
            FeatureInfo info = real[i];
            if (info == null) {
                continue;
            }
            if (info.name != null && discriminatingSet.contains(info.name)) {
                Boolean override =
                        VirtualUserSettings.systemFeatureOverride(info.name);
                if (override != null && !override.booleanValue()) {
                    continue; // profile model lacks it: drop
                }
                present.add(info.name);
            }
            out.add(info);
        }
        for (int i = 0; i < discriminating.length; i++) {
            String name = discriminating[i];
            Boolean override = VirtualUserSettings.systemFeatureOverride(name);
            if (override != null && override.booleanValue()
                    && !present.contains(name)) {
                FeatureInfo info = new FeatureInfo();
                info.name = name;
                info.reqGlEsVersion = 0;
                out.add(info);
            }
        }
        return out.toArray(new FeatureInfo[out.size()]);
    }

    // ------------------------------------------------------------------
    // Item 3: App Set ID / FCM token / Analytics app_instance_id
    // ------------------------------------------------------------------

    private static ClassLoader guestOrHost(ClassLoader guestLoader) {
        return guestLoader != null ? guestLoader
                : Patch110IdentityHook.class.getClassLoader();
    }

    /**
     * Already-completed Task carrying {@code value}, built from the
     * guest's own play-services-tasks classes (same construction as
     * Patch 72's FID task; duplicated small on purpose so this file
     * does not reach into BActivityThread privates).
     */
    private static Object completedTask(ClassLoader loader, Object value)
            throws Exception {
        Throwable failure = null;
        try {
            Class<?> tasksClass = Class.forName(
                    "com.google.android.gms.tasks.Tasks", false, loader);
            Method forResult = tasksClass.getMethod("forResult", Object.class);
            Object task = forResult.invoke(null, value);
            if (task != null) {
                return task;
            }
        } catch (Throwable e) {
            failure = e;
        }
        try {
            Class<?> tcsClass = Class.forName(
                    "com.google.android.gms.tasks.TaskCompletionSource",
                    false, loader);
            Constructor<?> ctor = tcsClass.getConstructor();
            Object tcs = ctor.newInstance();
            tcsClass.getMethod("setResult", Object.class).invoke(tcs, value);
            Object task = tcsClass.getMethod("getTask").invoke(tcs);
            if (task == null) {
                throw new IllegalStateException("getTask() returned null");
            }
            return task;
        } catch (Throwable e) {
            throw new IllegalStateException(
                    "cannot build completed Task: " + failure + "; " + e);
        }
    }

    private static void hookAppSetId(ClassLoader guestLoader) {
        final ClassLoader loader = guestOrHost(guestLoader);
        try {
            Class<?> appSetClass = Class.forName(
                    "com.google.android.gms.appset.AppSet", false, loader);
            final Class<?> clientClass = Class.forName(
                    "com.google.android.gms.appset.AppSetIdClient",
                    false, loader);
            final Class<?> infoClass = Class.forName(
                    "com.google.android.gms.appset.AppSetIdInfo",
                    false, loader);
            Method getClient = appSetClass.getMethod("getClient", Context.class);
            MethodHook appSetHook207 = new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    try {
                        Object client = Proxy.newProxyInstance(loader,
                                new Class<?>[]{clientClass},
                                new InvocationHandler() {
                                    @Override
                                    public Object invoke(Object proxy,
                                            Method method, Object[] args)
                                            throws Throwable {
                                        if ("getAppSetIdInfo".equals(
                                                method.getName())) {
                                            Object info = Proxy
                                                    .newProxyInstance(loader,
                                                            new Class<?>[]{
                                                                    infoClass},
                                                            new InvocationHandler() {
                                                                @Override
                                                                public Object invoke(
                                                                        Object p,
                                                                        Method m,
                                                                        Object[] a) {
                                                                    if ("getId".equals(m.getName())) {
                                                                        return VirtualUserSettings.effectiveAppSetId();
                                                                    }
                                                                    if ("getScope".equals(m.getName())) {
                                                                        // SCOPE_APP = 1
                                                                        return Integer.valueOf(1);
                                                                    }
                                                                    return defaultValue(m);
                                                                }
                                                            });
                                            return completedTask(loader, info);
                                        }
                                        return defaultValue(method);
                                    }
                                });
                        callFrame.setResult(client);
                        HookAudit.recordPine("Pine.AppSet.getClient",
                                "PROFILE", "appset id served (scope=app)");
                        Patch126Marker.mark("Patch207Fix16.AppSet",
                                "PROFILE", "client served");
                    } catch (Throwable e) {
                        // Patch207Fix16: fail closed. The old
                        // fail-open let the original getClient
                        // run and hand out the real AppSet ID.
                        // Null is the broken-path answer; this
                        // path only runs when proxy creation
                        // already failed.
                        Slog.e(TAG, "AppSet hook call failed", e);
                        callFrame.setResult(null);
                        Patch126Marker.mark("Patch207Fix16.AppSet",
                                "EMPTY", "proxy failed, null client");
                    }
                }
            };
            Pine.hook(getClient, appSetHook207);
            // Patch207Fix16: getClient(Activity) overload was
            // unhooked and returned the real client/ID.
            try {
                Method getClientActivity = appSetClass.getMethod(
                        "getClient", android.app.Activity.class);
                Pine.hook(getClientActivity, appSetHook207);
            } catch (NoSuchMethodException ignored) {
                // Overload absent in this GMS version.
            }
            HookHealth.recordOk("fake.AppSetIdHook",
                    "Pine hook installed on AppSet.getClient "
                            + "(per-profile UUID, scope=app, GMS never called)");
        } catch (ClassNotFoundException e) {
            HookHealth.recordSkipped("fake.AppSetIdHook",
                    "AppSet not bundled in this app: " + e.getMessage());
        } catch (Throwable e) {
            Slog.e(TAG, "cannot hook AppSet.getClient", e);
            HookHealth.recordFailed("fake.AppSetIdHook", e);
        }
    }

    private static Object defaultValue(Method method) {
        Class<?> type = method.getReturnType();
        if (type == boolean.class) {
            return Boolean.FALSE;
        }
        if (type == int.class) {
            return Integer.valueOf(0);
        }
        if (type == long.class) {
            return Long.valueOf(0L);
        }
        if (type == short.class) {
            return Short.valueOf((short) 0);
        }
        if (type == byte.class) {
            return Byte.valueOf((byte) 0);
        }
        if (type == char.class) {
            return Character.valueOf('\0');
        }
        if (type == float.class) {
            return Float.valueOf(0f);
        }
        if (type == double.class) {
            return Double.valueOf(0d);
        }
        if ("toString".equals(method.getName())) {
            return "Patch110Proxy";
        }
        if ("hashCode".equals(method.getName())) {
            return Integer.valueOf(110);
        }
        return null;
    }


    // Patch211: Mako (log 2027-01-01 20:24, Patch210 build)
    // bundles FirebaseMessaging/FirebaseAnalytics classes but
    // NO declared getToken/blockingGetToken/getAppInstanceId
    // in the hierarchy - Patch209 exact-name search threw
    // NoSuchMethodException (hookFirebase209:797 in log),
    // FAILED, gate blocked. The method names are renamed
    // (obfuscated Firebase build). Fix: enumerate ALL
    // declared methods, marker-list their names/signatures
    // (Patch211.FirebaseMethods, no values), and hook every
    // token/instance-id variant identified by, in order:
    //  (a) exact known name, any visibility/params (209);
    //  (b) name containing token / instanceid hint;
    //  (c) obfuscated signature: non-static, no-arg, returns
    //      Task<String> (generic return type preserved);
    //  (d) raw Task no-arg only when it is the ONLY such
    //      method (ambiguous raw Task methods, e.g.
    //      deleteToken Task<Void> erased, are NOT guessed).
    // Patch212 (user rule): NO SKIPPED when the class is
    // present. Either a candidate is hooked and serves the
    // profile value, or FAILED is recorded and the gate
    // blocks the clone before guest code runs (fake.*
    // any-FAILED rule). Ambiguous raw-Task sets also block
    // rather than guess. Only a wholly absent class (app
    // bundles no such Firebase/GMS API at all, so no token
    // path exists through it) records SKIPPED, with a
    // Patch212.FirebaseAbsent marker. Any candidate whose
    // hook install fails also = FAILED, even if another
    // candidate hooked (an unhooked path could leak).
    private static String sig211(Method m211) {
        StringBuilder sb211 = new StringBuilder(m211.getName());
        sb211.append('(');
        Class<?>[] p211 = m211.getParameterTypes();
        for (int i211 = 0; i211 < p211.length; i211++) {
            if (i211 > 0) {
                sb211.append(',');
            }
            sb211.append(p211[i211].getSimpleName());
        }
        sb211.append("):")
                .append(m211.getReturnType().getSimpleName());
        try {
            String g211 = String.valueOf(m211.getGenericReturnType());
            if (g211.contains("<")) {
                sb211.append('<')
                        .append(g211.substring(g211.indexOf('<') + 1,
                                g211.lastIndexOf('>'))
                                .replace("java.lang.", ""))
                        .append('>');
            }
        } catch (Throwable ignored) {
        }
        return sb211.toString();
    }

    private static boolean isTaskString211(Method m211) {
        if (!"com.google.android.gms.tasks.Task".equals(
                m211.getReturnType().getName())) {
            return false;
        }
        try {
            java.lang.reflect.Type g211 = m211.getGenericReturnType();
            return g211 instanceof java.lang.reflect.ParameterizedType
                    && String.valueOf(g211).contains("java.lang.String");
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void hookFirebase211(ClassLoader loader,
            String className211, String healthKey211,
            String auditName211, final boolean token211,
            String... names211) {
        try {
            Class<?> cls211 = Class.forName(className211, false, loader);
            java.util.List<Method> all211 =
                    new java.util.ArrayList<>();
            java.util.Set<String> seen211 =
                    new java.util.HashSet<>();
            for (Class<?> c211 = cls211; c211 != null
                    && c211 != Object.class;
                    c211 = c211.getSuperclass()) {
                for (Method m211 : c211.getDeclaredMethods()) {
                    if (seen211.add(sig211(m211))) {
                        all211.add(m211);
                    }
                }
            }
            // Evidence marker: every declared method name +
            // signature, chunked to fit marker preview.
            String simple211 = cls211.getSimpleName();
            StringBuilder chunk211 = new StringBuilder(simple211);
            chunk211.append(" methods:");
            for (Method m211 : all211) {
                String s211 = " " + sig211(m211);
                if (chunk211.length() + s211.length() > 110) {
                    Patch126Marker.mark("Patch211.FirebaseMethods",
                            "BY_DESIGN", chunk211.toString());
                    chunk211 = new StringBuilder(simple211);
                    chunk211.append(" methods+:");
                }
                chunk211.append(s211);
            }
            Patch126Marker.mark("Patch211.FirebaseMethods",
                    "BY_DESIGN", chunk211.toString());

            java.util.List<Method> found211 =
                    new java.util.ArrayList<>();
            java.util.List<Method> rawTask211 =
                    new java.util.ArrayList<>();
            for (Method m211 : all211) {
                if (java.lang.reflect.Modifier.isAbstract(
                        m211.getModifiers())
                        || m211.isSynthetic() || m211.isBridge()) {
                    continue;
                }
                String n211 = m211.getName();
                String low211 = n211.toLowerCase(
                        java.util.Locale.ROOT);
                boolean exact211 = false;
                for (String want211 : names211) {
                    if (want211.equals(n211)) {
                        exact211 = true;
                    }
                }
                boolean hint211 = token211
                        ? low211.contains("token")
                        : (low211.contains("instanceid")
                                || low211.contains("appinstance"));
                // Patch212: deleteToken-style Task<Void> is not
                // a value path; serving it a String task would
                // be a type lie. Exclude from candidates.
                if (hint211 && !exact211) {
                    try {
                        String gen212 = String.valueOf(
                                m211.getGenericReturnType());
                        if (gen212.contains("java.lang.Void")) {
                            hint211 = false;
                        }
                    } catch (Throwable ignored) {
                    }
                }
                boolean sigCand211 =
                        !java.lang.reflect.Modifier.isStatic(
                                m211.getModifiers())
                        && m211.getParameterTypes().length == 0
                        && isTaskString211(m211);
                // Patch213: log evidence FirebaseMessaging
                // a():String b():Task<Void> f():String -
                // Patch212 hooked sole raw Task b() (the
                // deleteToken shape, wrong). Renamed token
                // getter is a no-arg String method (a/f;
                // one may be sender-id - profile token
                // there is the lesser leak vs real token).
                // Hook ALL no-arg String declared methods
                // (except toString) with the profile value;
                // same for Analytics String candidates
                // (getFirebaseInstanceId and renamed kin).
                boolean stringCand213 =
                        m211.getParameterTypes().length == 0
                        && m211.getReturnType() == String.class
                        && !"toString".equals(n211);
                if (stringCand213) {
                    Patch126Marker.mark(
                            "Patch213.FirebaseStringGetter",
                            "PROFILE", simple211 + " "
                                    + sig211(m211)
                                    + " -> profile value");
                }
                if (exact211 || hint211 || sigCand211
                        || stringCand213) {
                    if (!found211.contains(m211)) {
                        found211.add(m211);
                    }
                } else if (!java.lang.reflect.Modifier.isStatic(
                                m211.getModifiers())
                        && m211.getParameterTypes().length == 0
                        && "com.google.android.gms.tasks.Task".equals(
                                m211.getReturnType().getName())
                        // Patch213: Task<Void> (deleteToken
                        // shape) is never a value candidate.
                        && !String.valueOf(
                                m211.getGenericReturnType())
                                .contains("java.lang.Void")) {
                    rawTask211.add(m211);
                }
            }
            if (found211.isEmpty() && rawTask211.size() == 1) {
                found211.add(rawTask211.get(0));
            }
            if (found211.isEmpty()) {
                // Patch212: present but unhooked = FAILED,
                // gate blocks. Never SKIPPED, never real.
                Patch126Marker.mark("Patch212.FirebaseBlocked",
                        "EMPTY", healthKey211 + " present, no"
                                + " candidate among " + all211.size()
                                + " declared, rawTaskNoArg="
                                + rawTask211.size()
                                + " - gate will block");
                HookHealth.recordFailed(healthKey211,
                        new IllegalStateException(className211
                                + " present but no token/id"
                                + " candidate hooked among "
                                + all211.size() + " declared"
                                + " (Patch211.FirebaseMethods list),"
                                + " rawTaskNoArg=" + rawTask211.size()
                                + " - Patch212 no-SKIPPED rule"));
                return;
            }
            StringBuilder hooked211 = new StringBuilder();
            Throwable lastFail211 = null;
            for (final Method m211 : found211) {
                try {
                    Pine.hook(m211, new MethodHook() {
                        @Override
                        public void beforeCall(
                                Pine.CallFrame callFrame) {
                            try {
                                String value211 = token211
                                        ? VirtualUserSettings
                                                .effectiveFcmToken()
                                        : VirtualUserSettings
                                                .effectiveAnalyticsAppInstanceId();
                                Class<?> rt211 = m211.getReturnType();
                                if (rt211 == String.class) {
                                    callFrame.setResult(value211);
                                } else if (rt211 == void.class) {
                                    callFrame.setResult(null);
                                } else if (rt211.isPrimitive()) {
                                    callFrame.setResult(
                                            defaultValue(m211));
                                } else {
                                    callFrame.setResult(completedTask(
                                            loader, value211));
                                }
                                HookAudit.recordPine(auditName211,
                                        "PROFILE",
                                        "profile value via "
                                                + m211.getName());
                            } catch (Throwable e) {
                                Slog.e(TAG, "Patch211 firebase hook"
                                        + " call failed", e);
                                try {
                                    callFrame.setResult(
                                            m211.getReturnType()
                                                    == String.class
                                                    ? "" : null);
                                } catch (Throwable ignored) {
                                }
                            }
                        }
                    });
                    hooked211.append(sig211(m211)).append(' ');
                } catch (Throwable e) {
                    lastFail211 = e;
                    Slog.e(TAG, "Patch211 cannot hook "
                            + sig211(m211), e);
                }
            }
            if (hooked211.length() == 0 || lastFail211 != null) {
                // Patch212: partial hook = FAILED. One hooked
                // path does not excuse an unhooked one.
                throw lastFail211 != null ? lastFail211
                        : new IllegalStateException(
                                "no candidate hooked");
            }
            Patch126Marker.mark("Patch211.Firebase", "PROFILE",
                    healthKey211 + " hooked " + hooked211);
            HookHealth.recordOk(healthKey211,
                    "Pine hook installed on " + className211
                            + " " + hooked211
                            + "(per-profile value)");
        } catch (ClassNotFoundException e) {
            Patch126Marker.mark("Patch212.FirebaseAbsent",
                    "EMPTY", healthKey211 + " class absent: "
                            + className211);
            HookHealth.recordSkipped(healthKey211,
                    className211 + " not bundled in this app: "
                            + e.getMessage());
        } catch (Throwable e) {
            Slog.e(TAG, "cannot hook " + className211, e);
            HookHealth.recordFailed(healthKey211, e);
        }
    }

    private static void hookFcmToken(ClassLoader guestLoader) {
        final ClassLoader loader = guestOrHost(guestLoader);
        hookFirebase211(loader,
                "com.google.firebase.messaging.FirebaseMessaging",
                "fake.FcmTokenHook",
                "Pine.FirebaseMessaging.getToken", true,
                "getToken", "blockingGetToken");
        // Legacy FirebaseInstanceId, same enumeration (211):
        // present-but-no-method now records SKIPPED instead
        // of nothing (stale/missing key).
        hookFirebase211(loader,
                "com.google.firebase.iid.FirebaseInstanceId",
                "fake.FcmTokenLegacyHook",
                "Pine.FirebaseInstanceId.getToken", true,
                "getToken");
        // Patch212: GMS InstanceID direct token path
        // (getToken(senderId, scope[, Bundle]) -> String).
        // Present-but-unhooked = FAILED/gate block, same rule.
        hookFirebase211(loader,
                "com.google.android.gms.iid.InstanceID",
                "fake.GmsInstanceIdTokenHook",
                "Pine.InstanceID.getToken", true,
                "getToken");
    }

    private static void hookAnalyticsInstanceId(ClassLoader guestLoader) {
        final ClassLoader loader = guestOrHost(guestLoader);
        hookFirebase211(loader,
                "com.google.firebase.analytics.FirebaseAnalytics",
                "fake.AnalyticsInstanceIdHook",
                "Pine.FirebaseAnalytics.getAppInstanceId", false,
                "getAppInstanceId", "getFirebaseInstanceId");
        // Patch212: AppMeasurement is the delegate under
        // FirebaseAnalytics.getAppInstanceId; hook it too so
        // a direct call cannot bypass the profile value.
        hookFirebase211(loader,
                "com.google.android.gms.measurement.AppMeasurement",
                "fake.AppMeasurementInstanceIdHook",
                "Pine.AppMeasurement.getAppInstanceId", false,
                "getAppInstanceId", "getFirebaseInstanceId");
    }
}
