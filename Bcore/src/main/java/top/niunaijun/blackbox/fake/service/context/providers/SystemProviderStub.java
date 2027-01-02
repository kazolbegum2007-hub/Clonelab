package top.niunaijun.blackbox.fake.service.context.providers;

import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.IInterface;

import java.lang.reflect.Method;
import java.util.ArrayList;

import black.android.content.BRAttributionSource;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.app.Patch126Profile;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.fake.hook.ClassInvocationStub;
import top.niunaijun.blackbox.fake.hook.Patch125Marker;
import top.niunaijun.blackbox.fake.hook.Patch126Marker;
import top.niunaijun.blackbox.utils.compat.ContextCompat;

/**
 * Created by Milk on 4/8/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class SystemProviderStub extends ClassInvocationStub implements BContentProvider {
    private IInterface mBase;
    // Patch136 gap2: authority this stub wraps, so call()
    // (which carries no Uri) on media fails closed too.
    private String mAuthority;

    @Override
    public IInterface wrapper(IInterface contentProviderProxy, String appPkg) {
        return wrapper(contentProviderProxy, appPkg, null);
    }

    public IInterface wrapper(IInterface contentProviderProxy,
            String appPkg, String authority) {
        mAuthority = authority;
        mBase = contentProviderProxy;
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
    public boolean isBadEnv() {
        return false;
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
                return "CloneLabProxy{" + getClass().getSimpleName() + "}";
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
        // Patch136 gap2: shared-storage guard (query empty,
        // non-query fail-safe, picker-granted exact Uri
        // only). This stub is the normal media path; the
        // other stub covers a media provider already in
        // mProviderMap at init.
        Object sensitiveResult = ContentProviderStub
                .sensitiveAuthorityGuard(method, args, mAuthority);
        if (sensitiveResult != ContentProviderStub.SHARED_PASS) {
            return sensitiveResult;
        }
        Object mediaResult = ContentProviderStub
                .sharedStorageGuard(method, args, mAuthority);
        if (mediaResult != ContentProviderStub.SHARED_PASS) {
            return mediaResult;
        }
        // Per-user Android ID (Patch 6): when the current virtual user
        // has a custom Android ID in its profile, answer settings reads
        // for it with that value instead of the phone's real one. No
        // custom value set means the real Android ID, as before.
        // Settings.Secure reads arrive either as call("GET_secure",
        // "android_id") or as a query on content://settings/secure.
        Object androidIdResult = interceptAndroidId(method, args);
        if (androidIdResult != null) {
            return androidIdResult;
        }
        // Device name (Patch 17): Settings.Global.DEVICE_NAME is
        // usually the phone model ("iQOO I2302T"), so it is always
        // answered with the profile name, or the neutral "Android"
        // when none is set — never the phone's real name.
        Object deviceNameResult = interceptDeviceName(method, args);
        if (deviceNameResult != null) {
            return deviceNameResult;
        }
        // Patch 126 items 1.3, 1.25 and 1.40: the remaining
        // sensitive settings rows, LIST calls and writes to
        // sensitive rows. Single reads answer the profile
        // value, LIST answers are scrubbed in place, writes
        // to a sensitive row are swallowed so a guest cannot
        // change the host setting.
        Object patch126Result = interceptPatch126Setting(method, args);
        if (patch126Result != null) {
            return patch126Result;
        }
        if (isPatch126ListCall(method, args)) {
            fixProviderArgs(args);
            try {
                Object result = method.invoke(mBase, args);
                if (result instanceof Bundle) {
                    int changed = scrubSettingsBundle(
                            (Bundle) result, 0);
                    Patch126Marker.mark("SettingsList.scrubbed",
                            changed > 0 ? "PROFILE" : "BY_DESIGN",
                            "rows changed=" + changed);
                } else {
                    Patch126Marker.mark("SettingsList.fallback",
                            "REAL", "non bundle list answer");
                }
                return result;
            } catch (Throwable e) {
                Patch126Marker.mark("SettingsList.fallback",
                        "EMPTY", e.getClass().getSimpleName());
                return new Bundle();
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
        // Runs after the intercepts above, so android_id / device
        // name answers are untouched (they return before this point).
        fixProviderArgs(args);
        // Patch 125: copy filter mode is decided before the real
        // call, from the uri and selection names only.
        int patch125CopyMode = copyMode(method, args);
        try {
            Object result = method.invoke(mBase, args);
            if (patch125CopyMode != 0) {
                result = copyFilterCursor(result, patch125CopyMode, args);
            }
            // Patch 51: log the provider call (measurement only —
            // see ContentProviderStub.traceProviderCall). Settings
            // android_id / device-name intercepts above return before
            // this point, so they are not double-logged here.
            ContentProviderStub.traceProviderCall(method.getName(), args, true);
            return result;
        } catch (Throwable e) {
            ContentProviderStub.traceProviderCall(method.getName(), args, false);
            // Fail open: a provider-call failure must NEVER crash the
            // app (this invoke is the inner frame of the #18 stack:
            // SystemProviderStub.java:86). DeviceConfig reads get an
            // empty Bundle ("no settings found") and fall back to
            // their default, so the Activity resumes. The ERROR line
            // is the proof.
            Throwable cause = e.getCause() == null ? e : e.getCause();
            HookAudit.recordPine("SystemProviderStub." + method.getName(),
                    "ERROR", String.valueOf(cause));
            return safeDefault(method);
        }
    }

    /**
     * Replaces the callingPkg String (args[0], host pkg as before)
     * and fixes every AttributionSource found anywhere in args.
     * Uid policy unchanged from before: always the host uid.
     * Best effort: on Android 10 and below there is no
     * AttributionSource at all, and if the fix itself fails the call
     * below still runs under its own fail-open catch.
     */
    private static void fixProviderArgs(Object[] args) {
        if (args == null || args.length == 0) {
            return;
        }
        if (args[0] instanceof String) {
            args[0] = BlackBoxCore.getHostPkg();
        }
        try {
            String attributionSourceClassName = BRAttributionSource.getRealClass().getName();
            for (Object arg : args) {
                if (arg != null && arg.getClass().getName().equals(attributionSourceClassName)) {
                    ContextCompat.fixAttributionSourceState(arg, BlackBoxCore.getHostUid());
                }
            }
        } catch (Throwable ignored) {
            // Best effort only; see above.
        }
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
        // AuditFix CRS-10: refresh() returns boolean and
        // applyBatch() returns an array; null unboxes/crashes callers.
        if ("refresh".equals(name)) {
            return Boolean.FALSE;
        }
        if ("applyBatch".equals(name) && method.getReturnType().isArray()) {
            return java.lang.reflect.Array.newInstance(
                    method.getReturnType().getComponentType(), 0);
        }
        return null;
    }

    /**
     * Returns a faked Android ID result when the call reads
     * Settings.Secure.ANDROID_ID and this user has a custom one,
     * otherwise null (forward to the real provider as before).
     *
     * The argument layout differs by Android version, so nothing here
     * assumes a fixed position: up to Android 10,
     * call(callingPkg, method, arg, extras); from Android 11,
     * call(callingPkg, attributionSource, method, arg, extras).
     * The old code checked args[1]/args[2], which on Android 11+ is
     * the AttributionSource and the method name — so the intercept
     * never fired and every clone got the phone's real Android ID.
     * The same holds for query(), whose selection args moved into a
     * Bundle ("android:query-arg-sql-selection-args") from Android 11.
     */
    private Object interceptAndroidId(Method method, Object[] args) {
        if (args == null) {
            return null;
        }
        // First find out whether this call even asks for android_id;
        // only then is a record written. (The old code returned
        // early when no profile value was set, before looking at
        // the call — so a genuine android_id read with no profile
        // value would never have been recorded as PASSTHROUGH.)
        boolean wantsAndroidId = wantsSetting(method, args,
                "GET_secure", "android_id")
                || ("query".equals(method.getName())
                        && "android_id".equals(uriSensitiveName(args)));
        if (!wantsAndroidId) {
            return null;
        }
        // Patch 125: a multi name, value only or dump like query
        // is not answered with a single row here. It goes to the
        // real provider and the copy filter replaces the
        // sensitive rows in place (value only included).
        if ("query".equals(method.getName())
                && deferToCopyFilter(args)) {
            return null;
        }
        // Patch 21 (S1-D1): always answer from the holder — the
        // stored value when set, otherwise the per-user derived
        // Android ID. A read with no stored value used to pass
        // through to the real Android ID; that leak is closed.
        String androidId = VirtualUserSettings.effectiveAndroidId();
        HookAudit.recordPine("Settings.Secure.android_id", "PROFILE", preview(androidId));
        if ("call".equals(method.getName())) {
            // SettingsProvider.call answers GET_* with a Bundle whose
            // "value" entry holds the setting.
            Bundle result = new Bundle();
            result.putString("value", androidId);
            return result;
        }
        return singleSettingCursor(args, "android_id", androidId);
    }

    /**
     * Returns a faked device-name result when the call reads
     * Settings.Global.DEVICE_NAME, otherwise null. Unlike the
     * Android ID intercept, this one always answers: the value is
     * the profile name when set, else the neutral "Android" — the
     * phone's real name is never reported. Same position-independent
     * argument scan as interceptAndroidId: call() is
     * ("GET_global", "device_name") and query() carries
     * "device_name" in its selection args.
     */
    private Object interceptDeviceName(Method method, Object[] args) {
        if (args == null) {
            return null;
        }
        // As above, only a genuine DEVICE_NAME read is recorded.
        // This one never passes through: the value is always the
        // profile name, or the neutral "Android" when none is set.
        boolean wantsDeviceName = wantsSetting(method, args,
                "GET_global", "device_name")
                || ("query".equals(method.getName())
                        && "device_name".equals(uriSensitiveName(args)));
        if (!wantsDeviceName) {
            return null;
        }
        if ("query".equals(method.getName())
                && deferToCopyFilter(args)) {
            return null;
        }
        String deviceName = VirtualUserSettings.effectiveDeviceName(
                VirtualUserSettings.getDeviceName());
        HookAudit.recordPine("Settings.Global.DEVICE_NAME", "PROFILE", preview(deviceName));
        if ("call".equals(method.getName())) {
            Bundle result = new Bundle();
            result.putString("value", deviceName);
            return result;
        }
        return singleSettingCursor(args, "device_name", deviceName);
    }

    /**
     * Whether this call/query reads the given setting, with the
     * same position-independent argument scan the intercepts used
     * before: call() is (GET_*, name); query() carries the name in
     * its selection args and the "settings" authority. Other
     * methods never read a setting.
     */
    private static boolean wantsSetting(Method method, Object[] args,
                                        String getMethod, String name) {
        if ("call".equals(method.getName())) {
            for (int i = 0; i + 1 < args.length; i++) {
                if (getMethod.equals(args[i]) && name.equals(args[i + 1])) {
                    return true;
                }
            }
            return false;
        }
        if ("query".equals(method.getName())) {
            ParsedQuery query = parseQuery(args);
            if (query.uri == null
                    || !"settings".equalsIgnoreCase(query.uri.getAuthority())) {
                return false;
            }
            // Selection args and quoted selection literals only.
            // The projection is never a setting name: collecting
            // it here made a value only android_id query look
            // multi name and a name,value dump look filtered.
            return query.selectionArgs.contains(name)
                    || quotedLiterals(query.selection).contains(name);
        }
        return false;
    }


    // ------------------------------------------------------------------
    // Patch 125: settings dump, multi name and uri single reads,
    // plus telephony carriers and siminfo copy filtering.
    //
    // A proven ordinary setting read keeps the old behaviour:
    // android_id and device_name answer from the profile, every
    // other proven single / IN-list name and an ordinary uri
    // single read (content://settings/global/wifi_on) pass
    // through untouched with no copy. Anything not proven to
    // be a positive name-only filter (OR, NOT, LIKE, range,
    // negation, a filter on another column, no filter at all)
    // is copy filtered by default, because it can return rows
    // beyond the named setting: name=? OR 1=1 with an ordinary
    // argument used to pass the whole table through.
    // A dump query with no name filter (projection name,value
    // included), a multi name or value only query that includes
    // a sensitive name, and a uri single read of the form
    // content://settings/secure/android_id used to reach
    // the real provider and leak the real values. Those now
    // copy the real cursor into a MatrixCursor and preserve
    // every ordinary row. A trusted projection (entries
    // exactly _id/name/value, case-insensitive, no duplicates,
    // or the provider default) replaces every value-bearing
    // column on a sensitive row and keeps its _id/name. Any
    // other projection is untrusted: duplicates, aliases,
    // expressions and * can carry the real value in a column
    // the name/value mapping does not cover (value,value;
    // name,value,value AS v; value AS name; value AS _id), so
    // a sensitive row identified by an exact name projection
    // entry is scrubbed in every column, a forced single
    // sensitive row is scrubbed in every column, and with no
    // exact name entry to identify rows by the answer is an
    // empty cursor with the same columns and a marker, never
    // the real cursor. A copy failure answers the same way.
    //
    // The telephony authority reaches this same stub. Carriers
    // and siminfo rows are copy filtered the same way: numeric,
    // MCC and MNC from the profile operator, name from the
    // profile carrier, APN generic, user and password and MMSC
    // empty, ICCID and number and IMSI from the profile. Other
    // columns and rows are preserved.
    // ------------------------------------------------------------------

    private static Uri firstUri(Object[] args) {
        if (args == null) {
            return null;
        }
        for (Object arg : args) {
            if (arg instanceof Uri) {
                return (Uri) arg;
            }
        }
        return null;
    }

    // Parsed IContentProvider.query arguments, relative to the
    // Uri so the callingPkg / AttributionSource prefix (which
    // moved in Android 11) does not matter:
    //   legacy: Uri, projection String[], selection String,
    //           selectionArgs String[], sortOrder String, ...
    //   Bundle: Uri, projection String[], queryArgs Bundle, ...
    //           with android:query-arg-sql-selection[-args]
    // The projection is kept apart from the selection args.
    // The old scan collected every String[] in args, so the
    // projection polluted the name list: projection [value]
    // plus selectionArgs [android_id] looked multi name and
    // leaked through the copy filter (no name column to match),
    // and a dump with projection [name, value] and no selection
    // looked like a filtered two name query and was not copied.
    private static final class ParsedQuery {
        Uri uri;
        String[] projection;
        String selection;
        final java.util.List<String> selectionArgs =
                new ArrayList<String>();
    }

    private static ParsedQuery parseQuery(Object[] args) {
        ParsedQuery query = new ParsedQuery();
        if (args == null) {
            return query;
        }
        int uriIndex = -1;
        for (int i = 0; i < args.length; i++) {
            if (args[i] instanceof Uri) {
                uriIndex = i;
                query.uri = (Uri) args[i];
                break;
            }
        }
        if (uriIndex < 0) {
            return query;
        }
        int next = uriIndex + 1;
        if (next < args.length && args[next] instanceof String[]) {
            query.projection = (String[]) args[next];
            next++;
        } else if (next < args.length && args[next] == null) {
            // Null projection: the next slot is selection/Bundle.
            next++;
        }
        if (next < args.length && args[next] instanceof Bundle) {
            Bundle queryArgs = (Bundle) args[next];
            try {
                query.selection = queryArgs.getString(
                        "android:query-arg-sql-selection");
                String[] selectionArgs = queryArgs.getStringArray(
                        "android:query-arg-sql-selection-args");
                if (selectionArgs != null) {
                    for (String value : selectionArgs) {
                        if (value != null) {
                            query.selectionArgs.add(value);
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        } else {
            if (next < args.length && args[next] instanceof String) {
                query.selection = (String) args[next];
            }
            if (next + 1 < args.length
                    && args[next + 1] instanceof String[]) {
                for (String value : (String[]) args[next + 1]) {
                    if (value != null) {
                        query.selectionArgs.add(value);
                    }
                }
            }
            // args[next + 2] is sortOrder; it names no setting.
        }
        return query;
    }

    // Quoted literals in a selection such as name='android_id'
    // or name IN ('android_id','x'). SQL '' is an escaped quote.
    private static java.util.List<String> quotedLiterals(
            String selection) {
        java.util.List<String> literals = new ArrayList<String>();
        if (selection == null) {
            return literals;
        }
        int i = 0;
        while (i < selection.length()) {
            if (selection.charAt(i) != '\'') {
                i++;
                continue;
            }
            StringBuilder value = new StringBuilder();
            i++;
            while (i < selection.length()) {
                char c = selection.charAt(i);
                if (c == '\'') {
                    if (i + 1 < selection.length()
                            && selection.charAt(i + 1) == '\'') {
                        value.append('\'');
                        i += 2;
                    } else {
                        i++;
                        break;
                    }
                } else {
                    value.append(c);
                    i++;
                }
            }
            literals.add(value.toString());
        }
        return literals;
    }

    private static boolean isSensitiveName(String name) {
        return "android_id".equals(name)
                || "device_name".equals(name)
                || patch126SettingValue(name) != null;
    }

    /**
     * Patch 126 sensitive settings rows and their profile
     * values, or null for an ordinary row. One table drives
     * the single read intercept, the copy filter and the
     * LIST scrub, so every path answers the same value.
     */
    private static String patch126SettingValue(String name) {
        if (name == null) {
            return null;
        }
        if ("boot_count".equals(name)) {
            return Patch126Profile.bootCount();
        }
        if ("bluetooth_name".equals(name)) {
            return VirtualUserSettings.effectiveDeviceName(
                    VirtualUserSettings.getDeviceName());
        }
        if ("bluetooth_address".equals(name)) {
            return Patch126Profile.bluetoothMac();
        }
        if ("default_input_method".equals(name)) {
            return "com.google.android.inputmethod.latin"
                    + "/com.android.inputmethod.latin.LatinIME";
        }
        if ("enabled_accessibility_services".equals(name)
                || "enabled_notification_listeners".equals(name)
                || "lock_screen_owner_info".equals(name)) {
            return "";
        }
        if ("advertising_id".equals(name)) {
            return Patch126Profile.effectiveGaid();
        }
        if ("limit_ad_tracking".equals(name)) {
            return "0";
        }
        if ("adb_enabled".equals(name)
                || "development_settings_enabled".equals(name)) {
            return "0";
        }
        // Patch207Fix16: host-network / host-credential rows
        // answer the empty (unset) shape through the same
        // table, so single read, LIST, copy filter and
        // write-block all agree. Hotspot SSID/passphrase are
        // host credentials; http proxy and private DNS name
        // the host network (LinkProperties already answers
        // no proxy / no private DNS); mock location follows
        // the dev-settings-off shape above; wifi country is
        // unset rather than the host regulatory domain.
        // Functional rows (wifi_on, location_mode,
        // device_provisioned, default-app rows) deliberately
        // stay real: emptying them breaks guest function.
        if ("wifi_ap_ssid".equals(name)
                || "wifi_ap_passphrase".equals(name)
                || "http_proxy".equals(name)
                || "global_http_proxy_host".equals(name)
                || "global_http_proxy_exclusion_list".equals(name)
                || "private_dns_specifier".equals(name)
                || "wifi_country_code".equals(name)) {
            Patch126Marker.mark("Patch207Fix16.Settings",
                    "EMPTY", name);
            return "";
        }
        if ("global_http_proxy_port".equals(name)
                || "mock_location".equals(name)
                || "allow_mock_location".equals(name)) {
            Patch126Marker.mark("Patch207Fix16.Settings",
                    "EMPTY", name);
            return "0";
        }
        return null;
    }

    private static boolean isPatch126ListCall(Method method,
            Object[] args) {
        if (!"call".equals(method.getName()) || args == null) {
            return false;
        }
        for (Object arg : args) {
            if ("LIST_secure".equals(arg)
                    || "LIST_global".equals(arg)
                    || "LIST_system".equals(arg)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Scrub a LIST answer bundle in place. The shape is a
     * list of name and value bundles on current Android, and
     * older shapes carry string entries; both are walked
     * recursively and only sensitive rows change.
     */
    private static int scrubSettingsBundle(Bundle bundle, int depth) {
        int changed = 0;
        if (bundle == null || depth > 4) {
            return 0;
        }
        try {
            Object name = bundle.get("name");
            if (name instanceof String
                    && isSensitiveName((String) name)
                    && bundle.containsKey("value")) {
                bundle.putString("value",
                        sensitiveValue((String) name));
                changed++;
            }
            for (String key : new ArrayList<String>(bundle.keySet())) {
                Object value = bundle.get(key);
                if (value instanceof Bundle) {
                    changed += scrubSettingsBundle(
                            (Bundle) value, depth + 1);
                } else if (value instanceof java.util.List) {
                    java.util.List<?> list = (java.util.List<?>) value;
                    for (int i = 0; i < list.size(); i++) {
                        Object item = list.get(i);
                        if (item instanceof Bundle) {
                            changed += scrubSettingsBundle(
                                    (Bundle) item, depth + 1);
                        } else if (item instanceof String) {
                            String scrubbed = scrubNameEqualsValue(
                                    (String) item);
                            if (scrubbed != null) {
                                try {
                                    @SuppressWarnings("unchecked")
                                    java.util.List<Object> mutable =
                                            (java.util.List<Object>) list;
                                    mutable.set(i, scrubbed);
                                    changed++;
                                } catch (Throwable ignored) {
                                }
                            }
                        }
                    }
                } else if (value instanceof String[]) {
                    String[] array = (String[]) value;
                    for (int i = 0; i < array.length; i++) {
                        String scrubbed =
                                scrubNameEqualsValue(array[i]);
                        if (scrubbed != null) {
                            array[i] = scrubbed;
                            changed++;
                        }
                    }
                } else if (value instanceof String
                        && isSensitiveName(key)) {
                    bundle.putString(key, sensitiveValue(key));
                    changed++;
                }
            }
        } catch (Throwable ignored) {
            // Best effort; the marker count says what changed.
        }
        return changed;
    }

    private static String scrubNameEqualsValue(String entry) {
        if (entry == null) {
            return null;
        }
        int equals = entry.indexOf('=');
        if (equals <= 0) {
            return null;
        }
        String name = entry.substring(0, equals).trim();
        if (!isSensitiveName(name)) {
            return null;
        }
        return name + "=" + sensitiveValue(name);
    }

    /**
     * Single sensitive row reads and writes. Reads answer
     * the profile value in the same shape the provider
     * uses; writes answer success without touching the host
     * row. Multi name and dump queries defer to the copy
     * filter, exactly like android_id.
     */
    private Object interceptPatch126Setting(Method method,
            Object[] args) {
        if (args == null) {
            return null;
        }
        String methodName = method.getName();
        if ("call".equals(methodName)) {
            for (int i = 0; i + 1 < args.length; i++) {
                Object verb = args[i];
                Object name = args[i + 1];
                if (!(verb instanceof String)
                        || !(name instanceof String)) {
                    continue;
                }
                String value = patch126SettingValue((String) name);
                if (value == null) {
                    continue;
                }
                if (((String) verb).startsWith("GET_")) {
                    Bundle result = new Bundle();
                    result.putString("value", value);
                    Patch126Marker.mark("SettingsRows.scrubbed",
                            "PROFILE", "GET " + name);
                    return result;
                }
                if (((String) verb).startsWith("PUT_")) {
                    Patch126Marker.mark("SettingsRows.writeBlocked",
                            "FAKE", "PUT " + name);
                    return new Bundle();
                }
            }
            return null;
        }
        if ("query".equals(methodName)) {
            String uriName = uriSingleName(args);
            if (uriName != null
                    && patch126SettingValue(uriName) != null
                    && !deferToCopyFilter(args)) {
                Patch126Marker.mark("SettingsRows.scrubbed",
                        "PROFILE", "query " + uriName);
                return singleSettingCursor(args, uriName,
                        patch126SettingValue(uriName));
            }
            ParsedQuery query = parseQuery(args);
            java.util.List<String> proven = provenPositiveNames(query);
            if (proven != null && proven.size() == 1
                    && patch126SettingValue(proven.get(0)) != null
                    && !deferToCopyFilter(args)) {
                Patch126Marker.mark("SettingsRows.scrubbed",
                        "PROFILE", "query " + proven.get(0));
                return singleSettingCursor(args, proven.get(0),
                        patch126SettingValue(proven.get(0)));
            }
            // Patch 126 item 1.40: a sensitive name anywhere
            // in the uri path, multi user shapes included,
            // defers to the copy filter through copyMode.
            return null;
        }
        if ("insert".equals(methodName)
                || "update".equals(methodName)
                || "delete".equals(methodName)) {
            String uriName = uriSingleName(args);
            boolean sensitive = uriName != null
                    && isSensitiveName(uriName);
            if (!sensitive) {
                for (Object arg : args) {
                    if (arg instanceof android.content.ContentValues) {
                        Object value = ((android.content.ContentValues)
                                arg).get("name");
                        if (value instanceof String
                                && isSensitiveName((String) value)) {
                            sensitive = true;
                            break;
                        }
                    }
                }
            }
            if (sensitive) {
                Patch126Marker.mark("SettingsRows.writeBlocked",
                        "FAKE", methodName + " sensitive row");
                if ("insert".equals(methodName)) {
                    Uri uri = firstUri(args);
                    return uri != null ? uri
                            : Uri.parse("content://settings/secure");
                }
                return Integer.valueOf(0);
            }
        }
        return null;
    }

    // content://settings/secure/android_id or
    // content://settings/global/device_name (extra trailing
    // segments still name the same single setting). A sensitive
    // name under any settings table counts: the row, if the
    // provider returns one, is the sensitive setting.
    private static String uriSensitiveName(Object[] args) {
        String name = uriSingleName(args);
        return name != null && isSensitiveName(name) ? name : null;
    }

    // The setting named by a uri of the form
    // content://settings/<table>/<name>[/...], or null when
    // the uri names no single setting.
    private static String uriSingleName(Object[] args) {
        Uri uri = firstUri(args);
        if (uri == null
                || !"settings".equalsIgnoreCase(uri.getAuthority())) {
            return null;
        }
        java.util.List<String> segments = uri.getPathSegments();
        if (segments == null || segments.size() < 2) {
            return null;
        }
        if (isSettingsTable(segments.get(0))) {
            return segments.get(1);
        }
        // Patch 126 item 1.40: multi user uri shapes carry a
        // user segment before the table. The first table
        // segment still names the setting after it.
        for (int i = 0; i + 1 < segments.size(); i++) {
            if (isSettingsTable(segments.get(i))) {
                return segments.get(i + 1);
            }
        }
        return null;
    }

    private static boolean isSettingsTable(String segment) {
        return "secure".equals(segment) || "global".equals(segment)
                || "system".equals(segment) || "config".equals(segment);
    }

    private static int uriSegmentCount(Object[] args) {
        Uri uri = firstUri(args);
        if (uri == null) {
            return 0;
        }
        java.util.List<String> segments = uri.getPathSegments();
        return segments == null ? 0 : segments.size();
    }

    // A selection proven to return only the named settings:
    // exactly name = ? / name = 'literal' / name IN (positive
    // ? and literal list), optionally parenthesised, with the
    // placeholders consuming every selection arg. Anything
    // else (OR, AND, NOT, LIKE/GLOB, range, negation, another
    // column, a subquery, COLLATE, leftover args) is not
    // proven and returns null, so the query is copy filtered
    // by default. The returned list is the requested names in
    // order, duplicates kept.
    private static final java.util.regex.Pattern NAME_EQ_PATTERN =
            java.util.regex.Pattern.compile(
                    "^\\s*(?:[A-Za-z_][A-Za-z0-9_]*\\.)?"
                            + "(?:name|\"name\"|`name`|\\[name\\])"
                            + "\\s*=\\s*(\\?|'(?:[^']|'')*')\\s*$",
                    java.util.regex.Pattern.CASE_INSENSITIVE);
    private static final java.util.regex.Pattern NAME_IN_PATTERN =
            java.util.regex.Pattern.compile(
                    "^\\s*(?:[A-Za-z_][A-Za-z0-9_]*\\.)?"
                            + "(?:name|\"name\"|`name`|\\[name\\])"
                            + "\\s+IN\\s*\\(\\s*"
                            + "((?:\\?|'(?:[^']|'')*')"
                            + "(?:\\s*,\\s*(?:\\?|'(?:[^']|'')*'))*)"
                            + "\\s*\\)\\s*$",
                    java.util.regex.Pattern.CASE_INSENSITIVE);

    private static java.util.List<String> provenPositiveNames(
            ParsedQuery query) {
        if (query.selection == null
                || query.selection.trim().isEmpty()) {
            return null;
        }
        String selection = stripOuterParens(query.selection.trim());
        String items = null;
        java.util.regex.Matcher matcher =
                NAME_EQ_PATTERN.matcher(selection);
        if (matcher.matches()) {
            items = matcher.group(1);
        } else {
            matcher = NAME_IN_PATTERN.matcher(selection);
            if (!matcher.matches()) {
                return null;
            }
            items = matcher.group(1);
        }
        java.util.List<String> names = new ArrayList<String>();
        int argIndex = 0;
        int i = 0;
        while (i < items.length()) {
            char c = items.charAt(i);
            if (c == '?') {
                if (argIndex >= query.selectionArgs.size()
                        || query.selectionArgs.get(argIndex) == null) {
                    return null;
                }
                names.add(query.selectionArgs.get(argIndex));
                argIndex++;
                i++;
            } else if (c == '\'') {
                StringBuilder value = new StringBuilder();
                i++;
                boolean closed = false;
                while (i < items.length()) {
                    char ch = items.charAt(i);
                    if (ch == '\'') {
                        if (i + 1 < items.length()
                                && items.charAt(i + 1) == '\'') {
                            value.append('\'');
                            i += 2;
                        } else {
                            i++;
                            closed = true;
                            break;
                        }
                    } else {
                        value.append(ch);
                        i++;
                    }
                }
                if (!closed) {
                    return null;
                }
                names.add(value.toString());
            } else {
                i++;
            }
        }
        if (names.isEmpty()
                || argIndex != query.selectionArgs.size()) {
            return null;
        }
        return names;
    }

    private static String stripOuterParens(String selection) {
        String result = selection;
        while (result.length() >= 2 && result.charAt(0) == '('
                && result.charAt(result.length() - 1) == ')') {
            int depth = 0;
            boolean wraps = true;
            boolean inLiteral = false;
            for (int i = 0; i < result.length(); i++) {
                char c = result.charAt(i);
                if (inLiteral) {
                    if (c == '\'') {
                        if (i + 1 < result.length()
                                && result.charAt(i + 1) == '\'') {
                            i++;
                        } else {
                            inLiteral = false;
                        }
                    }
                    continue;
                }
                if (c == '\'') {
                    inLiteral = true;
                } else if (c == '(') {
                    depth++;
                } else if (c == ')') {
                    depth--;
                    if (depth == 0 && i != result.length() - 1) {
                        wraps = false;
                        break;
                    }
                }
            }
            if (!wraps || depth != 0 || inLiteral) {
                break;
            }
            result = result.substring(1, result.length() - 1).trim();
        }
        return result;
    }

    private static boolean selectionAbsent(ParsedQuery query) {
        return (query.selection == null
                || query.selection.trim().isEmpty())
                && query.selectionArgs.isEmpty();
    }

    // Whether this settings query can return a sensitive row.
    // Only a proven positive name-only filter naming no
    // sensitive setting, and an ordinary uri single read with
    // no selection (or a proven ordinary one), cannot. A
    // sensitive uri name, extra uri segments, an unproven
    // selection and a dump all can, whatever ordinary name
    // the caller also mentioned.
    private static boolean couldIncludeSensitive(Object[] args,
                                                 ParsedQuery query) {
        String uriName = uriSingleName(args);
        if (uriName != null && isSensitiveName(uriName)) {
            return true;
        }
        if (uriSegmentCount(args) > 2) {
            return true;
        }
        java.util.List<String> proven = provenPositiveNames(query);
        if (proven != null) {
            for (String name : proven) {
                if (isSensitiveName(name)) {
                    return true;
                }
            }
            return false;
        }
        if (uriName != null && uriSegmentCount(args) == 2
                && selectionAbsent(query)) {
            // Ordinary uri single read, e.g.
            // content://settings/global/wifi_on: the provider
            // returns that one ordinary row, untouched.
            return false;
        }
        return true;
    }

    // Trusted projection: the provider default (null / empty)
    // or entries exactly _id/name/value, case-insensitive,
    // with no duplicates. Duplicates, aliases, expressions,
    // quoted or qualified names and * are untrusted, because
    // any of them can carry the real value in a column the
    // plain name/value mapping does not replace.
    private static boolean projectionTrusted(String[] projection) {
        if (projection == null || projection.length == 0) {
            return true;
        }
        java.util.Set<String> seen =
                new java.util.HashSet<String>();
        for (String entry : projection) {
            if (entry == null) {
                return false;
            }
            String column = entry.trim()
                    .toLowerCase(java.util.Locale.US);
            if (!"_id".equals(column) && !"name".equals(column)
                    && !"value".equals(column)) {
                return false;
            }
            if (!seen.add(column)) {
                return false;
            }
        }
        return true;
    }

    // Positions of projection entries exactly "name"
    // (case-insensitive). Only those positions are known to
    // carry the genuine setting name; a cursor column called
    // name can be value AS name.
    private static java.util.List<Integer> exactNameIndices(
            String[] projection) {
        java.util.List<Integer> indices =
                new ArrayList<Integer>();
        if (projection != null) {
            for (int i = 0; i < projection.length; i++) {
                if (projection[i] != null
                        && "name".equalsIgnoreCase(
                                projection[i].trim())) {
                    indices.add(Integer.valueOf(i));
                }
            }
        }
        return indices;
    }

    private static int starIndex(String[] projection) {
        if (projection != null) {
            for (int i = 0; i < projection.length; i++) {
                if (projection[i] == null) {
                    continue;
                }
                String entry = projection[i].trim();
                if ("*".equals(entry) || entry.endsWith(".*")) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static boolean projectionHas(String[] projection,
                                         String column) {
        if (projection == null) {
            return false;
        }
        for (String entry : projection) {
            if (entry != null && column.equalsIgnoreCase(entry.trim())) {
                return true;
            }
        }
        return false;
    }

    // A sensitive query the single row intercept must not answer
    // itself: anything that is not one forced sensitive row
    // (multi name, dump, an unproven selection such as
    // name=? OR 1=1, a uri/selection conflict), a duplicate or
    // otherwise untrusted projection, or a value bearing
    // projection with no name column (value only: the copy
    // filter replaces the value and keeps any _id). Only a
    // trusted projection with a name column, or the provider
    // default, is shaped by the intercept itself.
    private static boolean deferToCopyFilter(Object[] args) {
        ParsedQuery query = parseQuery(args);
        int[] distinct = new int[1];
        if (forcedSensitiveName(args, distinct) == null) {
            return true;
        }
        java.util.List<String> proven = provenPositiveNames(query);
        if (proven != null && proven.size() != 1) {
            return true;
        }
        if (!projectionTrusted(query.projection)) {
            return true;
        }
        String[] projection = query.projection;
        if (projection == null || projection.length == 0) {
            return false;
        }
        return !projectionHas(projection, "name");
    }

    // Single sensitive row shaped to the requested projection,
    // so a position based reader sees the column it asked for.
    private static MatrixCursor singleSettingCursor(
            Object[] args, String name, String value) {
        String[] projection = parseQuery(args).projection;
        String[] columns = projection != null && projection.length > 0
                ? projection : new String[]{"_id", "name", "value"};
        MatrixCursor cursor = new MatrixCursor(columns);
        Object[] row = new Object[columns.length];
        for (int i = 0; i < columns.length; i++) {
            String column = columns[i] == null ? ""
                    : columns[i].trim();
            if ("_id".equalsIgnoreCase(column)) {
                row[i] = Integer.valueOf(0);
            } else if ("name".equalsIgnoreCase(column)) {
                row[i] = name;
            } else if ("value".equalsIgnoreCase(column)) {
                row[i] = value;
            } else {
                row[i] = null;
            }
        }
        cursor.addRow(row);
        return cursor;
    }

    private static int copyMode(Method method, Object[] args) {
        // 0 none, 1 settings, 2 telephony.
        try {
            if (!"query".equals(method.getName())) {
                return 0;
            }
            ParsedQuery query = parseQuery(args);
            Uri uri = query.uri;
            if (uri == null || uri.getAuthority() == null) {
                return 0;
            }
            if ("settings".equalsIgnoreCase(uri.getAuthority())) {
                // Copy filter by default; only a proven
                // ordinary read passes through untouched. A
                // single sensitive name with a trusted name
                // column never reaches here: the intercept
                // above already answered it.
                return couldIncludeSensitive(args, query) ? 1 : 0;
            }
            if ("telephony".equalsIgnoreCase(uri.getAuthority())) {
                String path = uri.getPath();
                if (path != null && (path.contains("carriers")
                        || path.contains("siminfo"))) {
                    return 2;
                }
            }
        } catch (Throwable ignored) {
            // A settings query whose shape cannot be read is
            // copy filtered rather than passed through: the
            // copy filter fails closed on its own if it also
            // cannot map the rows.
            try {
                Uri uri = firstUri(args);
                if (uri != null && "settings".equalsIgnoreCase(
                        uri.getAuthority())) {
                    return 1;
                }
            } catch (Throwable ignoredAgain) {
            }
        }
        return 0;
    }

    // The one sensitive name every returned row is known to be,
    // for a cursor with no name column (value only) and for
    // scrubbing an untrusted projection. Only a uri single
    // sensitive name with no selection, or a proven positive
    // name-only filter naming exactly one distinct sensitive
    // setting (and no conflicting uri name), qualifies; a
    // dump, a multi name query, an unproven selection such as
    // name=? OR 1=1 and a uri/selection conflict map to no
    // single name.
    private static String forcedSensitiveName(Object[] args,
                                              int[] distinctOut) {
        ParsedQuery query = parseQuery(args);
        java.util.Set<String> requested =
                new java.util.HashSet<String>();
        requested.addAll(query.selectionArgs);
        requested.addAll(quotedLiterals(query.selection));
        String uriName = uriSingleName(args);
        if (uriName != null) {
            requested.add(uriName);
        }
        distinctOut[0] = requested.size();
        java.util.List<String> proven = provenPositiveNames(query);
        if (uriName != null && isSensitiveName(uriName)) {
            if (selectionAbsent(query)) {
                return uriName;
            }
            if (proven != null
                    && new java.util.HashSet<String>(proven).size() == 1
                    && uriName.equals(proven.get(0))) {
                return uriName;
            }
            return null;
        }
        if (proven == null || uriName != null
                || uriSegmentCount(args) > 2) {
            return null;
        }
        java.util.Set<String> distinct =
                new java.util.HashSet<String>(proven);
        if (distinct.size() != 1) {
            return null;
        }
        String only = proven.get(0);
        return isSensitiveName(only) ? only : null;
    }

    private static String sensitiveValue(String name) {
        if ("android_id".equals(name)) {
            return VirtualUserSettings.effectiveAndroidId();
        }
        String patch126 = patch126SettingValue(name);
        if (patch126 != null) {
            return patch126;
        }
        return VirtualUserSettings.effectiveDeviceName(
                VirtualUserSettings.getDeviceName());
    }

    // How a settings row is scrubbed in the copy filter.
    private static final int APPLY_TRUSTED = 0;
    private static final int APPLY_UNTRUSTED_IDENTIFIED = 1;
    private static final int APPLY_FORCED_SCRUB_ALL = 2;
    private static final int APPLY_FAIL_CLOSED = 3;

    private static boolean cursorMatchesProjection(
            String[] projection, String[] columns) {
        if (projection == null || columns == null
                || projection.length != columns.length) {
            return false;
        }
        for (int i = 0; i < projection.length; i++) {
            if (projection[i] == null || columns[i] == null
                    || !projection[i].trim().equalsIgnoreCase(
                            columns[i].trim())) {
                return false;
            }
        }
        return true;
    }

    private static boolean cursorExactUnique(String[] columns) {
        if (columns == null || columns.length == 0) {
            return false;
        }
        java.util.Set<String> seen =
                new java.util.HashSet<String>();
        for (String column : columns) {
            if (column == null) {
                return false;
            }
            String name = column.trim()
                    .toLowerCase(java.util.Locale.US);
            if (!"_id".equals(name) && !"name".equals(name)
                    && !"value".equals(name)) {
                return false;
            }
            if (!seen.add(name)) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasValueBearingColumn(String[] columns) {
        for (String column : columns) {
            if (column == null
                    || (!"_id".equalsIgnoreCase(column.trim())
                            && !"name".equalsIgnoreCase(
                                    column.trim()))) {
                return true;
            }
        }
        return false;
    }

    private static Object copyFilterCursor(Object result, int mode,
                                           Object[] args) {
        String[] columns = new String[]{"_id", "name", "value"};
        android.database.Cursor cursor = null;
        try {
            if (!(result instanceof android.database.Cursor)) {
                return result;
            }
            cursor = (android.database.Cursor) result;
            String[] realColumns = cursor.getColumnNames();
            if (realColumns != null && realColumns.length > 0) {
                columns = realColumns;
            }
            String forcedName = null;
            int applyMode = APPLY_TRUSTED;
            java.util.List<Integer> nameIndices =
                    new ArrayList<Integer>();
            if (mode == 1) {
                ParsedQuery query = parseQuery(args);
                int[] distinct = new int[1];
                forcedName = forcedSensitiveName(args, distinct);
                nameIndices = exactNameIndices(query.projection);
                applyMode = settingsApplyMode(query, columns,
                        forcedName, nameIndices);
                if (applyMode == APPLY_FAIL_CLOSED) {
                    // The rows cannot be mapped to settings
                    // safely: no exact name projection entry
                    // identifies them, or the cursor columns
                    // do not match the projection they were
                    // asked for. A value bearing dump / multi /
                    // aliased / masquerade (value AS name)
                    // cursor would leak, so fail closed with
                    // the same columns, never the real cursor.
                    Patch125Marker.mark(
                            "Provider.settingsCopyFailClosed",
                            "EMPTY", "cols=" + columns.length
                                    + " distinct=" + distinct[0]
                                    + " trusted="
                                    + (projectionTrusted(
                                            query.projection)
                                            ? 1 : 0)
                                    + " exactName="
                                    + nameIndices.size());
                    return new MatrixCursor(columns);
                }
            }
            MatrixCursor copy = new MatrixCursor(columns);
            try {
                Bundle extras = cursor.getExtras();
                if (extras != null) {
                    copy.setExtras(extras);
                }
            } catch (Throwable ignored) {
            }
            int rows = 0;
            if (cursor.moveToFirst()) {
                do {
                    Object[] row = new Object[columns.length];
                    int[] types = new int[columns.length];
                    for (int i = 0; i < columns.length; i++) {
                        try {
                            types[i] = cursor.getType(i);
                        } catch (Throwable ignored) {
                            types[i] = android.database.Cursor
                                    .FIELD_TYPE_NULL;
                        }
                        row[i] = cursorValue(cursor, i);
                    }
                    if (mode == 1) {
                        applySettingsRow(columns, row, forcedName,
                                applyMode, nameIndices);
                    } else {
                        applyTelephonyRow(columns, row, types);
                    }
                    copy.addRow(row);
                    rows++;
                } while (cursor.moveToNext());
            }
            Patch125Marker.mark(
                    mode == 1 ? "Provider.settingsCopy"
                            : "Provider.telephonyCopy",
                    "PROFILE", "rows=" + rows
                            + (mode == 1
                                    ? " apply=" + applyMode : ""));
            return copy;
        } catch (Throwable e) {
            Patch125Marker.mark(
                    mode == 1 ? "Provider.settingsCopyFail"
                            : "Provider.telephonyCopyFail",
                    "EMPTY", e.getClass().getSimpleName());
            return new MatrixCursor(columns);
        } finally {
            try {
                if (cursor != null) {
                    cursor.close();
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static int settingsApplyMode(ParsedQuery query,
                                         String[] columns,
                                         String forcedName,
                                         java.util.List<Integer>
                                                 nameIndices) {
        String[] projection = query.projection;
        boolean trusted = projectionTrusted(projection);
        if (forcedName != null) {
            // Every row is the one sensitive setting. A trusted
            // projection whose cursor columns match it keeps
            // _id/name and replaces every value-bearing column;
            // anything else (duplicate, alias, masquerade, *,
            // a cursor that does not match its projection) is
            // scrubbed in every column, because the real value
            // can sit in any of them.
            if (trusted && (projection == null
                    || projection.length == 0)) {
                return cursorExactUnique(columns)
                        ? APPLY_TRUSTED : APPLY_FORCED_SCRUB_ALL;
            }
            if (trusted && cursorMatchesProjection(
                    projection, columns)) {
                return APPLY_TRUSTED;
            }
            return APPLY_FORCED_SCRUB_ALL;
        }
        if (trusted) {
            if (projection == null || projection.length == 0) {
                if (!cursorExactUnique(columns)) {
                    return APPLY_FAIL_CLOSED;
                }
                return projectionHas(columns, "name")
                        || !hasValueBearingColumn(columns)
                        ? APPLY_TRUSTED : APPLY_FAIL_CLOSED;
            }
            if (cursorMatchesProjection(projection, columns)) {
                return projectionHas(columns, "name")
                        || !hasValueBearingColumn(columns)
                        ? APPLY_TRUSTED : APPLY_FAIL_CLOSED;
            }
            // Cursor columns do not match the trusted
            // projection they were asked for (extra or
            // duplicated value columns): fall through to the
            // untrusted identification below.
        }
        // Untrusted projection, or a cursor that does not match
        // its projection: sensitive rows are identified only by
        // an exact name projection entry before any * (a *
        // before it shifts its position), at a cursor column
        // really called name, with one cursor column per
        // projection entry (a * after it may expand further).
        // With no such entry the rows cannot be mapped, so
        // fail closed rather than guess from a cursor column
        // name that value AS name can fake.
        int star = starIndex(projection);
        java.util.List<Integer> usable =
                new ArrayList<Integer>();
        for (Integer index : nameIndices) {
            if (star < 0 || index.intValue() < star) {
                usable.add(index);
            }
        }
        if (usable.isEmpty() || projection == null) {
            return APPLY_FAIL_CLOSED;
        }
        if (star < 0 && columns.length != projection.length) {
            return APPLY_FAIL_CLOSED;
        }
        if (star >= 0 && columns.length < projection.length) {
            return APPLY_FAIL_CLOSED;
        }
        for (Integer index : usable) {
            int i = index.intValue();
            if (i >= columns.length || columns[i] == null
                    || !"name".equalsIgnoreCase(columns[i].trim())) {
                return APPLY_FAIL_CLOSED;
            }
        }
        nameIndices.retainAll(usable);
        return APPLY_UNTRUSTED_IDENTIFIED;
    }

    private static Object cursorValue(
            android.database.Cursor cursor, int index) {
        try {
            int type = cursor.getType(index);
            if (type == android.database.Cursor.FIELD_TYPE_INTEGER) {
                return Long.valueOf(cursor.getLong(index));
            }
            if (type == android.database.Cursor.FIELD_TYPE_FLOAT) {
                return Double.valueOf(cursor.getDouble(index));
            }
            if (type == android.database.Cursor.FIELD_TYPE_BLOB) {
                return cursor.getBlob(index);
            }
            if (type == android.database.Cursor.FIELD_TYPE_STRING) {
                return cursor.getString(index);
            }
            return null;
        } catch (Throwable ignored) {
            try {
                return cursor.getString(index);
            } catch (Throwable ignoredAgain) {
                return null;
            }
        }
    }

    private static void applySettingsRow(String[] columns, Object[] row,
                                         String forcedName,
                                         int applyMode,
                                         java.util.List<Integer>
                                                 nameIndices) {
        if (applyMode == APPLY_FORCED_SCRUB_ALL) {
            // Forced single sensitive setting behind an
            // untrusted projection: the real value can be in
            // any column (value AS name, value AS _id,
            // duplicated value), so every column is the fake.
            String fake = sensitiveValue(forcedName);
            for (int i = 0; i < row.length; i++) {
                row[i] = fake;
            }
            return;
        }
        if (applyMode == APPLY_UNTRUSTED_IDENTIFIED) {
            // Identified only by an exact name projection
            // entry; every column of a sensitive row is
            // scrubbed, because an aliased or duplicated
            // value column beside the plain one would
            // otherwise keep the real value. Ordinary rows
            // are preserved exactly.
            String sensitive = null;
            for (Integer index : nameIndices) {
                int i = index.intValue();
                if (i < row.length && row[i] instanceof String
                        && isSensitiveName((String) row[i])) {
                    sensitive = (String) row[i];
                    break;
                }
            }
            if (sensitive == null) {
                return;
            }
            String fake = sensitiveValue(sensitive);
            for (int i = 0; i < row.length; i++) {
                row[i] = fake;
            }
            return;
        }
        // Trusted projection: replace every value-bearing
        // column (anything but _id/name) on a sensitive row,
        // keeping _id and name. A forced row is sensitive
        // whatever its name cell says.
        String sensitive = forcedName;
        if (sensitive == null) {
            for (int i = 0; i < columns.length; i++) {
                if (columns[i] != null
                        && "name".equalsIgnoreCase(
                                columns[i].trim())
                        && row[i] instanceof String
                        && isSensitiveName((String) row[i])) {
                    sensitive = (String) row[i];
                    break;
                }
            }
        }
        if (sensitive == null) {
            return;
        }
        String fake = sensitiveValue(sensitive);
        for (int i = 0; i < columns.length; i++) {
            if (columns[i] == null
                    || (!"_id".equalsIgnoreCase(columns[i].trim())
                            && !"name".equalsIgnoreCase(
                                    columns[i].trim()))) {
                row[i] = fake;
            }
        }
    }

    // Keep the column type: a string mnc keeps its leading zero
    // ("01"), an integer mnc stays an integer.
    private static Object codePart(String code, int from, int to,
                                   int type, boolean forceString) {
        if (code.length() < to || code.length() <= from) {
            return "";
        }
        String part = code.substring(from, to);
        if (forceString
                || type == android.database.Cursor.FIELD_TYPE_STRING) {
            return part;
        }
        return parseIntOrString(part);
    }

    private static void applyTelephonyRow(String[] columns, Object[] row,
                                          int[] types) {
        String code = VirtualUserSettings.effectiveOperatorCode();
        if (code == null) {
            code = "";
        }
        String alpha = VirtualUserSettings.operatorAlphaName();
        if (alpha == null || alpha.isEmpty()) {
            alpha = "Carrier";
        }
        for (int i = 0; i < columns.length; i++) {
            String column = columns[i] == null ? ""
                    : columns[i].trim().toLowerCase(java.util.Locale.US);
            if ("numeric".equals(column)) {
                row[i] = code;
            } else if ("mcc".equals(column)) {
                row[i] = codePart(code, 0, 3, types[i], false);
            } else if ("mnc".equals(column)) {
                row[i] = codePart(code, 3, code.length(),
                        types[i], false);
            } else if ("mcc_string".equals(column)) {
                row[i] = codePart(code, 0, 3, types[i], true);
            } else if ("mnc_string".equals(column)) {
                row[i] = codePart(code, 3, code.length(),
                        types[i], true);
            } else if ("name".equals(column)
                    || "display_name".equals(column)
                    || "carrier_name".equals(column)) {
                row[i] = alpha;
            } else if ("apn".equals(column)) {
                row[i] = "internet";
            } else if ("user".equals(column)
                    || "password".equals(column)
                    || "mmsc".equals(column)) {
                row[i] = "";
            } else if ("iccid".equals(column)
                    || "icc_id".equals(column)) {
                row[i] = VirtualUserSettings.effectiveSimSerial();
            } else if ("number".equals(column)) {
                row[i] = VirtualUserSettings.effectiveLine1Number();
            } else if ("imsi".equals(column)) {
                row[i] = VirtualUserSettings.effectiveImsi();
            }
        }
    }

    private static Object parseIntOrString(String value) {
        try {
            return Integer.valueOf(Integer.parseInt(value));
        } catch (Throwable ignored) {
            return value;
        }
    }

    private static String preview(String value) {
        if (value == null) {
            return "-";
        }
        return value.length() > 48 ? value.substring(0, 48) : value;
    }
}
