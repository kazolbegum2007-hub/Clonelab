package top.niunaijun.blackbox.fake.service;

import android.content.ClipData;
import android.os.IBinder;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;

/**
 * Clipboard (Patch 21, Audit 7 S5-D2): before this proxy the clone and
 * the host shared one clipboard in both directions — anything the user
 * copied on the phone (passwords, OTPs, addresses) was readable by any
 * clone, and anything a clone copied leaked onto the host clipboard.
 *
 * This proxy is a per-virtual-user IN-MEMORY clipboard. It starts EMPTY
 * for every virtual user and never touches the host clipboard: no hook
 * below ever calls method.invoke(who, args), so the real
 * IClipboard service is never reached from a clone process. Copy/paste
 * therefore works between apps of the SAME virtual user and is invisible
 * to the host and to every other virtual user.
 *
 * The Stub is reached by plain reflection: the android-mirror
 * IClipboard carries no Stub accessor, so no BR accessor exists for
 * it — the same pattern Patch 19's IBluetoothProxy uses. The real
 * class name (android.content.IClipboard$Stub) is stable across
 * Android versions. Hooks match by method name only and ignore args,
 * so the AIDL shape differences across API levels (extra
 * attributionTag/deviceId params on newer releases) do not matter.
 *
 * Listener methods are no-ops by design (the task's "empty stub"
 * option): listeners are never registered with the host service, so
 * no change callback is ever delivered. An app therefore does not get
 * a callback for its own copy — acceptable for a clipboard that only
 * ever holds that same virtual user's clips.
 */
public class IClipboardProxy extends BinderInvocationStub {

    /**
     * The virtual clipboard, keyed by virtual user id. A clone process
     * belongs to exactly one virtual user, but the key makes the
     * isolation explicit if a process is ever shared. Nothing is ever
     * seeded from the host clipboard: the map starts empty and only
     * setPrimaryClip() adds to it.
     */
    private static final Map<Integer, ClipData> sClips = new ConcurrentHashMap<>();

    private static int currentUserId() {
        return BActivityThread.getUserId();
    }

    private static ClipData getClip() {
        return sClips.get(currentUserId());
    }

    public IClipboardProxy() {
        super(BRServiceManager.get().getService("clipboard"));
    }

    @Override
    protected Object getWho() {
        try {
            IBinder binder = BRServiceManager.get().getService("clipboard");
            Class<?> stub = Class.forName("android.content.IClipboard$Stub");
            Method asInterface = stub.getMethod("asInterface", IBinder.class);
            return asInterface.invoke(null, binder);
        } catch (Throwable e) {
            return null;
        }
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService("clipboard");
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @ProxyMethod("getPrimaryClip")
    public static class GetPrimaryClip extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // The calling virtual user's own clip, or null when it never
            // copied anything — never the host clipboard.
            return getClip();
        }
    }

    @ProxyMethod("getPrimaryClipDescription")
    public static class GetPrimaryClipDescription extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // The description (label / MIME types) is derived from our
            // own stored clip only; an empty clipboard has no
            // description. Left unhooked this would have described the
            // host's clip.
            ClipData clip = getClip();
            return clip == null ? null : clip.getDescription();
        }
    }

    @ProxyMethod("hasPrimaryClip")
    public static class HasPrimaryClip extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return getClip() != null;
        }
    }

    @ProxyMethod("hasClipboardText")
    public static class HasClipboardText extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Derived from our own stored clip only; unhooked this would
            // have reported whether the HOST clipboard holds text.
            ClipData clip = getClip();
            if (clip == null) {
                return false;
            }
            for (int i = 0; i < clip.getItemCount(); i++) {
                if (clip.getItemAt(i).getText() != null) {
                    return true;
                }
            }
            return false;
        }
    }

    @ProxyMethod("setPrimaryClip")
    public static class SetPrimaryClip extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Stored in memory for the calling virtual user only. The
            // ClipData is always args[0] on every AIDL shape. A null
            // clip clears instead of storing (ConcurrentHashMap rejects
            // null values).
            if (args != null && args.length > 0) {
                if (args[0] == null) {
                    sClips.remove(currentUserId());
                } else if (args[0] instanceof ClipData) {
                    sClips.put(currentUserId(), (ClipData) args[0]);
                }
            }
            return null;
        }
    }

    @ProxyMethod("setPrimaryClipAsPackage")
    public static class SetPrimaryClipAsPackage extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Same as setPrimaryClip (the clip is args[0]); the "source
            // package" only labels the clip and is not stored. Unhooked,
            // a caller holding SET_CLIP_SOURCE could have written the
            // host clipboard.
            if (args != null && args.length > 0) {
                if (args[0] == null) {
                    sClips.remove(currentUserId());
                } else if (args[0] instanceof ClipData) {
                    sClips.put(currentUserId(), (ClipData) args[0]);
                }
            }
            return null;
        }
    }

    @ProxyMethod("clearPrimaryClip")
    public static class ClearPrimaryClip extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            sClips.remove(currentUserId());
            return null;
        }
    }

    @ProxyMethod("addPrimaryClipChangedListener")
    public static class AddPrimaryClipChangedListener extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // No-op by design: the listener is never registered with the
            // host service, so no host-side change can ever call back
            // into the clone — and no callback is delivered for the
            // clone's own copies either (see class comment).
            return null;
        }
    }

    @ProxyMethod("removePrimaryClipChangedListener")
    public static class RemovePrimaryClipChangedListener extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // No-op: nothing was ever registered (see above).
            return null;
        }
    }

    @ProxyMethod("getPrimaryClipSource")
    public static class GetPrimaryClipSource extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // The return type changed across releases (int on API 34/35,
            // String — the source package — on API 36), so the safe
            // default is built from the method's own return type, the
            // way IBluetoothProxy builds its empty bonded-devices value.
            // Either shape means "no source" for our empty clipboard;
            // the value is only consulted when a clip exists.
            Class<?> returnType = method.getReturnType();
            if (returnType == String.class) {
                return null;
            }
            if (returnType == int.class || returnType == Integer.class) {
                return 0;
            }
            return null;
        }
    }

    @ProxyMethod("areClipboardAccessNotificationsEnabledForUser")
    public static class AreClipboardAccessNotificationsEnabledForUser extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // The platform default (toasts on clipboard access are on);
            // there is nothing to notify about for our empty clipboard.
            return true;
        }
    }

    @ProxyMethod("setClipboardAccessNotificationsEnabledForUser")
    public static class SetClipboardAccessNotificationsEnabledForUser extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // No-op: must not flip the HOST's notification setting.
            return null;
        }
    }
}
