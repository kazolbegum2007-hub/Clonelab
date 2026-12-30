package top.niunaijun.blackbox.utils;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Patch 142: guest-safe SharedPreferences.
 *
 * Diagnostics #17 root cause: in a guest (:pN) process,
 * Context.getSharedPreferences() throws IllegalStateException
 * ("SharedPreferences in credential encrypted storage are not
 * available until after user (id 0) is unlocked"). That throw
 * killed Mako's Application instantiation (our own
 * isHideXposed prefs read inside newApplication) and also made
 * applyUserProfile fail in the guest, risking profile values
 * not being applied.
 *
 * Fix: these prefs live in device-protected storage, which is
 * readable in every process. Existing credential-encrypted
 * values are migrated once, the first time a process that can
 * read them (the host) asks. Until migration has run, a guest
 * read returns the device-protected file as-is (defaults);
 * BlackBoxLoader.attachBaseContext warms both files up in the
 * host process before any guest starts, so in practice the
 * guest always sees the migrated real values. Never throws
 * for the credential-locked case.
 */
public final class GuestSafePrefs {

    private static final String TAG = "GuestSafePrefs";
    private static final String MIGRATED_KEY = "__guest_safe_migrated_v1";

    private GuestSafePrefs() {
    }

    public static synchronized SharedPreferences get(Context context, String name) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            // API 21-23: no device-protected storage and no
            // credential-lock throw either; plain prefs are
            // readable in guest processes there.
            return context.getSharedPreferences(name, Context.MODE_PRIVATE);
        }
        SharedPreferences device = context
                .createDeviceProtectedStorageContext()
                .getSharedPreferences(name, Context.MODE_PRIVATE);
        if (!device.getBoolean(MIGRATED_KEY, false)) {
            migrate(context, name, device);
        }
        return device;
    }

    private static void migrate(Context context, String name,
                                SharedPreferences device) {
        try {
            SharedPreferences credential = context.getSharedPreferences(
                    name, Context.MODE_PRIVATE);
            Map<String, ?> all = credential.getAll();
            SharedPreferences.Editor edit = device.edit();
            if (all != null) {
                for (Map.Entry<String, ?> entry : all.entrySet()) {
                    Object value = entry.getValue();
                    if (value instanceof String) {
                        edit.putString(entry.getKey(), (String) value);
                    } else if (value instanceof Boolean) {
                        edit.putBoolean(entry.getKey(), (Boolean) value);
                    } else if (value instanceof Integer) {
                        edit.putInt(entry.getKey(), (Integer) value);
                    } else if (value instanceof Long) {
                        edit.putLong(entry.getKey(), (Long) value);
                    } else if (value instanceof Float) {
                        edit.putFloat(entry.getKey(), (Float) value);
                    } else if (value instanceof Set) {
                        Set<String> copy = new HashSet<String>();
                        for (Object item : (Set<?>) value) {
                            if (item instanceof String) {
                                copy.add((String) item);
                            }
                        }
                        edit.putStringSet(entry.getKey(), copy);
                    }
                }
            }
            edit.putBoolean(MIGRATED_KEY, true);
            if (!edit.commit()) {
                Slog.w(TAG, "prefs migration commit failed: " + name);
                return;
            }
            Slog.w(TAG, "migrated prefs to device-protected storage: " + name
                    + " entries=" + (all != null ? all.size() : 0));
        } catch (IllegalStateException locked) {
            // Guest process before host migration: leave the flag
            // unset so the host migrates on its next start. The
            // device-protected file is still readable here.
            Slog.w(TAG, "credential prefs locked, serving device-protected: "
                    + name);
        } catch (Throwable t) {
            Slog.w(TAG, "prefs migration failed for " + name, t);
        }
    }
}
