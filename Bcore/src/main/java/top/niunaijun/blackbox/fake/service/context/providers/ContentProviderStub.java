package top.niunaijun.blackbox.fake.service.context.providers;

import android.content.ContentProviderResult;
import android.content.Intent;
import android.content.UriPermission;
import android.content.pm.PackageManager;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.IInterface;
import android.os.Process;

import java.lang.reflect.Method;

import black.android.content.BRAttributionSource;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.app.LiveTrace;
import top.niunaijun.blackbox.app.Patch126Profile;
import top.niunaijun.blackbox.fake.hook.ClassInvocationStub;
import top.niunaijun.blackbox.fake.hook.Patch126Marker;
import top.niunaijun.blackbox.utils.compat.BuildCompat;
import top.niunaijun.blackbox.utils.compat.ContextCompat;

/**
 * Created by Milk on 4/8/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class ContentProviderStub extends ClassInvocationStub implements BContentProvider {
    public static final String TAG = "ContentProviderStub";
    private IInterface mBase;
    private String mAppPkg;

    // Patch 83: the CALLER's own virtual uid (appId), passed in by
    // IActivityManagerProxy.GetContentProvider when the provider is
    // acquired. 0 = unknown — the ContentProviderDelegate instances
    // wrapping REAL system providers keep the old policy. The value
    // is the caller process's own BActivityThread.getBUid(), i.e.
    // the same appId the provider-side hook resolves per call
    // (NativeCore.getCallingUid -> getBUidByPid), so the two sides
    // agree on the actual caller — not the process starter
    // (callingBUid, Patch 82), which identified the wrong app
    // whenever the provider process was started by someone else.
    private int mCallerBUid;
    // Audit fix: provider authority, so call() (no Uri)
    // to an identity provider can fail closed.
    private String mAuthority;

    public IInterface wrapper(final IInterface contentProviderProxy, final String appPkg) {
        return wrapper(contentProviderProxy, appPkg, 0);
    }

    public IInterface wrapper(final IInterface contentProviderProxy, final String appPkg, final int callerBUid) {
        return wrapper(contentProviderProxy, appPkg, callerBUid, null);
    }

    public IInterface wrapper(final IInterface contentProviderProxy, final String appPkg, final int callerBUid, final String authority) {
        mAuthority = authority;
        mBase = contentProviderProxy;
        mAppPkg = appPkg;
        mCallerBUid = callerBUid;
        injectHook();
        return (IInterface) getProxyInvocation();
    }

    @Override
    protected Object getWho() {
        return mBase;
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {

    }

    @Override
    protected void onBindMethod() {

    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        if ("asBinder".equals(method.getName())) {
            // Patch 163 step 1: never hand the guest the real
            // provider binder (raw transact bypasses every
            // provider guard). Guest gets the wrapper binder
            // whose queryLocalInterface returns this sanitized
            // proxy; trusted server/main and the internal
            // acquireContentProviderClient frame keep real.
            return guestSafeBinderOrReal(proxy, method, args);
        }
        if (isGuestProcessForBinder()) {
            String plumbing = method.getName();
            if ("toString".equals(plumbing)
                    && (args == null || args.length == 0)) {
                return "CloneLabProxy{" + TAG + "}";
            }
            if ("hashCode".equals(plumbing)
                    && (args == null || args.length == 0)) {
                return System.identityHashCode(proxy);
            }
            if ("equals".equals(plumbing) && args != null
                    && args.length == 1) {
                return proxy == args[0];
            }
        }
        // Patch 40 (Diagnostics #18 LoginActivity crash): the old code
        // only inspected args[0] for an AttributionSource, but on
        // Android 11+ IContentProvider.call() is
        // call(callingPkg, attributionSource, method, arg, extras) —
        // args[0] is the callingPkg String, the AttributionSource is
        // args[1] (same position in query/insert/update/delete/
        // bulkInsert/openFile/getType). The old else-if branch could
        // therefore never fire for any provider method, the parcelled
        // source kept the virtual uid 10001 while the Binder calling
        // uid is the host uid 10764, and system_server threw
        // SecurityException ("Calling uid: 10764 doesn't match source
        // uid: 10001") on the first Meto launch. Scan ALL args.
        // Patch 126 item 1.26: OAID and GSF provider paths.
        // The GAID hook answers the profile GAID; these
        // provider routes must not hand back the host OAID,
        // GSF id or advertising id beside it.
        Object patch126Result = interceptPatch126Provider(
                method, args);
        if (patch126Result != null) {
            return patch126Result;
        }
        // Patch136 gap2: shared-storage guard -- query
        // empty, non-query fail-safe, picker-granted exact
        // Uri only passes (see sharedStorageGuard).
        Object sensitiveResult = sensitiveAuthorityGuard(
                method, args, mAuthority);
        if (sensitiveResult != SHARED_PASS) {
            return sensitiveResult;
        }
        Object mediaResult = sharedStorageGuard(
                method, args, mAuthority);
        if (mediaResult != SHARED_PASS) {
            return mediaResult;
        }
        boolean cloneIdentity = fixProviderArgs(args);
        try {
            Object result = method.invoke(mBase, args);
            traceProviderCall(method.getName(), args, true);
            if (cloneIdentity) {
                Patch126Marker.mark("Patch266.ProviderOk." + mAuthority,
                        "BY_DESIGN", method.getName() + " pkg=" + mAppPkg
                                + " uid=" + mCallerBUid);
            }
            return result;
        } catch (Throwable e) {
            traceProviderCall(method.getName(), args, false);
            // Fail open: a provider-call failure must NEVER crash the
            // app. The old rethrow of the invocation cause is what
            // killed LoginActivity on resume (ContentProviderStub
            // line 66 in the #18 stack). DeviceConfig reads get an
            // ("no settings found") and fall back to their default,
            // so the Activity resumes. The ERROR line is the proof.
            Throwable cause = e.getCause() == null ? e : e.getCause();
            HookAudit.recordPine("ContentProviderStub." + method.getName(),
                    "ERROR", String.valueOf(cause));
            Patch126Marker.mark("Patch266.ProviderFail." + mAuthority,
                    "ERROR", method.getName() + " clone=" + cloneIdentity
                            + " " + cause);
            return safeDefault(method);
        }
    }

    /**
     * Patch 51: log one provider call to Live Trace — MEASUREMENT
     * ONLY (nothing faked, nothing blocked). The interception point
     * is this stub (and SystemProviderStub, which calls this same
     * helper): ContentProviderDelegate wraps EVERY provider the clone
     * acquires — update() for newly acquired holders, init() for the
     * ones already in mProviderMap, IActivityManagerProxy for
     * content providers published by the app itself — so a
     * ContentResolver query/insert/update/delete/openFile from a
     * cloned app passes through here before reaching system_server.
     * There is no lower-risk point: hooking ContentResolver itself
     * would mean a new framework hooking mechanism, and the
     * ComponentResolver rewrite is still NOT_DONE.
     *
     * Logged: operation + URI authority + path ONLY — never row
     * contents, column values, selection args or file bytes. The
     * URI is found by scanning args for the first android.net.Uri
     * (position-independent: the layout differs by Android version,
     * same lesson as fixProviderArgs above). call() carries no Uri
     * at all (IContentProvider.call has no Uri parameter), so for
     * call the method name is logged instead, with authority "?".
     * source REAL = a shared-storage authority (the phone's shared
     * store — MediaStore, downloads, external-storage documents —
     * outside the virtual redirect, so a read there is a real-phone
     * read); BY_DESIGN = any other provider (the call passes
     * through unchanged). Sampled 1/sec per (operation, authority)
     * via LiveTrace.recordSampled — the value carries the last URI
     * + folded count, and the key set is bounded (operations x
     * authorities), so the sample map cannot grow with distinct
     * paths. Settings android_id / device-name intercepts in
     * SystemProviderStub return BEFORE this point, so they are not
     * double-logged here (they already have their PROFILE
     * HookAudit lines). Never throws — a logging failure must never
     * fail the provider call.
     */
    static void traceProviderCall(String op, Object[] args, boolean ok) {
        try {
            if (op == null || args == null) {
                return;
            }
            if (!isTracedOp(op)) {
                return;
            }
            Uri uri = firstUri(args);
            String authority;
            String value;
            if (uri == null) {
                // Only call() has no Uri — log its method name.
                if (!"call".equals(op)) {
                    return;
                }
                authority = "?";
                String callMethod = firstStringAfter(args, 0);
                value = "call" + (callMethod == null ? "" : " " + callMethod);
            } else {
                authority = uri.getAuthority();
                if (authority == null) {
                    return;
                }
                String path = uri.getPath();
                value = op + " content://" + authority + (path == null ? "" : path);
                if ("call".equals(op)) {
                    String callMethod = firstStringAfter(args, 0);
                    if (callMethod != null) {
                        value += " " + callMethod;
                    }
                }
            }
            String source = isSharedStorageAuthority(authority) ? "REAL" : "BY_DESIGN";
            LiveTrace.recordSampled("ContentProvider." + op, source, value, ok, "ok",
                    "ContentProvider." + op + "|" + authority);
        } catch (Throwable ignored) {
            // Never throw out of the trace path.
        }
    }

    /** Operations worth tracing. asBinder is filtered by the caller. */
    private static boolean isTracedOp(String op) {
        return "query".equals(op) || "insert".equals(op) || "update".equals(op)
                || "delete".equals(op) || "bulkInsert".equals(op)
                || "openFile".equals(op) || "openAssetFile".equals(op)
                || "call".equals(op) || "getType".equals(op)
                || "canonicalize".equals(op) || "uncanonicalize".equals(op)
                || "refresh".equals(op);
    }

    /**
     * Patch136 step2+6: a query on a shared-storage
     * authority (media, downloads, or one of the three
     * documents providers) answers an empty cursor and
     * never reaches the real provider, so the clone cannot
     * enumerate the phone's gallery/Downloads/documents
     * rows. Column names follow the requested projection
     * (alias after AS, table prefix stripped) so
     * position/name readers keep working; a null
     * projection gets the common columns for that
     * authority. Non-query operations are decided by
     * sharedStorageGuard (Patch136 gap2); this helper only
     * builds the empty query cursor. Returns null for
     * every other call.
     */
    static Object emptyMediaQuery(Method method, Object[] args) {
        if (method == null || !"query".equals(method.getName())
                || args == null) {
            return null;
        }
        int uriIndex = -1;
        Uri uri = null;
        for (int i = 0; i < args.length; i++) {
            if (args[i] instanceof Uri) {
                uriIndex = i;
                uri = (Uri) args[i];
                break;
            }
        }
        String authority = uri == null ? null
                : uri.getAuthority();
        if (authority == null
                || !isSharedStorageAuthority(
                        authority.toLowerCase(
                                java.util.Locale.US))) {
            return null;
        }
        boolean documents = authority.toLowerCase(
                java.util.Locale.US).endsWith(".documents");
        String[] projection = null;
        if (uriIndex + 1 < args.length
                && args[uriIndex + 1] instanceof String[]) {
            projection = (String[]) args[uriIndex + 1];
        }
        String[] columns;
        if (projection != null && projection.length > 0) {
            columns = new String[projection.length];
            for (int i = 0; i < projection.length; i++) {
                columns[i] = mediaColumnName(projection[i], i);
            }
        } else if (documents) {
            columns = new String[]{"document_id",
                    "mime_type", "_display_name",
                    "last_modified", "flags", "_size",
                    "summary"};
        } else if ("downloads".equalsIgnoreCase(authority)) {
            columns = new String[]{"_id", "_data", "title",
                    "description", "mime_type", "total_size",
                    "status", "lastmod", "uri",
                    "local_filename"};
        } else {
            columns = new String[]{"_id", "_data",
                    "_display_name", "_size", "mime_type",
                    "date_added", "date_modified", "width",
                    "height", "duration", "bucket_id",
                    "bucket_display_name", "relative_path",
                    "owner_package_name", "is_pending",
                    "is_trashed", "is_favorite", "title",
                    "artist", "album", "album_id", "volume_name"};
        }
        Patch126Marker.mark(
                documents ? "DocumentsQuery.empty"
                        : "downloads".equalsIgnoreCase(authority)
                                ? "DownloadsQuery.empty"
                                : "MediaQuery.empty",
                "EMPTY",
                authority + " query cols=" + columns.length);
        return new MatrixCursor(columns);
    }

    private static String mediaColumnName(String entry, int index) {
        if (entry == null || entry.trim().isEmpty()) {
            return "column" + index;
        }
        String name = entry.trim();
        int as = name.toLowerCase(java.util.Locale.US)
                .lastIndexOf(" as ");
        if (as >= 0) {
            name = name.substring(as + 4).trim();
        }
        int dot = name.lastIndexOf('.');
        if (dot >= 0 && dot + 1 < name.length()) {
            name = name.substring(dot + 1).trim();
        }
        if (name.length() >= 2
                && ((name.startsWith("\"") && name.endsWith("\""))
                || (name.startsWith("`") && name.endsWith("`"))
                || (name.startsWith("[") && name.endsWith("]")))) {
            name = name.substring(1, name.length() - 1);
        }
        return name.isEmpty() ? "column" + index : name;
    }

    /** First android.net.Uri anywhere in args, or null. */
    private static Uri firstUri(Object[] args) {
        for (Object arg : args) {
            if (arg instanceof Uri) {
                return (Uri) arg;
            }
        }
        return null;
    }

    /** First String past index `skip` (the callingPkg), or null. */
    private static String firstStringAfter(Object[] args, int skip) {
        for (int i = skip + 1; i < args.length; i++) {
            if (args[i] instanceof String) {
                return (String) args[i];
            }
        }
        return null;
    }

    /**
     * Authorities whose data IS the phone's shared store — a read
     * there survives uninstall and sits outside the virtual
     * redirect, so it is a real-phone read (source REAL). Anything
     * else passes through unchanged (source BY_DESIGN).
     */
    static boolean isSharedStorageAuthority(String authority) {
        if (authority == null) {
            return false;
        }
        String lower = authority.toLowerCase(java.util.Locale.US);
        return "media".equals(lower)
                || "downloads".equals(lower)
                || "com.android.externalstorage.documents".equals(lower)
                || "com.android.providers.media.documents".equals(lower)
                || "com.android.providers.downloads.documents".equals(lower);
    }

    // ------------------------------------------------------------------
    // Patch136 gap2: shared-storage non-query guard + picker grants
    // ------------------------------------------------------------------

    /** Sentinel: guard passes, real provider call proceeds. */
    static final Object SHARED_PASS = new Object();

    private static final int PICKER_READ = 1;
    private static final int PICKER_WRITE = 2;

    /**
     * Exact Uris delivered to this guest process by a picker
     * / share intent (Patch136PickerUriHook) AND verified
     * against a real system Uri grant at record time and
     * again at use time. A guessed Uri, or one the guest
     * laundered through its own activity result, has no
     * system grant for a documents authority and is never
     * recorded / never passes. Media/downloads Uris are
     * recorded in picker shape (/picker/...), with a
     * persisted grant, or -- Patch136 gap2, the old picker
     * (ACTION_GET_CONTENT / ACTION_PICK returns
     * content://media/external/images/media/<id>) -- in
     * old-picker shape when the delivery provenance is
     * verified: a pending picker launch this process made
     * (requestCode consumed at result delivery, result
     * RESULT_OK), or an external referrer on a share/view
     * intent. Provenance is what separates a user-picked
     * old-media Uri from a guessed one laundered through
     * the guest's own activity result, because the host
     * may hold a media permission that makes a bare grant
     * check pass for a guessed id. Exact record + grant
     * re-verified at use still applies to every shape.
     * A SAF tree grant also covers its children: a
     * document/children Uri under a recorded or persisted
     * tree passes when the system grant verifies for that
     * exact child Uri. Limit: a file
     * delivered by a route this hook does not see (clipboard,
     * drag-drop, a provider Uri handed over binder) stays
     * blocked fail-safe; the user picking it again works.
     */
    private static final java.util.concurrent.ConcurrentHashMap<String, Integer>
            sPickerGrants =
            new java.util.concurrent.ConcurrentHashMap<String, Integer>();

    /**
     * Pending picker launches (requestCode -> count), noted
     * by Patch136PickerUriHook at startActivityForResult
     * for a picker action with no explicit own/host
     * component, consumed once at result delivery. A
     * non-picker launch with the same code, or a cancelled
     * result, clears it -- so a cancelled picker cannot be
     * reused to launder a guessed old-media Uri through
     * the guest's own activity.
     */
    private static final java.util.concurrent.ConcurrentHashMap<Integer, Integer>
            sPendingPickerLaunches =
            new java.util.concurrent.ConcurrentHashMap<Integer, Integer>();

    public static void notePickerLaunch(int requestCode,
            boolean picker) {
        try {
            if (!picker) {
                sPendingPickerLaunches.remove(
                        Integer.valueOf(requestCode));
                return;
            }
            if (sPendingPickerLaunches.size() > 64) {
                sPendingPickerLaunches.clear();
            }
            Integer prior = sPendingPickerLaunches.get(
                    Integer.valueOf(requestCode));
            sPendingPickerLaunches.put(
                    Integer.valueOf(requestCode),
                    Integer.valueOf(prior == null ? 1
                            : prior.intValue() + 1));
        } catch (Throwable ignored) {
        }
    }

    /** Consume one pending picker launch for a result. */
    public static boolean consumePickerLaunch(
            int requestCode, boolean resultOk) {
        try {
            Integer prior = sPendingPickerLaunches.get(
                    Integer.valueOf(requestCode));
            if (prior == null) {
                return false;
            }
            if (prior.intValue() <= 1 || !resultOk) {
                sPendingPickerLaunches.remove(
                        Integer.valueOf(requestCode));
            } else {
                sPendingPickerLaunches.put(
                        Integer.valueOf(requestCode),
                        Integer.valueOf(prior.intValue() - 1));
            }
            return resultOk;
        } catch (Throwable e) {
            return false;
        }
    }

    /** Record picker/share Uris from one delivered intent. */
    public static void recordPickerIntent(Intent intent) {
        recordPickerIntent(intent, false);
    }

    /**
     * Record picker/share Uris; oldMediaProvenance is the
     * verified-delivery proof (pending picker launch or
     * external referrer) that old-picker media/downloads
     * shapes require. Picker/documents shapes rely on the
     * system grant check alone, as before.
     */
    public static void recordPickerIntent(Intent intent,
            boolean oldMediaProvenance) {
        try {
            if (intent == null) {
                return;
            }
            int flags = intent.getFlags();
            int grant = 0;
            if ((flags & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0) {
                grant |= PICKER_READ;
            }
            if ((flags & Intent.FLAG_GRANT_WRITE_URI_PERMISSION) != 0) {
                grant |= PICKER_WRITE;
            }
            if (grant == 0) {
                // Patch191: many OEM galleries return a
                // MediaStore Uri without the grant flag,
                // relying on media permission. With verified
                // provenance (pending picker launch +
                // RESULT_OK) treat read as implied; shape and
                // system-grant checks below still decide.
                if (!oldMediaProvenance) {
                    // Patch195: name the authorities so the
                    // next log proves the Uri shape delivered.
                    StringBuilder auth195 =
                            new StringBuilder();
                    try {
                        if (intent.getData() != null) {
                            auth195.append(" data=")
                                    .append(intent.getData()
                                            .getAuthority());
                        }
                        if (intent.getClipData() != null
                                && intent.getClipData()
                                        .getItemCount() > 0
                                && intent.getClipData()
                                        .getItemAt(0)
                                        .getUri() != null) {
                            auth195.append(" clip=")
                                    .append(intent
                                            .getClipData()
                                            .getItemAt(0)
                                            .getUri()
                                            .getAuthority());
                        }
                        Object stream195 =
                                intent.getExtras() == null
                                        ? null
                                        : intent.getExtras()
                                                .get(Intent
                                                        .EXTRA_STREAM);
                        if (stream195 instanceof Uri) {
                            auth195.append(" stream=")
                                    .append(((Uri) stream195)
                                            .getAuthority());
                        }
                    } catch (Throwable ignored) {
                    }
                    Patch126Marker.mark(
                            "PickerUri.rejected", "BY_DESIGN",
                            "reason=no-flag-no-provenance"
                                    + auth195.toString());
                    return;
                }
                grant = PICKER_READ;
                Patch126Marker.mark("PickerUri.impliedRead",
                        "BY_DESIGN",
                        "no grant flag, provenance verified");
            }
            java.util.List<Uri> uris =
                    new java.util.ArrayList<Uri>();
            if (intent.getData() != null) {
                uris.add(intent.getData());
            }
            if (intent.getClipData() != null) {
                for (int i = 0; i < intent.getClipData()
                        .getItemCount(); i++) {
                    Uri uri = intent.getClipData().getItemAt(i)
                            .getUri();
                    if (uri != null) {
                        uris.add(uri);
                    }
                }
            }
            try {
                Object stream = intent.getExtras() == null ? null
                        : intent.getExtras().get(Intent.EXTRA_STREAM);
                if (stream instanceof Uri) {
                    uris.add((Uri) stream);
                } else if (stream instanceof java.util.List) {
                    for (Object item : (java.util.List<?>) stream) {
                        if (item instanceof Uri) {
                            uris.add((Uri) item);
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
            for (Uri uri : uris) {
                recordPickerUri(uri, grant,
                        oldMediaProvenance);
            }
        } catch (Throwable ignored) {
            // Recording must never break activity delivery.
        }
    }

    private static void recordPickerUri(Uri uri, int grant,
            boolean oldMediaProvenance) {
        if (uri == null
                || !isSharedStorageAuthority(uri.getAuthority())) {
            return;
        }
        if (!isPickerShape(uri)
                && !(oldMediaProvenance
                        && isOldPickerShape(uri))
                && !hasPersistedGrant(uri, false)) {
            Patch126Marker.mark("PickerUri.rejected",
                    "BY_DESIGN", "reason=bad-shape authority="
                            + uri.getAuthority());
            return;
        }
        boolean read = (grant & PICKER_READ) != 0
                && hasSystemGrant(uri, false);
        boolean write = (grant & PICKER_WRITE) != 0
                && hasSystemGrant(uri, true);
        int verified = (read ? PICKER_READ : 0)
                | (write ? PICKER_WRITE : 0);
        if (verified == 0) {
            Patch126Marker.mark("PickerUri.rejected",
                    "BY_DESIGN",
                    "reason=no-system-grant authority="
                            + uri.getAuthority());
            return;
        }
        if (sPickerGrants.size() > 256) {
            sPickerGrants.clear();
        }
        String key = uri.toString();
        Integer prior = sPickerGrants.get(key);
        sPickerGrants.put(key, Integer.valueOf(
                verified | (prior == null ? 0 : prior.intValue())));
        Patch126Marker.mark("PickerUri.recorded", "BY_DESIGN",
                uri.getAuthority() + " grant=" + verified);
    }

    /**
     * Picker-shaped: a documents-provider document Uri, or
     * a Photo Picker media Uri. Shape alone is never
     * enough -- it only gates which Uris may be recorded;
     * the system grant check decides.
     */
    private static boolean isPickerShape(Uri uri) {
        String authority = uri.getAuthority() == null ? ""
                : uri.getAuthority().toLowerCase(
                        java.util.Locale.US);
        String path = uri.getPath() == null ? "" : uri.getPath();
        if (authority.endsWith(".documents")) {
            return path.startsWith("/document/")
                    || path.startsWith("/tree/");
        }
        if ("media".equals(authority)) {
            // Patch199: log __30 masked path proved the
            // delivered shape is
            // /picker_get_content/<id>/<provider>/media/<id>
            return path.startsWith("/picker/")
                    || path.startsWith(
                            "/picker_get_content/");
        }
        return false;
    }

    /**
     * Old-picker shape: the exact media/downloads row Uri
     * ACTION_GET_CONTENT / ACTION_PICK / a gallery share
     * delivers (content://media/external/images/media/123,
     * .../video/media/123, .../file/123,
     * content://downloads/public_downloads/123). A
     * collection Uri (no row id) is not a picked file.
     * Shape alone never records: verified delivery
     * provenance + system grant + exact record decide.
     */
    private static boolean isOldPickerShape(Uri uri) {
        String authority = uri.getAuthority() == null ? ""
                : uri.getAuthority().toLowerCase(
                        java.util.Locale.US);
        String path = uri.getPath() == null ? "" : uri.getPath();
        String[] seg = path.split("/");
        // seg[0] is "" before the leading slash.
        if ("media".equals(authority)) {
            // Patch207Fix2: volume segment is not only
            // external/internal -- Android 11+ delivers
            // external_primary (and other volume names).
            // Shape widening is safe here: recording still
            // requires verified provenance + system grant,
            // and use still requires the exact record, so a
            // guessed id on any volume never passes.
            boolean volume = seg.length > 1
                    && seg[1] != null && !seg[1].isEmpty()
                    && seg[1].matches("[A-Za-z0-9_\\-]+");
            if (seg.length == 5 && volume
                    && ("images".equals(seg[2])
                            || "video".equals(seg[2])
                            || "audio".equals(seg[2]))
                    && "media".equals(seg[3])) {
                return isNumericId(seg[4]);
            }
            return seg.length == 4 && volume
                    && "file".equals(seg[2])
                    && isNumericId(seg[3]);
        }
        if ("downloads".equals(authority)) {
            // Patch207Fix2: my_downloads is the row shape a
            // downloads picker/share delivers for the
            // caller's own downloads; same recorded-only
            // rule as public/all downloads.
            return seg.length == 3
                    && ("public_downloads".equals(seg[1])
                            || "all_downloads".equals(seg[1])
                            || "my_downloads".equals(seg[1])
                            || "download".equals(seg[1]))
                    && isNumericId(seg[2]);
        }
        return false;
    }

    private static boolean isNumericId(String value) {
        if (value == null || value.isEmpty()) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            if (!Character.isDigit(value.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Tree id of a pure tree Uri (/tree/<treeId>), or null.
     * getPath() is decoded, so primary:Download arrives
     * with its colon and slashes intact.
     */
    private static String treeIdOf(Uri uri) {
        String path = uri.getPath() == null ? "" : uri.getPath();
        if (!path.startsWith("/tree/")) {
            return null;
        }
        String rest = path.substring("/tree/".length());
        if (rest.isEmpty() || rest.contains("/document/")
                || rest.endsWith("/children")) {
            return null;
        }
        return rest;
    }

    /**
     * Document id a Uri names under a tree
     * (/tree/<tree>/document/<doc>[/children]) or bare
     * (/document/<doc>), or null.
     */
    private static String documentIdOf(Uri uri) {
        String path = uri.getPath() == null ? "" : uri.getPath();
        String doc = null;
        int marker = path.indexOf("/document/");
        if (path.startsWith("/tree/") && marker > 0) {
            doc = path.substring(
                    marker + "/document/".length());
        } else if (path.startsWith("/document/")) {
            doc = path.substring("/document/".length());
        }
        if (doc == null || doc.isEmpty()) {
            return null;
        }
        if (doc.endsWith("/children")) {
            doc = doc.substring(
                    0, doc.length() - "/children".length());
        }
        return doc.isEmpty() ? null : doc;
    }

    private static boolean docWithinTree(String docId,
            String treeId) {
        return docId != null && treeId != null
                && (docId.equals(treeId)
                        || docId.startsWith(treeId + "/")
                        || (treeId.endsWith(":")
                                && docId.startsWith(treeId)));
    }

    /**
     * SAF tree child: the exact child Uri sits under a
     * recorded tree (grant recorded at delivery) or a
     * persisted tree, and the system grant verifies for
     * the child itself. A sibling tree, a document outside
     * the tree, or a child whose grant was revoked fails.
     */
    private static boolean isTreeChildGranted(Uri uri,
            boolean write) {
        String docId = documentIdOf(uri);
        if (docId == null) {
            return false;
        }
        int need = write ? PICKER_WRITE : PICKER_READ;
        for (java.util.Map.Entry<String, Integer> entry
                : sPickerGrants.entrySet()) {
            if ((entry.getValue().intValue() & need) == 0) {
                continue;
            }
            Uri recorded = Uri.parse(entry.getKey());
            if (recorded == null
                    || !sameAuthority(recorded, uri)) {
                continue;
            }
            String treeId = treeIdOf(recorded);
            if (docWithinTree(docId, treeId)
                    && hasSystemGrant(uri, write)) {
                return true;
            }
        }
        try {
            java.util.List<UriPermission> persisted =
                    BlackBoxCore.getContext().getContentResolver()
                            .getPersistedUriPermissions();
            if (persisted != null) {
                for (UriPermission permission : persisted) {
                    Uri tree = permission.getUri();
                    if (tree == null
                            || !sameAuthority(tree, uri)
                            || !(write
                                    ? permission
                                            .isWritePermission()
                                    : permission
                                            .isReadPermission())) {
                        continue;
                    }
                    if (docWithinTree(docId, treeIdOf(tree))) {
                        // The persisted tree grant itself
                        // covers the child; a live system
                        // check is accepted too but is not
                        // required to re-prove persistence.
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean sameAuthority(Uri a, Uri b) {
        String authorityA = a.getAuthority();
        String authorityB = b.getAuthority();
        return authorityA != null
                && authorityA.equalsIgnoreCase(authorityB);
    }

    private static boolean hasSystemGrant(Uri uri, boolean write) {
        try {
            int mode = write
                    ? Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    : Intent.FLAG_GRANT_READ_URI_PERMISSION;
            return BlackBoxCore.getContext().checkUriPermission(
                    uri, Process.myPid(),
                    BlackBoxCore.getHostUid(), mode)
                    == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable e) {
            return false;
        }
    }

    private static boolean hasPersistedGrant(Uri uri,
            boolean write) {
        try {
            java.util.List<UriPermission> persisted =
                    BlackBoxCore.getContext().getContentResolver()
                            .getPersistedUriPermissions();
            if (persisted == null) {
                return false;
            }
            for (UriPermission permission : persisted) {
                if (uri.equals(permission.getUri())
                        && (write ? permission.isWritePermission()
                                : permission.isReadPermission())) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /**
     * Exact recorded picker Uri, grant re-verified now.
     * Persisted grants pass without a record (the user
     * explicitly persisted that exact Uri earlier).
     */
    static boolean isPickerGranted(Uri uri, boolean write) {
        if (uri == null
                || !isSharedStorageAuthority(uri.getAuthority())) {
            return false;
        }
        if (hasPersistedGrant(uri, write)
                && (isPickerShape(uri)
                        || sPickerGrants.containsKey(
                                uri.toString()))) {
            return true;
        }
        Integer grant = sPickerGrants.get(uri.toString());
        if (grant == null) {
            return isTreeChildGranted(uri, write);
        }
        int need = write ? PICKER_WRITE : PICKER_READ;
        if ((grant.intValue() & need) == 0) {
            return false;
        }
        return hasSystemGrant(uri, write);
    }


    /**
     * Patch 163 step 2a: personal-data providers are
     * default-deny in the clone, at acquire time and again
     * here if a binder was somehow obtained. Contacts,
     * call log, SMS/MMS, calendar, user dictionary,
     * voicemail and blocked numbers answer empty; the
     * telephony authority passes only carriers/siminfo
     * paths (copy-filtered downstream), every other
     * telephony path or call() is denied. Returns
     * SHARED_PASS to proceed.
     */
    public static boolean isSensitiveAuthority(String authority) {
        if (authority == null) {
            return false;
        }
        String a = authority.toLowerCase(java.util.Locale.US);
        return a.equals("contacts")
                || a.equals("com.android.contacts")
                || a.startsWith("com.android.contacts.")
                || a.equals("com.android.providers.contacts")
                || a.equals("call_log")
                || a.equals("com.android.calllog")
                || a.equals("sms") || a.equals("mms")
                || a.equals("mms-sms")
                || a.equals("com.android.calendar")
                || a.equals("calendar")
                || a.equals("user_dictionary")
                || a.equals("voicemail")
                || a.equals("com.android.voicemail")
                || a.equals("blockednumber")
                || a.equals("com.android.blockednumber")
                || a.equals("com.android.providers.blockednumber")
                || a.equals("icc")
                || a.equals("com.android.icc")
                || a.equals("carrier_config")
                || a.equals("com.android.carrier_config")
                || a.equals("browser")
                || a.equals("com.android.browser")
                || a.equals("com.android.providers.browser");
    }

    private static boolean isTelephonyColumnAllowed(
            String col) {
        String c = col.toLowerCase(java.util.Locale.US);
        return c.equals("_id") || c.equals("name")
                || c.equals("numeric") || c.equals("mcc")
                || c.equals("mnc") || c.equals("apn")
                || c.equals("type") || c.equals("current")
                || c.equals("protocol")
                || c.equals("roaming_protocol")
                || c.equals("carrier_enabled")
                || c.equals("bearer") || c.equals("sub_id")
                || c.equals("sim_id") || c.equals("slot_id")
                || c.equals("display_name")
                || c.equals("carrier_name")
                || c.equals("data_roaming")
                || c.equals("network_type")
                || c.equals("user") || c.equals("password")
                || c.equals("server") || c.equals("proxy")
                || c.equals("port") || c.equals("mmsc")
                || c.equals("mmsproxy") || c.equals("mmsport")
                || c.equals("authtype")
                || c.equals("mvno_type")
                || c.equals("mvno_match_data");
    }

    static Object sensitiveAuthorityGuard(Method method,
            Object[] args, String authorityHint) {
        try {
            if (method == null) {
                return SHARED_PASS;
            }
            String op = method.getName();
            if ("asBinder".equals(op)
                    || "createCancellationSignal".equals(op)) {
                return SHARED_PASS;
            }
            Uri uri = args == null ? null : firstUri(args);
            String authority = uri == null ? authorityHint
                    : uri.getAuthority();
            // Audit fix: a Uri whose authority differs from
            // the acquired provider hint is a guessed-Uri
            // reach into another provider; block it here
            // instead of delegating to the real binder.
            boolean hintMismatch = uri != null
                    && authorityHint != null
                    && authority != null
                    && !authorityHint.equalsIgnoreCase(authority);
            boolean sensitive = hintMismatch
                    || isSensitiveAuthority(authority);
            boolean telephonyBadPath = false;
            if (!sensitive && authority != null
                    && "telephony".equalsIgnoreCase(authority)) {
                String path = uri == null ? null : uri.getPath();
                boolean okPath = path != null
                        && (path.equals("/carriers")
                                || path.startsWith("/carriers/")
                                || path.equals("/siminfo")
                                || path.startsWith("/siminfo/"));
                // Read-only: writes never reach the real
                // TelephonyProvider.
                boolean okOp = "query".equals(op)
                        || "getType".equals(op)
                        || "canonicalize".equals(op)
                        || "uncanonicalize".equals(op);
                telephonyBadPath = !(okPath && okOp);
                // Audit fix: telephony projection allowlist.
                // Null projection returns every column
                // (iccid included), and any alias/expression
                // or non-allowlisted column blocks. Selection
                // naming identity columns also blocks.
                if (!telephonyBadPath && "query".equals(op)) {
                    String[] projection = null;
                    boolean sawProjection = false;
                    if (args != null) {
                        for (Object arg : args) {
                            if (arg instanceof String[]) {
                                projection = (String[]) arg;
                                sawProjection = true;
                                break;
                            }
                        }
                    }
                    if (!sawProjection || projection == null
                            || projection.length == 0) {
                        telephonyBadPath = true;
                    } else {
                        for (String col : projection) {
                            if (col == null
                                    || !col.matches(
                                            "[A-Za-z_][A-Za-z0-9_]*")
                                    || !isTelephonyColumnAllowed(
                                            col)) {
                                telephonyBadPath = true;
                                break;
                            }
                        }
                    }
                    if (args != null) {
                        for (Object arg : args) {
                            if (arg instanceof String) {
                                String s = ((String) arg)
                                        .toLowerCase(
                                                java.util.Locale.US);
                                if (s.contains("iccid")
                                        || s.contains("imsi")
                                        || s.contains(
                                                "subscriber")) {
                                    telephonyBadPath = true;
                                }
                            }
                        }
                    }
                }
            }
            if (!sensitive && !telephonyBadPath) {
                return SHARED_PASS;
            }
            Patch126Marker.mark("SensitiveProvider.blocked",
                    "EMPTY", authority + " " + op);
            if ("query".equals(op)) {
                String[] projection = null;
                if (args != null) {
                    for (Object arg : args) {
                        if (arg instanceof String[]
                                && ((String[]) arg).length > 0) {
                            projection = (String[]) arg;
                            break;
                        }
                    }
                }
                return new MatrixCursor(projection == null
                        ? new String[]{"_id"} : projection);
            }
            if ("applyBatch".equals(op)) {
                int count = 0;
                if (args != null) {
                    for (Object arg : args) {
                        if (arg instanceof java.util.List) {
                            count = ((java.util.List<?>) arg)
                                    .size();
                        }
                    }
                }
                ContentProviderResult[] results =
                        new ContentProviderResult[count];
                for (int i = 0; i < count; i++) {
                    results[i] = new ContentProviderResult(0);
                }
                return results;
            }
            if ("canonicalize".equals(op)
                    || "uncanonicalize".equals(op)) {
                return uri;
            }
            return safeDefault(method);
        } catch (Throwable e) {
            // Doubt = block for a sensitive hint.
            if (isSensitiveAuthority(authorityHint)
                    || "telephony".equalsIgnoreCase(
                            authorityHint)) {
                return safeDefault(method);
            }
            return SHARED_PASS;
        }
    }

    /**
     * Patch136 gap2: every operation on a shared-storage
     * authority (media / downloads / documents) is decided
     * here. Before, only query was answered empty;
     * insert/openFile/update/delete/call/getType reached
     * the REAL provider, so a guessed Uri
     * (content://media/external/images/media/123, a
     * documents document id) read, changed or deleted the
     * phone's real file, and insert wrote into the real
     * gallery/Downloads. Now, fail-safe by operation:
     * query = empty cursor, insert/bulkInsert = null/0,
     * update/delete = 0, openFile/openAssetFile/
     * openTypedAssetFile/getType/getStreamTypes = null,
     * call = empty Bundle, applyBatch = zero-count
     * results, canonicalize = the caller's own Uri back,
     * refresh = false, unknown op = safe default. The one
     * pass: the exact picker-granted Uri (recorded +
     * system-grant re-verified) for query/open/getType,
     * and update/delete only with a write grant -- so a
     * user-picked file (vcam Select Video) still opens,
     * while a guessed Uri never reaches the provider.
     * Insert never passes: creating a row in the real
     * shared store is not a picker-file operation (saving
     * into the clone's own external folder by file path
     * still works). Returns SHARED_PASS to proceed.
     */
    static Object sharedStorageGuard(Method method,
            Object[] args, String authorityHint) {
        try {
            if (method == null) {
                return SHARED_PASS;
            }
            String op = method.getName();
            if ("asBinder".equals(op)
                    || "createCancellationSignal".equals(op)) {
                return SHARED_PASS;
            }
            Uri uri = args == null ? null : firstUri(args);
            String authority = uri == null ? authorityHint
                    : uri.getAuthority();
            if (authority == null && "call".equals(op)
                    && args != null) {
                // call() carries no Uri; a shared authority
                // named in its strings still fails closed.
                for (Object arg : args) {
                    if (arg instanceof String
                            && isSharedStorageAuthority(
                                    (String) arg)) {
                        authority = (String) arg;
                        break;
                    }
                }
            }
            if (!isSharedStorageAuthority(authority)) {
                return SHARED_PASS;
            }
            if ("query".equals(op)) {
                // Patch200: same system-grant picker-shape
                // read pass as open (Patch197-199). Recording
                // never happens in the get-content flow, so
                // query on the exact picked Uri was still
                // empty even though open would pass.
                // Patch202Fix2: recorded provenance only;
                // unrecorded system-grant pass removed
                // (guessed-ID read). Recorded
                // picker_get_content still passes (log __31).
                if (isPickerGranted(uri, false)) {
                    Patch126Marker.mark("PickerUri.served",
                            "BY_DESIGN", authority + " query");
                    return SHARED_PASS;
                }
                Object empty = emptyMediaQuery(method, args);
                return empty == null
                        ? new MatrixCursor(new String[]{"_id"})
                        : empty;
            }
            if ("openFile".equals(op)
                    || "openAssetFile".equals(op)
                    || "openTypedAssetFile".equals(op)) {
                boolean write = openModeNeedsWrite(args);
                if (isPickerGranted(uri, write)
                        || (!write
                                && isPickerGranted(uri, false))) {
                    Patch126Marker.mark("PickerUri.served",
                            "BY_DESIGN",
                            authority + " " + op);
                    return SHARED_PASS;
                }
                // Patch197: picker result Uri never reaches
                // recordPickerIntent in this flow (log __28
                // marker authorities empty), so recording
                // cannot grant it. A read open of an exact
                // old-picker media row that the system
                // itself grants to the host uid passes --
                // same as a real phone app holding media
                // permission. Write stays blocked.
                // Patch198: also picker shape, and log the
                // masked path + grant result when still
                // blocked (log __29 still blocked).
                // Patch202Fix2: unrecorded pass removed.
                String masked198 = "";
                try {
                    if (uri != null && uri.getPath() != null) {
                        masked198 = " path=" + uri.getPath()
                                .replaceAll("[0-9]+", "#")
                                + " grant=" + hasSystemGrant(
                                        uri, false)
                                + " oldShape="
                                + isOldPickerShape(uri)
                                + " pickerShape="
                                + isPickerShape(uri);
                    }
                } catch (Throwable ignored) {
                }
                Patch126Marker.mark("Patch202Fix2.MediaBlocked",
                        "EMPTY", authority + " " + op
                                + masked198);
                Patch126Marker.mark("SharedStorage.blocked",
                        "EMPTY", authority + " " + op
                                + masked198);
                return null;
            }
            if ("getType".equals(op)
                    || "getTypeAsync".equals(op)
                    || "getStreamTypes".equals(op)) {
                // Patch201: getTypeAsync was the op actually
                // blocked at picker time (log __31).
                // Patch200: same pass as query/open above;
                // log __30 showed getTypeAsync blocked on
                // the picked Uri before open could run.
                if (isPickerGranted(uri, false)) {
                    return SHARED_PASS;
                }
                Patch126Marker.mark("SharedStorage.blocked",
                        "EMPTY", authority + " " + op);
                return null;
            }
            if ("update".equals(op) || "delete".equals(op)) {
                if (isPickerGranted(uri, true)) {
                    Patch126Marker.mark("PickerUri.served",
                            "BY_DESIGN",
                            authority + " " + op + " write");
                    return SHARED_PASS;
                }
                Patch126Marker.mark("SharedStorage.blocked",
                        "EMPTY", authority + " " + op);
                return Integer.valueOf(0);
            }
            if ("insert".equals(op)) {
                Patch126Marker.mark("SharedStorage.blocked",
                        "EMPTY", authority + " insert");
                return null;
            }
            if ("bulkInsert".equals(op)) {
                Patch126Marker.mark("SharedStorage.blocked",
                        "EMPTY", authority + " bulkInsert");
                return Integer.valueOf(0);
            }
            if ("applyBatch".equals(op)) {
                int count = 0;
                if (args != null) {
                    for (Object arg : args) {
                        if (arg instanceof java.util.List) {
                            count = ((java.util.List<?>) arg)
                                    .size();
                        }
                    }
                }
                ContentProviderResult[] results =
                        new ContentProviderResult[count];
                for (int i = 0; i < count; i++) {
                    results[i] = new ContentProviderResult(0);
                }
                Patch126Marker.mark("SharedStorage.blocked",
                        "EMPTY",
                        authority + " applyBatch n=" + count);
                return results;
            }
            if ("call".equals(op)) {
                // Patch207Fix2: DocumentsContract mutations
                // (create/delete/rename/copy/move/remove
                // document) arrive as call() on the picked
                // tree/document Uri and were always answered
                // empty, so creating a file in a user-picked
                // tree failed even with a write grant. Pass
                // only the exact recorded Uri with a write
                // grant re-verified now, and only for the
                // known document-mutation method names; a
                // guessed document id has no record and
                // stays blocked. Read-shaped document calls
                // pass with a read grant the same way.
                String callMethod207 = null;
                if (args != null) {
                    for (Object arg : args) {
                        if (arg instanceof String
                                && ((String) arg).startsWith(
                                        "android:")) {
                            callMethod207 = (String) arg;
                            break;
                        }
                    }
                }
                boolean docWrite207 =
                        "android:createDocument".equals(callMethod207)
                        || "android:deleteDocument".equals(callMethod207)
                        || "android:renameDocument".equals(callMethod207)
                        || "android:copyDocument".equals(callMethod207)
                        || "android:moveDocument".equals(callMethod207)
                        || "android:removeDocument".equals(callMethod207);
                boolean docRead207 =
                        "android:isChildDocument".equals(callMethod207)
                        || "android:getDocumentMetadata"
                                .equals(callMethod207);
                if (uri != null && docWrite207
                        && isPickerGranted(uri, true)) {
                    Patch126Marker.mark("Patch207Fix2.DocCall",
                            "BY_DESIGN",
                            authority + " " + callMethod207
                                    + " write");
                    return SHARED_PASS;
                }
                if (uri != null && docRead207
                        && isPickerGranted(uri, false)) {
                    Patch126Marker.mark("Patch207Fix2.DocCall",
                            "BY_DESIGN",
                            authority + " " + callMethod207
                                    + " read");
                    return SHARED_PASS;
                }
                Patch126Marker.mark("SharedStorage.blocked",
                        "EMPTY", authority + " call");
                return new Bundle();
            }
            if ("canonicalize".equals(op)
                    || "uncanonicalize".equals(op)) {
                // The caller's own Uri back; the real
                // provider could resolve it to a real id.
                return uri;
            }
            if ("refresh".equals(op)) {
                // Patch207Fix2: refresh on the exact recorded
                // Uri is a read-shaped no-data operation.
                if (uri != null && isPickerGranted(uri, false)) {
                    Patch126Marker.mark("Patch207Fix2.DocCall",
                            "BY_DESIGN", authority + " refresh");
                    return SHARED_PASS;
                }
                return Boolean.FALSE;
            }
            Patch126Marker.mark("SharedStorage.blocked",
                    "EMPTY", authority + " " + op + " unknown");
            return safeDefault(method);
        } catch (Throwable e) {
            // Guard failure on a shared authority fails
            // closed; elsewhere the old pass-through stays.
            try {
                Uri uri = args == null ? null : firstUri(args);
                String authority = uri == null ? authorityHint
                        : uri.getAuthority();
                if (isSharedStorageAuthority(authority)) {
                    Patch126Marker.mark("SharedStorage.fallback",
                            "EMPTY",
                            e.getClass().getSimpleName());
                    return safeDefault(method);
                }
            } catch (Throwable ignored) {
            }
            return SHARED_PASS;
        }
    }

    /** openFile mode string: anything but plain read writes. */
    private static boolean openModeNeedsWrite(Object[] args) {
        if (args == null) {
            return true;
        }
        for (Object arg : args) {
            if (arg instanceof String) {
                String mode = ((String) arg).trim()
                        .toLowerCase(java.util.Locale.US);
                if (mode.equals("r") || mode.equals("rw")
                        || mode.equals("rwt") || mode.equals("w")
                        || mode.equals("wa") || mode.equals("wt")) {
                    return !"r".equals(mode);
                }
            }
        }
        // No mode found (openTypedAssetFile carries none):
        // read-shaped, the picker read grant decides.
        return false;
    }


    /**
     * Replaces the callingPkg String (args[0], as before) and fixes
     * every AttributionSource found anywhere in args.
     *
     * Patch 83 — uid policy: the uid must be the one the provider
     * process's Binder.getCallingUid() returns, because AOSP
     * AttributionSource.enforceCallingUid() (run when the source is
     * unparcelled in the provider process) throws SecurityException
     * ("Calling uid doesn't match source uid") on any mismatch.
     * For a VIRTUAL provider that value is the ACTUAL caller's
     * virtual uid: the hook resolves it per call from the calling
     * pid (NativeCore.getCallingUid -> getBUidByPid), and this stub
     * fixes the source to the caller process's own
     * BActivityThread.getBUid() (passed in through the 3-arg
     * wrapper) — the same appId on both sides. Patch 82 used the
     * provider process's callingBUid instead; that is the uid of
     * whoever STARTED the provider process, so in the normal pattern
     * (user opens vcam, then Mako) the provider saw caller 10002
     * (itself) instead of Mako 10001, and vcam's enforceCaller
     * denied the query (Diagnostics #13) even though the framework
     * check passed. When the caller uid is unknown (0 — the
     * ContentProviderDelegate instances wrapping REAL system
     * providers, whose Binder.getCallingUid() really is the host
     * uid) the old policy stays: Android 14+: host uid, below:
     * the caller's own virtual uid.
     *
     * Patch 84 — shared-storage override (Diagnostics #14/#15):
     * the policy above is NOT enough for the phone's shared store.
     * The documents query/openTypedAssetFile failed with
     * "Calling uid: 10812 doesn't match source uid: 10002" even
     * though the delegate's 2-arg wrapper should have given the
     * host uid on Android 14+ — the wrapper that produced the
     * failing stub was never pinned from code. So the uid for a
     * shared-storage authority (media / downloads / the three
     * documents providers) is forced to the host uid HERE, in the
     * stub, whatever wrapper created it. A real system provider
     * runs in the system process (no hook), so its
     * enforceCallingUid() always sees the real caller uid; the
     * source must agree. Virtual providers are not shared-storage
     * authorities, so the Patch 83 caller-BUid policy still
     * applies to them (Mako→vcam unchanged).
     * Best effort: on Android 10
     * and below there is no AttributionSource at all, and if the
     * fix itself fails the call below still runs under its own
     * fail-open catch.
     */
    private static final String[] OAID_AUTHORITIES = {
            "com.huawei.hwid.pps.apiprovider",
            "com.samsung.android.deviceidservice",
            "com.heytap.openid",
            "com.vivo.vms.IdProvider",
            "com.zui.deviceidservice",
            "com.asus.msa.SupplementaryDID",
            "com.coolpad.deviceidsupport",
            "com.bun.miitmdid",
            "com.google.android.gms.ads.identifier",
    };

    /**
     * Patch136 audit fix: identity authority test shared with
     * IActivityManagerProxy, so a GAID/OAID/GSF provider is
     * denied at acquisition (host pass-through included) and
     * never reaches a stub that lacks its authority.
     */
    public static boolean isIdentityAuthority(String authority) {
        if (authority == null) {
            return false;
        }
        String lower = authority.toLowerCase(java.util.Locale.US);
        if (lower.contains("oaid")
                || lower.contains("openadvertising")
                || "com.google.android.gms.ads.identifier".equals(lower)
                // Patch136 gap1: every GSF sub-authority, not
                // only gservices -- a sibling authority must
                // not become the unguarded route to the id.
                || lower.equals("com.google.android.gsf")
                || lower.startsWith("com.google.android.gsf.")) {
            return true;
        }
        for (String known : OAID_AUTHORITIES) {
            if (known.equalsIgnoreCase(authority)) {
                return true;
            }
        }
        return false;
    }

    private Object interceptPatch126Provider(Method method,
            Object[] args) {
        try {
            Uri uri = firstUri(args);
            String authority = uri == null ? mAuthority
                    : uri.getAuthority();
            if (authority == null) {
                // call() with no Uri and unknown authority:
                // identity-looking string args fail closed.
                if ("call".equals(method.getName())
                        && isIdentityProviderCall(args)) {
                    Patch126Marker.mark("GaidPaths.blocked",
                            "EMPTY", "call no-uri");
                    return new Bundle();
                }
                return null;
            }
            String lower = authority.toLowerCase(
                    java.util.Locale.US);
            boolean oaid = lower.contains("oaid")
                    || lower.contains("openadvertising");
            for (String known : OAID_AUTHORITIES) {
                if (known.equalsIgnoreCase(authority)) {
                    oaid = true;
                    break;
                }
            }
            if (oaid) {
                Patch126Marker.mark("GaidPaths.blocked", "EMPTY",
                        authority + " " + method.getName());
                if ("call".equals(method.getName())) {
                    return new Bundle();
                }
                if ("query".equals(method.getName())) {
                    return new MatrixCursor(
                            new String[]{"_id", "name", "value"});
                }
                return safeDefault(method);
            }
            // Patch136 gap1: ALL GSF provider operations are
            // answered here and never reach the real provider.
            // Before, only a query whose selection args held
            // the exact string "android_id" (or whose path
            // named it) was answered; a dump (no selection),
            // a LIKE/GLOB pattern, name != 'x', an OR, a
            // Bundle-carried selection, or any other gservices
            // key fell through to the REAL provider and handed
            // back the host GSF android_id beside the profile
            // one. Now: a query that could return the
            // android_id row (dump, pattern, negation, OR,
            // unparseable) gets exactly one profile row; a
            // query provably for other exact keys gets an
            // empty cursor (key absent = caller default);
            // call() gets an empty Bundle; every other op
            // gets the safe default. No GSF call passes.
            if (isGsfAuthority(authority)) {
                if ("call".equals(method.getName())) {
                    Patch126Marker.mark("GaidPaths.blocked",
                            "EMPTY", authority + " call");
                    return new Bundle();
                }
                if ("query".equals(method.getName())) {
                    return gsfQueryAnswer(uri, args);
                }
                Patch126Marker.mark("Patch210.GaidDenied",
                        "EMPTY", authority + " " + method.getName());
                Patch126Marker.mark("GaidPaths.blocked",
                        "EMPTY",
                        authority + " " + method.getName());
                return safeDefault(method);
            }
        } catch (Throwable e) {
            // Patch136 step3: GAID/OAID/GSF provider fail-closed.
            // Before, any exception here returned null and the
            // caller fell through to the REAL provider, handing
            // back the host advertising/OAID/GSF id. Now an
            // identity authority gets an empty answer instead;
            // ordinary providers keep the old pass-through.
            if (isIdentityProviderCall(args)) {
                Patch126Marker.mark("GaidPaths.fallback", "EMPTY",
                        e.getClass().getSimpleName());
                return safeDefault(method);
            }
        }
        return null;
    }

    /** Patch136 gap1: GSF authority (exact or sub-authority). */
    static boolean isGsfAuthority(String authority) {
        if (authority == null) {
            return false;
        }
        String lower = authority.toLowerCase(java.util.Locale.US);
        return lower.equals("com.google.android.gsf")
                || lower.startsWith("com.google.android.gsf.");
    }

    /**
     * Patch136 gap1: answer one GSF query without touching
     * the real provider. Profile row when the query could
     * return android_id, empty when it provably asks only
     * for other exact keys. Never throws to the caller: a
     * classification failure answers the profile row (the
     * identity-safe side), never the real provider.
     */
    private static Object gsfQueryAnswer(Uri uri, Object[] args) {
        try {
            java.util.List<String> texts =
                    new java.util.ArrayList<String>();
            String[] projection = null;
            int uriIndex = -1;
            if (args != null) {
                for (int i = 0; i < args.length; i++) {
                    if (args[i] instanceof Uri && uriIndex < 0) {
                        uriIndex = i;
                    }
                }
                if (uriIndex >= 0 && uriIndex + 1 < args.length
                        && args[uriIndex + 1] instanceof String[]) {
                    projection = (String[]) args[uriIndex + 1];
                }
                for (int i = 0; i < args.length; i++) {
                    if (i == uriIndex + 1 && projection != null) {
                        continue;
                    }
                    if (i == 0 && args[i] instanceof String) {
                        // callingPkg, not a query key.
                        continue;
                    }
                    collectQueryTexts(args[i], texts, 0);
                }
            }
            if (uri != null) {
                if (uri.getPath() != null) {
                    texts.add(uri.getPath());
                }
                if (uri.getQuery() != null) {
                    texts.add(uri.getQuery());
                }
            }
            boolean couldReturnId = gsfCouldReturnAndroidId(texts);
            String[] columns;
            if (projection != null && projection.length > 0) {
                columns = new String[projection.length];
                for (int i = 0; i < projection.length; i++) {
                    columns[i] = mediaColumnName(projection[i], i);
                }
            } else {
                columns = new String[]{"name", "value"};
            }
            MatrixCursor cursor = new MatrixCursor(columns);
            if (couldReturnId) {
                Object[] row = new Object[columns.length];
                for (int i = 0; i < columns.length; i++) {
                    String col = columns[i].toLowerCase(
                            java.util.Locale.US);
                    if ("name".equals(col)) {
                        row[i] = "android_id";
                    } else if ("value".equals(col)) {
                        row[i] = Patch126Profile.gsfAndroidId();
                    } else if ("_id".equals(col)) {
                        row[i] = Long.valueOf(1L);
                    } else {
                        row[i] = null;
                    }
                }
                cursor.addRow(row);
                Patch126Marker.mark("GaidPaths.served",
                        "PROFILE",
                        "gsf query profile row (dump/pattern/id)");
            } else {
                Patch126Marker.mark("GaidPaths.blocked",
                        "EMPTY",
                        "gsf query other exact key, empty");
            }
            return cursor;
        } catch (Throwable e) {
            MatrixCursor cursor = new MatrixCursor(
                    new String[]{"name", "value"});
            cursor.addRow(new Object[]{"android_id",
                    Patch126Profile.gsfAndroidId()});
            Patch126Marker.mark("GaidPaths.fallback", "PROFILE",
                    "gsf query classify failed: "
                            + e.getClass().getSimpleName());
            return cursor;
        }
    }

    /** Flatten String / String[] / Bundle query texts. */
    private static void collectQueryTexts(Object arg,
            java.util.List<String> out, int depth) {
        if (arg == null || depth > 3) {
            return;
        }
        if (arg instanceof String) {
            out.add((String) arg);
        } else if (arg instanceof String[]) {
            for (String item : (String[]) arg) {
                if (item != null) {
                    out.add(item);
                }
            }
        } else if (arg instanceof Bundle) {
            Bundle bundle = (Bundle) arg;
            for (String key : bundle.keySet()) {
                Object value;
                try {
                    value = bundle.get(key);
                } catch (Throwable ignored) {
                    continue;
                }
                collectQueryTexts(value, out, depth + 1);
            }
        }
    }

    /**
     * Could this GSF query return the android_id row?
     * True for a dump (no key text at all), any mention of
     * android_id, any LIKE/GLOB pattern that matches it,
     * negation/OR/IN lists that could include it, and any
     * text that is not a provably-exact other key. False
     * only when every key-like text is an exact string
     * other than android_id (e.g. selection name=? with
     * arg device_provisioned).
     */
    static boolean gsfCouldReturnAndroidId(
            java.util.List<String> texts) {
        boolean sawExactOtherKey = false;
        if (texts == null) {
            return true;
        }
        for (String raw : texts) {
            if (raw == null) {
                continue;
            }
            String text = raw.trim();
            if (text.isEmpty()) {
                continue;
            }
            String lower = text.toLowerCase(java.util.Locale.US);
            if (lower.contains("android_id")
                    || lower.contains("android")
                    || lower.contains("android%id")
                    || lower.contains("android\\_id")) {
                return true;
            }
            // SQL operators that can include the id row
            // without naming it.
            if (lower.contains(" like ")
                    || lower.contains(" glob ")
                    || lower.contains("!=")
                    || lower.contains("<>")
                    || lower.contains(" or ")
                    || lower.contains(" not ")
                    || lower.contains(" in ")
                    || lower.contains(" in(")
                    || lower.contains("is not null")
                    || lower.contains("1=1")
                    || lower.contains("true")) {
                // A LIKE/GLOB whose pattern provably cannot
                // match android_id is the one exception,
                // checked from the pattern texts below; the
                // operator alone still forces the safe side
                // unless every pattern is exact-other.
                if (!lower.contains(" like ")
                        && !lower.contains(" glob ")) {
                    return true;
                }
                continue;
            }
            if (text.contains("%") || text.contains("_")
                    || text.contains("*") || text.contains("?")) {
                if (sqlPatternMatchesAndroidId(text)) {
                    return true;
                }
                if (text.contains("%") || text.contains("*")) {
                    // Pattern for a different key family.
                    sawExactOtherKey = true;
                    continue;
                }
                if ("?".equals(text)) {
                    continue;
                }
            }
            // Selection skeleton / sort order / path pieces
            // are not keys.
            if (lower.startsWith("name")
                    || lower.contains("=?")
                    || lower.contains("= ?")
                    || lower.equals("name asc")
                    || lower.equals("name desc")
                    || lower.equals("/")
                    || lower.contains("gservices")) {
                continue;
            }
            if (text.matches("[A-Za-z0-9_.-]+")) {
                // One exact key-like token, not android_id
                // (checked above).
                sawExactOtherKey = true;
                continue;
            }
            // Anything unparseable: safe side.
            return true;
        }
        // No exact other key seen = dump / unfiltered.
        return !sawExactOtherKey;
    }

    /** SQL LIKE (% _) / GLOB (* ?) match against android_id. */
    static boolean sqlPatternMatchesAndroidId(String pattern) {
        if (pattern == null) {
            return false;
        }
        String target = "android_id";
        StringBuilder regex = new StringBuilder();
        for (int i = 0; i < pattern.length(); i++) {
            char c = pattern.charAt(i);
            if (c == '%' || c == '*') {
                regex.append(".*");
            } else if (c == '_' || c == '?') {
                regex.append('.');
            } else {
                regex.append(java.util.regex.Pattern.quote(
                        String.valueOf(c)));
            }
        }
        try {
            return java.util.regex.Pattern.compile(
                    regex.toString(),
                    java.util.regex.Pattern.CASE_INSENSITIVE
                            | java.util.regex.Pattern.DOTALL)
                    .matcher(target).matches();
        } catch (Throwable e) {
            return true;
        }
    }

    /**
     * Patch136 step3: is this call aimed at an identity
     * provider (GAID/OAID/GSF)? Scans the Uri authority and,
     * for call() with no Uri, any String arg naming a known
     * authority. Never throws.
     */
    private boolean isIdentityProviderCall(Object[] args) {
        try {
            if (isIdentityAuthority(mAuthority)) {
                return true;
            }
            if (args == null) {
                return false;
            }
            for (Object arg : args) {
                String text = null;
                if (arg instanceof Uri) {
                    text = ((Uri) arg).getAuthority();
                } else if (arg instanceof String) {
                    text = (String) arg;
                }
                if (text == null) {
                    continue;
                }
                String lower = text.toLowerCase(
                        java.util.Locale.US);
                if (lower.contains("getadvertisingidinfo")
                        || lower.contains("getoaid")
                        || lower.contains("getadvertisingid")
                        || lower.contains("oaid")
                        || lower.contains("openadvertising")
                        || lower.contains(
                                "com.google.android.gms.ads.identifier")
                        || lower.contains(
                                "com.google.android.gsf")) {
                    return true;
                }
                for (String known : OAID_AUTHORITIES) {
                    if (lower.contains(
                            known.toLowerCase(
                                    java.util.Locale.US))) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
            // Identity check itself failed: fail closed only
            // when a Uri was present but unreadable is not
            // provable here, so ordinary calls pass through.
        }
        return false;
    }

    /** @return true when a virtual-provider call got the clone's own package+uid. */
    private boolean fixProviderArgs(Object[] args) {
        boolean cloneIdentity = false;
        if (args == null || args.length == 0) {
            return cloneIdentity;
        }
        if (args[0] instanceof String) {
            args[0] = mAppPkg;
        }
        try {
            String attributionSourceClassName = BRAttributionSource.getRealClass().getName();
            int uid;
            // Patch 84 — shared storage always gets the HOST uid.
            // A real system provider (the phone's MediaStore /
            // documents providers) runs in the system process, where
            // there is no Binder hook: its enforceCallingUid() sees
            // the REAL caller uid (the host uid), so the source must
            // carry the host uid or the check throws — Diagnostics
            // #14/#15: the documents query/openTypedAssetFile failed
            // with "Calling uid: 10812 doesn't match source uid:
            // 10002" because the source carried the caller's virtual
            // uid. The Uri is found the same way traceProviderCall
            // finds it (firstUri — position-independent, because the
            // arg layout differs by Android version). This is decided
            // HERE, in the stub, so it holds no matter which wrapper
            // created this stub (the delegate's 2-arg wrapper or the
            // 3-arg virtual-provider wrapper) — the wrapper that
            // produced the #14/#15 stub was never pinned from code.
            // Virtual providers (vcam, other clones) are NOT shared
            // storage authorities, so they keep the Patch 83 policy
            // below. A call with no Uri (call()) falls through to
            // the Patch 83 policy unchanged.
            Uri uri = firstUri(args);
            if (uri != null && isSharedStorageAuthority(uri.getAuthority())) {
                uid = BlackBoxCore.getHostUid();
            } else if (mCallerBUid > 0) {
                uid = mCallerBUid;
            } else if (BuildCompat.isUpsideDownCake()) {
                uid = BlackBoxCore.getHostUid();
            } else {
                uid = BActivityThread.getBUid();
            }
            // Patch266: on the virtual-provider path with the
            // caller's virtual uid, the package must be the
            // caller's clone package. Host package + virtual uid
            // makes the provider's checkPackage throw "Package
            // <host> does not belong to <uid>". Host uid keeps
            // the host package, as before.
            boolean virtualCaller = mCallerBUid > 0 && uid == mCallerBUid
                    && uid != BlackBoxCore.getHostUid() && mAppPkg != null
                    && !mAppPkg.equals(BlackBoxCore.getHostPkg());
            for (int i = 0; i < args.length; i++) {
                Object arg = args[i];
                if (arg == null || !arg.getClass().getName().equals(attributionSourceClassName)) {
                    continue;
                }
                if (virtualCaller) {
                    try {
                        Object copy = ContextCompat.copyAttributionSource(arg);
                        ContextCompat.fixAttributionSourceState(copy, uid, mAppPkg);
                        args[i] = copy;
                        cloneIdentity = true;
                        continue;
                    } catch (Throwable e) {
                        Patch126Marker.mark("Patch266.ProviderCopyFail." + mAuthority,
                                "ERROR", String.valueOf(e));
                    }
                }
                ContextCompat.fixAttributionSourceState(arg, uid);
            }
        } catch (Throwable ignored) {
            // Best effort only; see above.
        }
        return cloneIdentity;
    }

    /**
     * Safe default for a failed provider call. call() gets an empty
     * Bundle, query() an empty cursor with the settings columns;
     * int-returning methods get 0 (returning null there would throw
     * NullPointerException when the dynamic proxy unboxes it);
     * everything else gets null.
     */
    private static Object safeDefault(Method method) {
        String name = method.getName();
        if ("call".equals(name)) {
            return new Bundle();
        }
        if ("query".equals(name)) {
            return new MatrixCursor(new String[]{"_id", "name", "value"});
        }
        if ("update".equals(name) || "delete".equals(name) || "bulkInsert".equals(name)) {
            return 0;
        }
        if ("refresh".equals(name)) {
            return Boolean.FALSE;
        }
        if ("applyBatch".equals(name)) {
            return new ContentProviderResult[0];
        }
        return null;
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }
}
