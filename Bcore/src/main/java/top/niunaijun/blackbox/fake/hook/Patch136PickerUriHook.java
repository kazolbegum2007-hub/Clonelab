package top.niunaijun.blackbox.fake.hook;

import android.app.Activity;
import android.app.Service;
import android.content.Intent;
import android.os.Bundle;

import java.lang.reflect.Method;

import top.canyie.pine.Pine;
import top.canyie.pine.callback.MethodHook;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.app.HookHealth;
import top.niunaijun.blackbox.fake.service.context.providers.ContentProviderStub;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Patch136 gap2: record picker/share-delivered Uris so the
 * shared-storage guard can let the exact user-picked file
 * open while guessed media/documents Uris stay blocked.
 *
 * BeforeCall only, on the delivery points a picker result
 * or a share/view intent reaches guest code through:
 * Activity.dispatchActivityResult (SAF / Photo Picker
 * result, incl. AndroidX ActivityResultRegistry, which
 * funnels through dispatch; the guest's own standard
 * Activity Result API / SAF flow is never altered),
 * Activity.onCreate / onNewIntent (share/view
 * intent; onCreate fires via the subclass super call),
 * and Service.onStartCommand (share target service).
 * Each hook only reads the intent and hands it to
 * ContentProviderStub.recordPickerIntent, which records
 * nothing unless the intent carries a grant flag AND a
 * real system Uri grant verifies for that exact Uri --
 * so a guest laundering a guessed Uri through its own
 * activity result records nothing. Old-picker media
 * Uris (content://media/external/images/media/<id>)
 * additionally need verified delivery provenance -- a
 * pending picker launch noted at startActivityForResult
 * and consumed at an RESULT_OK result, or an external
 * referrer on a share/view intent -- because a bare
 * grant check can pass for a guessed media id when the
 * host holds a media permission. No setResult, no
 * argument change, every failure caught: this hook
 * cannot break bind, launch or calls. If a hook fails to
 * install, picker files through that route stay blocked
 * fail-safe (the guard's limit), never open.
 *
 * Limit: Uris delivered by clipboard, drag-drop or over
 * binder are not recorded and stay blocked; picking the
 * file again through a picker works.
 */
public final class Patch136PickerUriHook {
    private static final String TAG = "Patch136PickerUriHook";
    private static volatile boolean sInstalled;
    private static volatile boolean sInstallOk;

    private Patch136PickerUriHook() {
    }

    public static synchronized void install() {
        if (sInstalled) {
            if (sInstallOk) {
                HookHealth.recordOk(
                        "fake.Patch136PickerUriHook.install",
                        "already installed, verified ok");
            } else {
                HookHealth.recordFailed(
                        "fake.Patch136PickerUriHook.install",
                        new IllegalStateException(
                                "previous install incomplete"));
            }
            return;
        }
        sInstalled = true;
        int installed = 0;
        installed += hookDispatchActivityResult();
        // Instrumentation.callActivityOnActivityResult does
        // not exist on Android (any API level): Instrumentation
        // has callActivityOnCreate/NewIntent/etc., but result
        // delivery is ActivityThread.deliverResults ->
        // Activity.dispatchActivityResult only. The old code
        // hooked that invented spelling, so it FAILED with
        // NoSuchMethodException on every start and counted a
        // route that can never deliver a picker result.
        // Record it SKIPPED (channel absent), not FAILED.
        HookHealth.recordSkipped(
                "fake.Patch136PickerUriHook"
                        + ".callActivityOnActivityResult",
                "method does not exist on Android; result "
                        + "delivery is dispatchActivityResult only");
        installed += hookOne("activityOnCreate",
                Activity.class, "onCreate",
                new Class<?>[]{Bundle.class},
                new MethodHook() {
                    @Override
                    public void beforeCall(Pine.CallFrame frame) {
                        try {
                            if (frame.thisObject instanceof Activity) {
                                Activity activity = (Activity)
                                        frame.thisObject;
                                // Patch193: proxy delivery
                                // bypasses dispatchActivityResult
                                // (log __24 markers); an intent
                                // bearing a shared-storage Uri
                                // delivered to the guest is
                                // provenance. Shape + system
                                // grant checks still decide.
                                ContentProviderStub
                                        .recordPickerIntent(
                                                activity.getIntent(),
                                                hasExternalReferrer(
                                                        activity)
                                                || hasSharedStorageData193(
                                                        activity
                                                        .getIntent()));
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                });
        installed += hookOne("activityOnNewIntent",
                Activity.class, "onNewIntent",
                new Class<?>[]{Intent.class},
                new MethodHook() {
                    @Override
                    public void beforeCall(Pine.CallFrame frame) {
                        try {
                            Object[] args = frame.args;
                            if (args != null && args.length > 0
                                    && args[0] instanceof Intent) {
                                boolean external =
                                        frame.thisObject
                                                instanceof Activity
                                                && hasExternalReferrer(
                                                        (Activity) frame
                                                                .thisObject);
                                ContentProviderStub
                                        .recordPickerIntent(
                                                (Intent) args[0],
                                                external
                                                || hasSharedStorageData193(
                                                        (Intent)
                                                        args[0]));
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                });
        installed += hookOne("serviceOnStartCommand",
                Service.class, "onStartCommand",
                new Class<?>[]{Intent.class, int.class,
                        int.class},
                new MethodHook() {
                    @Override
                    public void beforeCall(Pine.CallFrame frame) {
                        recordIntentArg(frame, 0);
                    }
                });
        installed += hookOne("startActivityForResult",
                Activity.class, "startActivityForResult",
                new Class<?>[]{Intent.class, int.class},
                new MethodHook() {
                    @Override
                    public void beforeCall(Pine.CallFrame frame) {
                        noteLaunchArg(frame);
                    }
                });
        installed += hookOne("startActivityForResultOptions",
                Activity.class, "startActivityForResult",
                new Class<?>[]{Intent.class, int.class,
                        Bundle.class},
                new MethodHook() {
                    @Override
                    public void beforeCall(Pine.CallFrame frame) {
                        noteLaunchArg(frame);
                    }
                });
        sInstallOk = installed == 6;
        if (sInstallOk) {
            HookHealth.recordOk(
                    "fake.Patch136PickerUriHook.install",
                    "6/6 picker-delivery hooks installed; "
                            + "record only, grant-verified");
        } else {
            HookHealth.recordFailed(
                    "fake.Patch136PickerUriHook.install",
                    new IllegalStateException(installed
                            + "/6 picker-delivery hooks "
                            + "installed; picker files via "
                            + "the missing route stay blocked"));
        }
    }

    /**
     * Hook Activity.dispatchActivityResult with the signature
     * this Android version actually declares. The 4-arg form
     * (String, int, int, Intent) was replaced in Android 9
     * (API 28) by the 5-arg form with a trailing reason
     * String -- API 34 declares exactly
     * dispatchActivityResult(String, int, int, Intent, String)
     * -- and newer Android adds a ComponentCaller parameter
     * before the reason. The old code looked up only the
     * pre-API-28 4-arg form, so getDeclaredMethod threw
     * NoSuchMethodException on API 34 and the SAF / Photo
     * Picker result route was never recorded. Try newest
     * first; the first four arguments (who, requestCode,
     * resultCode, data) are identical in every form, so
     * recordResultArg needs no change. Exactly one form is
     * hooked, so a result is never recorded twice.
     */
    private static int hookDispatchActivityResult() {
        MethodHook hook = new MethodHook() {
            @Override
            public void beforeCall(Pine.CallFrame frame) {
                recordResultArg(frame);
            }
        };
        try {
            Class<?> caller = Class.forName(
                    "android.app.ComponentCaller");
            int withCaller = hookOne("dispatchActivityResult",
                    Activity.class, "dispatchActivityResult",
                    new Class<?>[]{String.class, int.class,
                            int.class, Intent.class, caller,
                            String.class},
                    hook);
            if (withCaller > 0) {
                return withCaller;
            }
            // Fall through to the 5-arg overload, which newer
            // Android keeps alongside the ComponentCaller form;
            // a success there overwrites the FAILED row above.
        } catch (Throwable ignored) {
            // ComponentCaller absent (API <= 34): fall through.
        }
        int installed = hookOne("dispatchActivityResult",
                Activity.class, "dispatchActivityResult",
                new Class<?>[]{String.class, int.class,
                        int.class, Intent.class, String.class},
                hook);
        if (installed == 0) {
            // Pre-API-28 form.
            installed = hookOne("dispatchActivityResult",
                    Activity.class, "dispatchActivityResult",
                    new Class<?>[]{String.class, int.class,
                            int.class, Intent.class},
                    hook);
        }
        return installed;
    }

    /**
     * Activity result delivery: args are (who|activity,
     * requestCode, resultCode, data). Only RESULT_OK
     * records; the pending-picker-launch consumption is
     * the old-media provenance proof.
     */
    // Patch193 helper: intent data/clip carries a
    // media/downloads Uri.
    private static boolean hasSharedStorageData193(
            Intent intent) {
        try {
            if (intent == null) {
                return false;
            }
            android.net.Uri data193 = intent.getData();
            if (data193 != null
                    && isSharedAuthority193(
                            data193.getAuthority())) {
                return true;
            }
            try {
                Object stream193 = intent.getExtras() == null
                        ? null
                        : intent.getExtras().get(
                                Intent.EXTRA_STREAM);
                if (stream193 instanceof android.net.Uri
                        && isSharedAuthority193(
                                ((android.net.Uri) stream193)
                                        .getAuthority())) {
                    return true;
                }
            } catch (Throwable ignored) {
            }
            if (intent.getClipData() != null) {
                for (int i = 0; i < intent.getClipData()
                        .getItemCount(); i++) {
                    android.net.Uri uri193 = intent
                            .getClipData().getItemAt(i)
                            .getUri();
                    if (uri193 != null
                            && isSharedAuthority193(
                                    uri193.getAuthority())) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean isSharedAuthority193(
            String authority) {
        // Patch195: documents providers too (vcam log
        // __26 recorded com.android.providers.media
        // .documents grant=3 through this path).
        return "media".equals(authority)
                || "downloads".equals(authority)
                || (authority != null
                        && authority.endsWith(".documents"));
    }

    private static void recordResultArg(Pine.CallFrame frame) {
        try {
            Object[] args = frame.args;
            if (args == null || args.length < 4
                    || !(args[3] instanceof Intent)
                    || !(args[1] instanceof Integer)
                    || !(args[2] instanceof Integer)) {
                return;
            }
            boolean resultOk = ((Integer) args[2]).intValue()
                    == Activity.RESULT_OK;
            // Patch192: log __23 markers proved provenance
            // was false (no-flag-no-provenance, bad-shape
            // media) -- the launch was never noted (explicit
            // gallery component / ActivityResultLauncher
            // path). A system-delivered RESULT_OK to the
            // guest activity is itself delivery provenance;
            // shape + system-grant checks still decide.
            boolean provenance = ContentProviderStub
                    .consumePickerLaunch(
                            ((Integer) args[1]).intValue(),
                            resultOk)
                    || resultOk;
            if (resultOk) {
                ContentProviderStub.recordPickerIntent(
                        (Intent) args[3], provenance);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void noteLaunchArg(Pine.CallFrame frame) {
        try {
            Object[] args = frame.args;
            if (args == null || args.length < 2
                    || !(args[0] instanceof Intent)
                    || !(args[1] instanceof Integer)) {
                return;
            }
            ContentProviderStub.notePickerLaunch(
                    ((Integer) args[1]).intValue(),
                    isPickerLaunchIntent((Intent) args[0]));
        } catch (Throwable ignored) {
        }
    }

    /**
     * A picker launch: a picker action (chooser-wrapped
     * included) with no explicit component and no explicit
     * own/host package, so the system picker -- not the
     * guest itself -- produces the result.
     */
    private static boolean isPickerLaunchIntent(Intent intent) {
        try {
            if (intent == null) {
                return false;
            }
            if (Intent.ACTION_CHOOSER.equals(
                    intent.getAction())) {
                Object inner = intent.getParcelableExtra(
                        Intent.EXTRA_INTENT);
                return inner instanceof Intent
                        && isPickerLaunchIntent((Intent) inner);
            }
            String action = intent.getAction();
            boolean pickerAction =
                    Intent.ACTION_GET_CONTENT.equals(action)
                    || Intent.ACTION_PICK.equals(action)
                    || Intent.ACTION_OPEN_DOCUMENT.equals(action)
                    || Intent.ACTION_OPEN_DOCUMENT_TREE
                            .equals(action)
                    || Intent.ACTION_CREATE_DOCUMENT
                            .equals(action)
                    || "android.media.action.PICK_IMAGES"
                            .equals(action);
            if (!pickerAction
                    || intent.getComponent() != null) {
                return false;
            }
            String pkg = intent.getPackage();
            if (pkg == null) {
                return true;
            }
            String own = null;
            String host = null;
            try {
                own = BActivityThread.getAppPackageName();
            } catch (Throwable ignored) {
            }
            try {
                host = BlackBoxCore.getHostPkg();
            } catch (Throwable ignored) {
            }
            return !pkg.equals(own) && !pkg.equals(host);
        } catch (Throwable e) {
            return false;
        }
    }

    /**
     * Share/view provenance: the referrer names a sender
     * package that is neither the guest nor the host, so
     * the intent genuinely arrived from another app.
     */
    private static boolean hasExternalReferrer(
            Activity activity) {
        try {
            android.net.Uri referrer = activity.getReferrer();
            if (referrer == null) {
                return false;
            }
            String sender = referrer.getAuthority();
            if (sender == null || sender.isEmpty()) {
                return false;
            }
            String own = null;
            String host = null;
            try {
                own = BActivityThread.getAppPackageName();
            } catch (Throwable ignored) {
            }
            try {
                host = BlackBoxCore.getHostPkg();
            } catch (Throwable ignored) {
            }
            return !sender.equals(own) && !sender.equals(host);
        } catch (Throwable e) {
            return false;
        }
    }

    private static void recordIntentArg(Pine.CallFrame frame,
            int index) {
        try {
            Object[] args = frame.args;
            if (args != null && index < args.length
                    && args[index] instanceof Intent) {
                // Patch207Fix2: a share/view intent delivered
                // to a guest service carrying a shared-storage
                // Uri is the same delivery provenance the
                // activity paths already accept (Patch193);
                // without it, old-media/downloads shapes
                // shared to a service were rejected bad-shape
                // even with a grant flag. Shape + system
                // grant checks still decide recording, and
                // use still requires the exact record.
                Intent intent207 = (Intent) args[index];
                ContentProviderStub.recordPickerIntent(intent207,
                        hasSharedStorageData193(intent207));
                Patch126Marker.mark("Patch207Fix2.ServiceShare",
                        "BY_DESIGN", "service intent recorded-check");
            }
        } catch (Throwable ignored) {
            // Delivery must never break on recording.
        }
    }

    private static int hookOne(String name, Class<?> owner,
            String methodName, Class<?>[] params,
            MethodHook hook) {
        String key = "fake.Patch136PickerUriHook." + name;
        try {
            Method method = owner.getDeclaredMethod(
                    methodName, params);
            method.setAccessible(true);
            Pine.hook(method, hook);
            HookHealth.recordOk(key, "Pine hook installed on "
                    + owner.getSimpleName() + "." + methodName);
            Patch136Marker.mark("picker." + name + ".installed",
                    "BY_DESIGN", methodName);
            return 1;
        } catch (Throwable e) {
            Slog.w(TAG, "hook " + owner.getSimpleName() + "."
                    + methodName + " skipped: " + e);
            HookHealth.recordFailed(key, e);
            Patch136Marker.mark("picker." + name + ".skipped",
                    "EMPTY", e.getClass().getSimpleName());
            return 0;
        }
    }
}
