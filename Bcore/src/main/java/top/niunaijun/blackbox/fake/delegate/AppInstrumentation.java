package top.niunaijun.blackbox.fake.delegate;

import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.util.Log;

import java.lang.reflect.Field;

import black.android.app.BRActivity;
import black.android.app.BRActivityThread;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.HookManager;
import top.niunaijun.blackbox.fake.hook.IInjectHook;
import top.niunaijun.blackbox.fake.hook.Patch126Marker;
import top.niunaijun.blackbox.fake.hook.Patch210MarkerHook;
import top.niunaijun.blackbox.fake.hook.WebViewClientWrapper;
import top.niunaijun.blackbox.fake.service.HCallbackProxy;
import top.niunaijun.blackbox.fake.service.IActivityClientProxy;
import top.niunaijun.blackbox.utils.HackAppUtils;
import top.niunaijun.blackbox.utils.compat.ActivityCompat;
import top.niunaijun.blackbox.utils.compat.ActivityManagerCompat;
import top.niunaijun.blackbox.utils.compat.ContextCompat;

public final class AppInstrumentation extends BaseInstrumentationDelegate implements IInjectHook {

    private static final String TAG = AppInstrumentation.class.getSimpleName();

    private static AppInstrumentation sAppInstrumentation;

    public static AppInstrumentation get() {
        if (sAppInstrumentation == null) {
            synchronized (AppInstrumentation.class) {
                if (sAppInstrumentation == null) {
                    sAppInstrumentation = new AppInstrumentation();
                }
            }
        }
        return sAppInstrumentation;
    }

    public AppInstrumentation() {
    }

    @Override
    public void injectHook() {
        try {
            Instrumentation mInstrumentation = getCurrInstrumentation();
            if (mInstrumentation == this || checkInstrumentation(mInstrumentation))
                return;
            mBaseInstrumentation = (Instrumentation) mInstrumentation;
            BRActivityThread.get(BlackBoxCore.mainThread())._set_mInstrumentation(this);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private Instrumentation getCurrInstrumentation() {
        Object currentActivityThread = BlackBoxCore.mainThread();
        return BRActivityThread.get(currentActivityThread).mInstrumentation();
    }

    @Override
    public boolean isBadEnv() {
        return !checkInstrumentation(getCurrInstrumentation());
    }

    private boolean checkInstrumentation(Instrumentation instrumentation) {
        if (instrumentation instanceof AppInstrumentation) {
            return true;
        }
        Class<?> clazz = instrumentation.getClass();
        if (Instrumentation.class.equals(clazz)) {
            return false;
        }
        do {
            assert clazz != null;
            Field[] fields = clazz.getDeclaredFields();
            for (Field field : fields) {
                if (Instrumentation.class.isAssignableFrom(field.getType())) {
                    field.setAccessible(true);
                    try {
                        Object obj = field.get(instrumentation);
                        if ((obj instanceof AppInstrumentation)) {
                            return true;
                        }
                    } catch (Exception e) {
                        return false;
                    }
                }
            }
            clazz = clazz.getSuperclass();
        } while (!Instrumentation.class.equals(clazz));
        return false;
    }

    private void checkHCallback() {
        HookManager.get().checkEnv(HCallbackProxy.class);
    }

    private void checkActivity(Activity activity) {
        Log.d(TAG, "callActivityOnCreate: " + activity.getClass().getName());
        HackAppUtils.enableQQLogOutput(activity.getPackageName(), activity.getClassLoader());
        checkHCallback();
        HookManager.get().checkEnv(IActivityClientProxy.class);
        ActivityInfo info = BRActivity.get(activity).mActivityInfo();
        ContextCompat.fix(activity);
        ActivityCompat.fix(activity);
        if (info.theme != 0) {
            activity.getTheme().applyStyle(info.theme, true);
        }
        ActivityManagerCompat.setActivityOrientation(activity, info.screenOrientation);
    }

    @Override
    public Application newApplication(ClassLoader cl, String className, Context context) throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        ContextCompat.fix(context);
        // Patch210 markers only: packer wrapper class + exit hooks
        // installed before guest Application is created.
        Patch126Marker.mark("Patch210.AppClass", "BY_DESIGN",
                String.valueOf(className));
        Patch210MarkerHook.install210();
        BActivityThread.currentActivityThread().loadXposed(context);
        return super.newApplication(cl, className, context);
    }

    // Patch262: log-only. Why does the GMS screen stay empty?
    private static void probeApiActivity262(Activity activity) {
        String name = activity.getClass().getName();
        if (!name.endsWith(".GoogleApiActivity") && !name.endsWith(".SignInActivity")) {
            return;
        }
        try {
            Intent intent = activity.getIntent();
            Bundle extras = intent == null ? null : intent.getExtras();
            StringBuilder out = new StringBuilder(name.substring(name.lastIndexOf('.') + 1));
            if (extras != null) {
                extras.setClassLoader(activity.getClassLoader());
                for (String key : extras.keySet()) {
                    Object value = extras.get(key);
                    out.append(' ').append(key);
                    // Numbers and flags only: no account data.
                    if (value instanceof Number || value instanceof Boolean) {
                        out.append('=').append(value);
                    }
                }
            }
            Patch126Marker.mark("Patch262.Screen", "BY_DESIGN", out.toString());
        } catch (Throwable t) {
            Patch126Marker.mark("Patch262.Screen", "BY_DESIGN",
                    "probe failed " + t.getClass().getSimpleName());
        }
    }

    // Patch254: SignInHubActivity.onCreate throws NPE when its launch
    // Intent has no action. Log what arrived, and if the action is
    // missing hand it the library's own NO_IMPL action so that it
    // returns a failed sign-in result instead of killing the clone.
    private static void guardSignIn254(Activity activity) {
        if (!"com.google.android.gms.auth.api.signin.internal.SignInHubActivity"
                .equals(activity.getClass().getName())) {
            return;
        }
        try {
            Intent intent = activity.getIntent();
            if (intent == null) {
                intent = new Intent();
                activity.setIntent(intent);
            }
            intent.setExtrasClassLoader(activity.getClassLoader());
            boolean hasAction = intent.getAction() != null;
            Log.e("Patch254", "Patch254.SignIn action=" + intent.getAction()
                    + " config=" + intent.hasExtra("config")
                    + " caller=" + (activity.getCallingActivity() != null));
            // Patch256: logcat lines can be lost; the Hook audit is exported.
            Patch126Marker.mark("Patch256.SignInHub", "BY_DESIGN",
                    "action=" + intent.getAction());
            if ("com.google.android.gms.auth.NO_IMPL".equals(intent.getAction())) {
                probeGms258(activity);
            }
            if (!hasAction) {
                intent.setAction("com.google.android.gms.auth.NO_IMPL");
                Log.e("Patch254", "Patch254.SignIn guarded");
            }
        } catch (Throwable t) {
            Log.e("Patch254", "Patch254.SignIn guard failed: " + t.getClass().getName());
        }
    }

    // Patch258: log-only. Why did the app's SDK reject the clone's GMS?
    private static void probeGms258(Activity a) {
        String avail;
        try {
            Class<?> c = a.getClassLoader().loadClass(
                    "com.google.android.gms.common.GoogleApiAvailabilityLight");
            Object api = c.getMethod("getInstance").invoke(null);
            avail = String.valueOf(c.getMethod("isGooglePlayServicesAvailable",
                    Context.class, int.class).invoke(api, a, 12451000));
        } catch (Throwable t) {
            avail = t.getClass().getSimpleName();
        }
        String gms;
        try {
            android.content.pm.PackageInfo pi = a.getPackageManager()
                    .getPackageInfo("com.google.android.gms", 64);
            gms = "en=" + (pi.applicationInfo != null && pi.applicationInfo.enabled)
                    + " sig=" + (pi.signatures == null ? 0 : pi.signatures.length)
                    + " ver=" + pi.versionCode;
        } catch (Throwable t) {
            gms = "gms=" + t.getClass().getSimpleName();
        }
        String meta;
        try {
            android.os.Bundle md = a.getPackageManager()
                    .getApplicationInfo(a.getPackageName(), 128).metaData;
            meta = String.valueOf(md != null
                    && md.containsKey("com.google.android.gms.version"));
        } catch (Throwable t) {
            meta = t.getClass().getSimpleName();
        }
        Patch126Marker.mark("Patch258.Gms", "BY_DESIGN",
                "avail=" + avail + " " + gms + " meta=" + meta);
    }

    @Override
    public void callActivityOnCreate(Activity activity, Bundle icicle, PersistableBundle persistentState) {
        Patch126Marker.mark("Patch209.Activity", "BY_DESIGN",
                "create-start " + activity.getClass().getName());
        checkActivity(activity);
        guardSignIn254(activity);
        probeApiActivity262(activity);
        probeAddAccount266(activity, "in");
        super.callActivityOnCreate(activity, icicle, persistentState);
        Patch126Marker.mark("Patch209.Activity", "BY_DESIGN",
                "create-done " + activity.getClass().getName());
    }

    @Override
    public void callActivityOnCreate(Activity activity, Bundle icicle) {
        Patch126Marker.mark("Patch209.Activity", "BY_DESIGN",
                "create-start " + activity.getClass().getName());
        checkActivity(activity);
        guardSignIn254(activity);
        probeApiActivity262(activity);
        probeAddAccount266(activity, "in");
        super.callActivityOnCreate(activity, icicle);
        Patch126Marker.mark("Patch209.Activity", "BY_DESIGN",
                "create-done " + activity.getClass().getName());
    }

    @Override
    public void callActivityOnResume(Activity activity) {
        Patch126Marker.mark("Patch209.Activity", "BY_DESIGN",
                "resume-start " + activity.getClass().getName());
        super.callActivityOnResume(activity);
        Patch126Marker.mark("Patch209.Activity", "BY_DESIGN",
                "resume-done " + activity.getClass().getName());
    }

    // Patch266: log-only. What the add-account screens were started
    // with, and what they return when they finish. Never throws.
    private static boolean isAddAccount266(Activity activity) {
        return activity.getClass().getName()
                .startsWith("com.google.android.gms.auth.uiflows.addaccount.");
    }

    private static void probeAddAccount266(Activity activity, String stage) {
        try {
            if (!isAddAccount266(activity)) {
                return;
            }
            String name = activity.getClass().getSimpleName();
            Intent intent;
            String prefix = "Patch266." + name + "." + stage;
            if ("in".equals(stage)) {
                intent = activity.getIntent();
            } else {
                Field code = Activity.class.getDeclaredField("mResultCode");
                code.setAccessible(true);
                Field data = Activity.class.getDeclaredField("mResultData");
                data.setAccessible(true);
                Patch126Marker.mark(prefix + ".resultCode", "BY_DESIGN",
                        "resultCode=" + code.get(activity));
                intent = (Intent) data.get(activity);
            }
            if (intent == null) {
                Patch126Marker.mark(prefix + ".intent", "BY_DESIGN", "null");
                return;
            }
            Patch126Marker.mark(prefix + ".intent", "BY_DESIGN",
                    "action=" + intent.getAction());
            Bundle extras = intent.getExtras();
            if (extras != null) {
                extras.setClassLoader(activity.getClassLoader());
                dumpExtras266(prefix, extras, 0);
            }
        } catch (Throwable e) {
            Patch126Marker.mark("Patch266.ProbeFail." + stage, "ERROR",
                    String.valueOf(e));
        }
    }

    private static void dumpExtras266(String prefix, Bundle extras, int depth) {
        int written = 0;
        for (String key : extras.keySet()) {
            if (++written > 30) {
                return;
            }
            try {
                Object value = extras.get(key);
                if (value instanceof Bundle && depth < 2) {
                    ((Bundle) value).setClassLoader(extras.getClassLoader());
                    dumpExtras266(prefix + "." + key, (Bundle) value, depth + 1);
                    continue;
                }
                Patch126Marker.mark(prefix + "." + key, "BY_DESIGN",
                        describe266(key, value));
            } catch (Throwable e) {
                Patch126Marker.mark(prefix + "." + key, "BY_DESIGN",
                        "unreadable " + e.getClass().getSimpleName());
            }
        }
    }

    // Numbers and booleans print. Text prints only for error-like
    // keys; anything else (account, token, URL) is type+length.
    private static String describe266(String key, Object value) {
        if (value == null) {
            return "null";
        }
        String lower = key.toLowerCase(java.util.Locale.US);
        boolean secret = lower.contains("token") || lower.contains("password")
                || lower.contains("cookie") || lower.contains("account")
                || lower.contains("email");
        if (!secret && (value instanceof Number || value instanceof Boolean)) {
            return String.valueOf(value);
        }
        if (!secret && (value instanceof CharSequence || value instanceof Enum)) {
            String text = String.valueOf(value);
            boolean errorKey = lower.contains("error") || lower.contains("status")
                    || lower.contains("reason") || lower.contains("code")
                    || lower.contains("message");
            if (errorKey && text.indexOf('@') < 0 && text.length() <= 100) {
                return text;
            }
            return "text len=" + text.length();
        }
        return "type=" + value.getClass().getName();
    }

    // Patch225: flush WebView cookies after the guest's
    // own onPause/onStop returns (its login writes for this
    // foreground session are done), before the process can
    // be background-killed with cookies only in memory.
    // Gated inside on WebView use in this process; the
    // super call (guest lifecycle + callbacks) is first
    // and its exceptions propagate unchanged.
    @Override
    public void callActivityOnPause(Activity activity) {
        try {
            super.callActivityOnPause(activity);
            if (activity.isFinishing()) {
                probeAddAccount266(activity, "out");
            }
        } finally {
            WebViewClientWrapper.flushCookies225("Pause");
        }
    }

    @Override
    public void callActivityOnStop(Activity activity) {
        try {
            super.callActivityOnStop(activity);
        } finally {
            WebViewClientWrapper.flushCookies225("Stop");
        }
    }

    @Override
    public void callApplicationOnCreate(Application app) {
        checkHCallback();
        Patch210MarkerHook.install210();
        Patch126Marker.mark("Patch210.AppOnCreate", "BY_DESIGN",
                "start " + app.getClass().getName());
        super.callApplicationOnCreate(app);
        Patch126Marker.mark("Patch210.AppOnCreate", "BY_DESIGN",
                "done " + app.getClass().getName());
    }

    public Activity newActivity(ClassLoader cl, String className, Intent intent) throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        try {
            return super.newActivity(cl, className, intent);
        } catch (ClassNotFoundException e) {
            return mBaseInstrumentation.newActivity(cl, className, intent);
        }
    }
}
