package top.niunaijun.blackbox.app;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;
import android.os.LocaleList;
import android.os.Process;
import android.os.UserHandle;
import android.view.Display;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.fake.hook.Patch131Marker;

/**
 * Patch 126 light profile snapshot plus derived helpers.
 *
 * This is deliberately NOT a second profile store. Every value
 * still comes from VirtualUserSettings effective getters (the
 * one source the profile screen fills), so a model, country or
 * operator change moves every derived value with it and no
 * hook invents a mismatched hard coded value. The only state
 * held here is what Bcore cannot read back from the holder:
 * the timezone and locale the loader applied through the Java
 * defaults before the guest Application was created. Those
 * are captured once, after applyUserProfile, in
 * BActivityThread; before that capture every snapshot getter
 * returns null and callers pass the real value through with a
 * fallback marker instead of guessing.
 *
 * Derived values are seed stable: the seed is the profile
 * Android ID plus the effective model, so the same profile
 * answers the same Bluetooth MAC, boot count, baseband shape
 * and Widevine certificate shape on every launch, two users
 * differ, and a profile change re rolls them. Nothing here
 * throws.
 */
public final class Patch126Profile {
    private static volatile String sTimezoneId;
    private static volatile String sLocaleTag;
    private static volatile boolean sCaptured;
    private static volatile boolean sCaptureIsProfile;
    private static volatile String sPreLoaderTimezoneId;
    private static volatile boolean sPreLoaderNoted;
    // Patch 127: early snapshot seed state. The snapshot zone
    // and tag are what preloadGuest applied before bind; the
    // host zone and locale are what the process had before
    // that, kept so a stale snapshot (profile changed since
    // the snapshot was written) can be discarded at capture
    // time and the host defaults restored instead of serving
    // the old profile zone as current.
    private static volatile boolean sSnapshotSeeded;
    private static volatile String sSnapshotTimezoneId;
    private static volatile String sSnapshotLocaleTag;
    private static volatile String sSnapshotCountry;
    private static volatile String sHostTimezoneBeforeSeed;
    private static volatile Locale sHostLocaleBeforeSeed;

    private Patch126Profile() {
    }

    /**
     * Note the Java default timezone before the loader runs.
     * Called from Patch126IdentityHook.install, which runs in
     * bind before onBeforeCreateApplication applies the
     * profile. This is the host zone snapshot that lets
     * captureDefaults tell a loader set zone apart from the
     * host default leaking through when the profile carries
     * no timezone setting. First note wins per process.
     */
    public static void notePreLoaderDefaults() {
        try {
            if (sPreLoaderNoted) {
                return;
            }
            sPreLoaderNoted = true;
            TimeZone tz = TimeZone.getDefault();
            sPreLoaderTimezoneId = tz == null ? null : tz.getID();
        } catch (Throwable ignored) {
        }
    }

    /**
     * Patch 127: seed the timezone and locale snapshot from
     * the early profile snapshot, before bind and hooks, and
     * apply them as the Java defaults the same way the loader
     * later does. The first timezone or locale read in the
     * early window then answers the profile value instead of
     * the host fallback. A null zone or tag seeds nothing for
     * that channel and restores the host default a prior seed
     * replaced. captureDefaults re-checks the seed against
     * the loader and discards it if the profile moved on.
     *
     * Audit fix (recycled re-init): re-seeding is allowed. A
     * process recycled for another user (or re-initialised
     * for the same user after a profile change) before bind
     * must not keep the prior user timezone and locale while
     * the holder is re-seeded for the new user: the old
     * first-seed-wins guard did exactly that and the preload
     * marker still claimed the new user values. The true
     * host defaults are captured only on the first seed and
     * preserved across re-seeds, so restoring them never
     * restores a prior profile value. Returns true only when
     * both channels read back as requested (seeded value, or
     * restored host default for a null channel), so the
     * caller marker never claims an unverified seed.
     * Never throws.
     */
    public static boolean seedSnapshot(String timezoneId, String localeTag,
                                       String country) {
        try {
            if (!sSnapshotSeeded) {
                try {
                    if (sPreLoaderNoted
                            && sPreLoaderTimezoneId != null) {
                        // Hook install already noted the true
                        // host zone before any loader ran; the
                        // current default may already be a
                        // prior profile zone and must not be
                        // captured as host.
                        sHostTimezoneBeforeSeed =
                                sPreLoaderTimezoneId;
                    } else {
                        TimeZone host = TimeZone.getDefault();
                        sHostTimezoneBeforeSeed =
                                host == null ? null : host.getID();
                        // The pre loader host snapshot is the
                        // true host zone, not the seeded
                        // profile zone.
                        sPreLoaderTimezoneId =
                                sHostTimezoneBeforeSeed;
                        sPreLoaderNoted = true;
                    }
                } catch (Throwable ignored) {
                }
                try {
                    sHostLocaleBeforeSeed = Locale.getDefault();
                } catch (Throwable ignored) {
                }
            }
            sSnapshotSeeded = true;
            sSnapshotTimezoneId = timezoneId;
            sSnapshotLocaleTag = localeTag;
            sSnapshotCountry = country;
            boolean zoneOk;
            if (timezoneId != null && !timezoneId.isEmpty()) {
                sTimezoneId = timezoneId;
                try {
                    TimeZone.setDefault(
                            TimeZone.getTimeZone(timezoneId));
                } catch (Throwable ignored) {
                }
                zoneOk = timezoneId.equals(currentZoneId());
            } else {
                sTimezoneId = null;
                restoreHostZone();
                zoneOk = sHostTimezoneBeforeSeed == null
                        || sHostTimezoneBeforeSeed.equals(
                                currentZoneId());
            }
            boolean localeOk;
            if (localeTag != null && !localeTag.isEmpty()) {
                sLocaleTag = localeTag;
                Locale wanted = Locale.forLanguageTag(localeTag);
                try {
                    Locale.setDefault(wanted);
                } catch (Throwable ignored) {
                }
                localeOk = wanted.equals(Locale.getDefault());
            } else {
                sLocaleTag = null;
                restoreHostLocale();
                localeOk = sHostLocaleBeforeSeed == null
                        || sHostLocaleBeforeSeed.equals(
                                Locale.getDefault());
            }
            sCaptured = sTimezoneId != null || sLocaleTag != null;
            sCaptureIsProfile = sCaptured;
            return zoneOk && localeOk;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** True once any snapshot seed ran in this process. */
    public static boolean snapshotSeeded() {
        return sSnapshotSeeded;
    }

    private static String currentZoneId() {
        try {
            TimeZone tz = TimeZone.getDefault();
            return tz == null ? null : tz.getID();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void restoreHostZone() {
        try {
            String host = sHostTimezoneBeforeSeed != null
                    ? sHostTimezoneBeforeSeed
                    : (sPreLoaderNoted ? sPreLoaderTimezoneId : null);
            if (host != null && !host.isEmpty()
                    && !host.equals(currentZoneId())) {
                TimeZone.setDefault(TimeZone.getTimeZone(host));
            }
        } catch (Throwable ignored) {
        }
    }

    private static void restoreHostLocale() {
        try {
            if (sHostLocaleBeforeSeed != null
                    && !sHostLocaleBeforeSeed.equals(
                            Locale.getDefault())) {
                Locale.setDefault(sHostLocaleBeforeSeed);
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean isKnownZone(String zone) {
        if (zone == null || zone.isEmpty()) {
            return false;
        }
        try {
            for (String id : TimeZone.getAvailableIDs()) {
                if (zone.equals(id)) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** Loader timezone read result: readable, and its zone. */
    private static final class LoaderTimezone {
        boolean readable;
        String zone;
    }

    /**
     * The timezone the loader applied, read from the same
     * profile prefs the loader read (host context, same
     * file, same key), with the same Patch 119 cluster
     * repair VirtualProfileStore.getSettings applies, so
     * this is the loader value and not a second guess. The
     * holder carries no timezone field and the loader does
     * not reset the Java default when the profile timezone
     * is cleared, so neither the holder nor the Java
     * default can tell a cleared or host-equal timezone
     * apart from a snapshot seed left standing. Null zone
     * with readable true means the profile timezone is
     * cleared or unset; readable false means the prefs
     * could not be read at all. Never throws.
     */
    private static LoaderTimezone readLoaderTimezone() {
        LoaderTimezone result = new LoaderTimezone();
        try {
            Context context = BlackBoxCore.getContext();
            if (context == null) {
                return result;
            }
            SharedPreferences prefs = top.niunaijun.blackbox.utils.GuestSafePrefs.get(
                    context, "virtual_profile_store");
            String prefix = "user_"
                    + VirtualUserSettings.getCurrentUserId() + "_";
            String stored = blankToNull(
                    prefs.getString(prefix + "timezone", null));
            String repaired = VirtualUserSettings
                    .patch119ClusterRepairedTimezone(
                            blankToNull(prefs.getString(
                                    prefix + "country", null)),
                            stored,
                            blankToNull(prefs.getString(
                                    prefix + "device_user_agent",
                                    null)),
                            blankToNull(prefs.getString(
                                    prefix + "device_model", null)));
            result.zone = repaired != null ? repaired : stored;
            result.readable = true;
        } catch (Throwable ignored) {
            result.readable = false;
            result.zone = null;
        }
        return result;
    }

    private static String blankToNull(String value) {
        return value == null || value.trim().isEmpty()
                ? null : value;
    }

    /**
     * Capture the profile timezone and locale. Called after
     * onBeforeCreateApplication, where the loader has applied
     * the profile values through TimeZone.setDefault and
     * Locale.setDefault when the profile carries them.
     *
     * The loader is authoritative (Patch 127 audit fix):
     * - locale and country come from the holder the loader
     *   just seeded, never from the Java defaults and never
     *   from the early snapshot;
     * - the zone is the loader timezone from the profile
     *   prefs (readLoaderTimezone) when the loader finished
     *   and that zone is usable, including a zone equal to
     *   the host zone the user explicitly chose;
     * - a cleared or unset loader timezone discards any
     *   snapshot zone instead of keeping it: the country
     *   derived zone stands when a profile country is set,
     *   otherwise nothing is captured and the host default
     *   the seed replaced is restored, so the guest refresh
     *   can never rewrite a stale zone back into the
     *   snapshot and make it permanent;
     * - when the loader did not finish or its prefs cannot
     *   be read, the snapshot zone itself is unconfirmed
     *   and discarded; only a holder country derived zone
     *   may stand, named as such in the source, and the
     *   guest refresh cannot write anything while the
     *   loader is unfinished, so it cannot go permanent.
     * The Java defaults are aligned to the captured values
     * (or restored to the host defaults) so every channel
     * agrees. Returns a short detail string for the caller
     * marker, or null when nothing profile sourced was
     * captured.
     */
    public static String captureDefaults() {
        try {
            String holderTag = null;
            String holderCountry = null;
            try {
                holderTag = blankToNull(
                        VirtualUserSettings.getLocaleTag());
                holderCountry = blankToNull(
                        VirtualUserSettings.getCountryCode());
            } catch (Throwable ignored) {
            }
            String derived = holderCountry == null ? null
                    : VirtualUserSettings
                            .timezoneForCountry(holderCountry);
            if (derived != null && derived.isEmpty()) {
                derived = null;
            }
            boolean loaderFinished = false;
            try {
                loaderFinished =
                        VirtualUserSettings.isProfileLoaded();
            } catch (Throwable ignored) {
            }
            LoaderTimezone loader = loaderFinished
                    ? readLoaderTimezone() : new LoaderTimezone();
            String zone = null;
            String source = null;
            if (loader.readable && loader.zone != null
                    && isKnownZone(loader.zone)) {
                zone = loader.zone;
                source = sSnapshotSeeded
                        && loader.zone.equals(sSnapshotTimezoneId)
                        ? "loader-confirms-snapshot" : "loader-prefs";
            } else if (derived != null) {
                zone = derived;
                if (!loaderFinished) {
                    source = "country-loader-unfinished";
                } else if (!loader.readable) {
                    source = "country-prefs-unreadable";
                } else if (loader.zone == null) {
                    source = "country-loader-tz-cleared";
                } else {
                    source = "country-loader-tz-unknown";
                }
            } else {
                if (!loaderFinished) {
                    source = "none-loader-unfinished";
                } else if (!loader.readable) {
                    source = "none-prefs-unreadable";
                } else if (loader.zone == null) {
                    source = "none-loader-tz-cleared";
                } else {
                    source = "none-loader-tz-unknown";
                }
            }
            boolean snapshotDiscarded = sSnapshotSeeded
                    && sSnapshotTimezoneId != null
                    && !sSnapshotTimezoneId.equals(zone);
            if (zone != null) {
                if (!zone.equals(currentZoneId())) {
                    try {
                        TimeZone.setDefault(
                                TimeZone.getTimeZone(zone));
                    } catch (Throwable ignored) {
                    }
                }
            } else {
                // Undo a snapshot or prior user seed the
                // loader did not confirm; the host default
                // stands and is marked REAL by the caller.
                restoreHostZone();
            }
            if (holderTag != null) {
                Locale wanted = Locale.forLanguageTag(holderTag);
                if (!wanted.equals(Locale.getDefault())) {
                    try {
                        Locale.setDefault(wanted);
                    } catch (Throwable ignored) {
                    }
                }
            } else if (sSnapshotSeeded
                    && sSnapshotLocaleTag != null) {
                Locale current = Locale.getDefault();
                if (current != null && sSnapshotLocaleTag.equals(
                        current.toLanguageTag())) {
                    restoreHostLocale();
                }
            }
            sTimezoneId = zone;
            sLocaleTag = holderTag;
            sCaptured = zone != null || holderTag != null;
            sCaptureIsProfile = sCaptured;
            if (!sCaptured) {
                return null;
            }
            boolean countryMatch = zone != null && derived != null
                    && zone.equals(derived);
            return "tz=" + zone + " locale=" + holderTag
                    + " source=" + source
                    + " loaderTz=" + loader.zone
                    + " snapshotTz=" + sSnapshotTimezoneId
                    + " snapshotDiscarded=" + snapshotDiscarded
                    + " countryMatch=" + countryMatch;
        } catch (Throwable ignored) {
            // A failed capture must not leave a prior seed
            // captured for the guest refresh to rewrite.
            sTimezoneId = null;
            sLocaleTag = null;
            sCaptured = false;
            sCaptureIsProfile = false;
            restoreHostZone();
            return null;
        }
    }

    /**
     * Patch 131: re-apply the captured profile timezone and
     * locale after the host moved them under a running
     * clone. A host configuration change (language, region,
     * font scale, rotation with a locale-affecting config)
     * makes the framework rewrite the Java locale default
     * and the Resources configuration from the HOST config,
     * and a host timezone change broadcasts
     * ACTION_TIMEZONE_CHANGED while the system zone moves;
     * without this, the clone silently starts answering the
     * host locale (and, on builds that reset the Java zone
     * default on that broadcast, the host zone) while every
     * hook still answers the profile values, so the channels
     * disagree inside one process.
     *
     * Only channels captureDefaults actually captured from
     * the profile are touched: a profile with no timezone
     * or no language keeps following the host on that
     * channel, exactly as at bind. The locale re-apply
     * mirrors the loader channels (Locale.setDefault plus
     * the Application Resources configuration locale, copied
     * from the CURRENT configuration so orientation, density
     * and font scale from the host change are preserved);
     * per-activity Resources are the framework own and are
     * not rewritten here, same scope as the loader. Values
     * are read back before the marker claims PROFILE; a
     * channel that does not read back is marked REAL, never
     * served. Idempotent and never throws, so rotation
     * config changes that moved nothing are a cheap no-op.
     */
    public static void reapplyCapturedDefaults(String trigger,
                                               Application application) {
        String safeTrigger = trigger == null ? "unknown" : trigger;
        try {
            String zone = sCaptured && sCaptureIsProfile
                    ? sTimezoneId : null;
            String tag = sCaptured && sCaptureIsProfile
                    ? sLocaleTag : null;
            if (zone == null && tag == null) {
                Patch131Marker.mark("TzLocale.skipped", "BY_DESIGN",
                        "trigger=" + safeTrigger
                                + " no profile timezone or locale");
                return;
            }
            boolean zoneMoved = false;
            boolean zoneOk = true;
            String zoneBefore = currentZoneId();
            if (zone != null && !zone.equals(zoneBefore)) {
                try {
                    TimeZone.setDefault(TimeZone.getTimeZone(zone));
                } catch (Throwable ignored) {
                }
                zoneMoved = true;
                zoneOk = zone.equals(currentZoneId());
            }
            boolean localeMoved = false;
            boolean localeOk = true;
            String localeBefore = null;
            String resourcesBefore = null;
            if (tag != null) {
                Locale wanted = Locale.forLanguageTag(tag);
                Locale current = Locale.getDefault();
                localeBefore = current == null
                        ? null : current.toLanguageTag();
                Resources resources = null;
                Configuration config = null;
                try {
                    if (application != null) {
                        resources = application.getResources();
                        if (resources != null) {
                            config = resources.getConfiguration();
                        }
                    }
                } catch (Throwable ignored) {
                    resources = null;
                    config = null;
                }
                if (config != null) {
                    Locale configLocale = configLocale(config);
                    resourcesBefore = configLocale == null
                            ? null : configLocale.toLanguageTag();
                }
                boolean defaultMoved = !wanted.equals(current);
                boolean resourcesMoved = config != null
                        && !wanted.equals(configLocale(config));
                if (defaultMoved) {
                    try {
                        Locale.setDefault(wanted);
                    } catch (Throwable ignored) {
                    }
                    if (Build.VERSION.SDK_INT >= 24) {
                        try {
                            LocaleList.setDefault(
                                    new LocaleList(wanted));
                        } catch (Throwable ignored) {
                        }
                    }
                }
                if (resourcesMoved) {
                    try {
                        Configuration updated =
                                new Configuration(config);
                        updated.setLocale(wanted);
                        if (Build.VERSION.SDK_INT >= 24) {
                            updated.setLocales(
                                    new LocaleList(wanted));
                        }
                        // Same deprecated call the loader uses
                        // in applyLocaleToResources.
                        resources.updateConfiguration(updated,
                                resources.getDisplayMetrics());
                    } catch (Throwable ignored) {
                    }
                }
                localeMoved = defaultMoved || resourcesMoved;
                localeOk = wanted.equals(Locale.getDefault());
                if (localeOk && resources != null) {
                    try {
                        Configuration after =
                                resources.getConfiguration();
                        localeOk = after != null
                                && wanted.equals(configLocale(after));
                    } catch (Throwable ignored) {
                        localeOk = false;
                    }
                }
            }
            if (!zoneMoved && !localeMoved) {
                Patch131Marker.mark("TzLocale.skipped", "BY_DESIGN",
                        "trigger=" + safeTrigger
                                + " already profile tz=" + zone
                                + " locale=" + tag);
                return;
            }
            boolean ok = zoneOk && localeOk;
            Patch131Marker.mark(
                    ok ? "TzLocale.reapplied.served"
                            : "TzLocale.reapplied.fallback",
                    ok ? "PROFILE" : "REAL",
                    "trigger=" + safeTrigger
                            + " tz=" + zoneBefore + "->" + zone
                            + " locale=" + localeBefore + "->" + tag
                            + " resources=" + resourcesBefore
                            + " zoneOk=" + zoneOk
                            + " localeOk=" + localeOk);
        } catch (Throwable e) {
            Patch131Marker.mark("TzLocale.reapplied.fallback", "REAL",
                    "trigger=" + safeTrigger + " "
                            + e.getClass().getSimpleName());
        }
    }

    private static Locale configLocale(Configuration config) {
        try {
            if (Build.VERSION.SDK_INT >= 24) {
                LocaleList locales = config.getLocales();
                if (locales != null && !locales.isEmpty()) {
                    return locales.get(0);
                }
                return null;
            }
            return config.locale;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static boolean isCaptured() {
        return sCaptured;
    }

    /** True when the captured values are profile sourced. */
    public static boolean captureIsProfile() {
        return sCaptured && sCaptureIsProfile;
    }

    public static String timezoneId() {
        if (sCaptured && sTimezoneId != null) {
            return sTimezoneId;
        }
        // Before capture, a loaded profile country still
        // derives the zone; the host default is never
        // answered here.
        try {
            if (VirtualUserSettings.isIdentityReady()) {
                String country =
                        VirtualUserSettings.getCountryCode();
                if (country != null && !country.isEmpty()) {
                    String derived = VirtualUserSettings
                            .timezoneForCountry(country);
                    if (derived != null && !derived.isEmpty()) {
                        return derived;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public static String localeTag() {
        if (sCaptured && sLocaleTag != null) {
            return sLocaleTag;
        }
        try {
            if (VirtualUserSettings.isIdentityReady()) {
                String tag = VirtualUserSettings.getLocaleTag();
                if (tag != null && !tag.isEmpty()) {
                    return tag;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** Language part of the captured locale tag, or null. */
    public static String language() {
        String tag = localeTag();
        if (tag == null || tag.isEmpty()) {
            return null;
        }
        int dash = tag.indexOf('-');
        return dash > 0 ? tag.substring(0, dash) : tag;
    }

    /** Country part of the captured locale tag, or null. */
    public static String localeCountry() {
        String tag = localeTag();
        if (tag == null) {
            return null;
        }
        String[] parts = tag.split("-");
        for (int i = 1; i < parts.length; i++) {
            if (parts[i].length() == 2) {
                return parts[i].toUpperCase(Locale.US);
            }
        }
        String country = VirtualUserSettings.getCountryCode();
        return country == null || country.isEmpty()
                ? null : country.toUpperCase(Locale.US);
    }

    private static byte[] seedBytes(String namespace) {
        try {
            String androidId = VirtualUserSettings.effectiveAndroidId();
            if (androidId == null || androidId.isEmpty()) {
                androidId = "0000000000000000";
            }
            String model = VirtualUserSettings.effectiveModel();
            String seed = namespace + ":" + androidId + ":"
                    + (model == null ? "" : model);
            return MessageDigest.getInstance("SHA-256")
                    .digest(seed.getBytes(StandardCharsets.UTF_8));
        } catch (Throwable ignored) {
            return new byte[32];
        }
    }

    private static int seedInt(String namespace) {
        byte[] bytes = seedBytes(namespace);
        int value = ((bytes[0] & 0xff) << 24)
                | ((bytes[1] & 0xff) << 16)
                | ((bytes[2] & 0xff) << 8)
                | (bytes[3] & 0xff);
        return value & 0x7fffffff;
    }

    /**
     * Dalvik shaped http.agent value: the same model, build id
     * and Android version the profile WebView UA names, in the
     * shape libcore reports on a real phone.
     */
    public static String httpAgent() {
        try {
            String version = VirtualUserSettings.effectiveAndroidVersion();
            String model = VirtualUserSettings.effectiveModel();
            String buildId = VirtualUserSettings.effectiveBuildId();
            if (version == null || model == null || buildId == null) {
                return null;
            }
            return "Dalvik/2.1.0 (Linux; U; Android " + version
                    + "; " + model + " Build/" + buildId + ")";
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Own Bluetooth MAC: the profile Wi-Fi MAC with the last
     * octet advanced by one, the sequential allocation real
     * combo chips use. Stable per profile, never the host MAC
     * and never the 02:00 placeholder.
     */
    /**
     * True when bluetoothMac() can only answer the Android
     * placeholder because the profile Wi-Fi MAC is missing
     * or invalid. Callers mark that fallback honestly
     * instead of PROFILE.
     */
    public static boolean bluetoothMacIsFallback() {
        try {
            byte[] mac = VirtualUserSettings
                    .effectiveMacAddressBytes(
                            VirtualUserSettings.getMacAddress());
            return mac == null || mac.length != 6;
        } catch (Throwable ignored) {
            return true;
        }
    }

    public static String bluetoothMac() {
        try {
            byte[] mac = VirtualUserSettings.effectiveMacAddressBytes(
                    VirtualUserSettings.getMacAddress());
            if (mac == null || mac.length != 6) {
                return "02:00:00:00:00:00";
            }
            byte[] bt = mac.clone();
            bt[5] = (byte) ((bt[5] + 1) & 0xff);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                if (i > 0) {
                    sb.append(':');
                }
                sb.append(String.format(Locale.US, "%02X", bt[i] & 0xff));
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return "02:00:00:00:00:00";
        }
    }

    /** Stable plausible boot count for this profile. */
    public static String bootCount() {
        return String.valueOf(12 + (seedInt("boot-count") % 240));
    }

    /** GSF android_id shape: a stable positive decimal. */
    public static String gsfAndroidId() {
        long value = ((long) seedInt("gsf-id") << 20)
                | (seedInt("gsf-id-2") & 0xfffffL);
        if (value <= 0) {
            value = 1234567890123456L;
        }
        return String.valueOf(value);
    }

    /**
     * The GAID every path must agree on: the stored profile
     * value when valid, else the Patch 71 derivation from the
     * profile Android ID. Same rule as the P71 hook.
     */
    public static String effectiveGaid() {
        try {
            String stored = VirtualUserSettings.getGaid();
            if (VirtualUserSettings.isValidGaid(stored)) {
                return stored;
            }
            String androidId = VirtualUserSettings.effectiveAndroidId();
            if (androidId == null || androidId.isEmpty()) {
                androidId = "0000000000000000";
            }
            return UUID.nameUUIDFromBytes(
                    ("gaid:" + androidId).getBytes(StandardCharsets.UTF_8))
                    .toString();
        } catch (Throwable ignored) {
            return "00000000-0000-0000-0000-000000000000";
        }
    }

    /**
     * Panel refresh rate for the effective model, from the
     * published panel spec of each device table row. Unknown
     * model answers 60, the safe common panel.
     */
    public static float refreshRateHz() {
        try {
            String model = VirtualUserSettings.effectiveModel();
            if (model != null) {
                String trimmed = model.trim();
                if ("Pixel 7a".equals(trimmed)
                        || "V2310".equals(trimmed)) {
                    return "Pixel 7a".equals(trimmed) ? 90f : 60f;
                }
                if ("SM-A546B".equals(trimmed)
                        || "SM-S911B".equals(trimmed)
                        || "Redmi Note 12".equals(trimmed)
                        || "CPH2487".equals(trimmed)) {
                    return 120f;
                }
            }
        } catch (Throwable ignored) {
        }
        return 60f;
    }

    /**
     * Build a Display.Mode for the profile panel. The
     * (modeId, width, height, refreshRate) constructor is a
     * hidden API: it is absent from the SDK stubs the build
     * compiles against (only the Parcel constructor is
     * visible there), so naming it in code fails the build.
     * Reflection reaches the real constructor at runtime.
     * Newer Android versions may append extra parameters
     * (alternative refresh rates and similar); any trailing
     * parameter gets a neutral default. Returns null on any
     * failure and callers pass the real mode through.
     */
    public static Display.Mode makeDisplayMode(int width, int height,
                                              float refreshRate) {
        try {
            for (Constructor<?> ctor
                    : Display.Mode.class.getDeclaredConstructors()) {
                Class<?>[] types = ctor.getParameterTypes();
                if (types.length < 4
                        || types[0] != int.class
                        || types[1] != int.class
                        || types[2] != int.class
                        || types[3] != float.class) {
                    continue;
                }
                Object[] args = new Object[types.length];
                args[0] = Integer.valueOf(1);
                args[1] = Integer.valueOf(width);
                args[2] = Integer.valueOf(height);
                args[3] = Float.valueOf(refreshRate);
                boolean fillable = true;
                for (int i = 4; i < types.length; i++) {
                    if (types[i] == float[].class) {
                        args[i] = new float[0];
                    } else if (types[i] == int.class) {
                        args[i] = Integer.valueOf(0);
                    } else if (types[i] == float.class) {
                        args[i] = Float.valueOf(0f);
                    } else if (types[i] == boolean.class) {
                        args[i] = Boolean.FALSE;
                    } else if (!types[i].isPrimitive()) {
                        args[i] = null;
                    } else {
                        fillable = false;
                        break;
                    }
                }
                if (!fillable) {
                    continue;
                }
                try {
                    ctor.setAccessible(true);
                    Object mode = ctor.newInstance(args);
                    if (mode instanceof Display.Mode) {
                        return (Display.Mode) mode;
                    }
                } catch (Throwable ignored) {
                    // Try the next constructor shape.
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * UserHandle for a virtual user id. UserHandle.of(int)
     * and the UserHandle(int) constructor are hidden APIs,
     * absent from the SDK stubs, so both go through
     * reflection. Falls back to the public
     * Process.myUserHandle() so callers never receive null.
     */
    public static UserHandle userHandleFor(int userId) {
        try {
            Method of = UserHandle.class.getDeclaredMethod(
                    "of", int.class);
            of.setAccessible(true);
            Object handle = of.invoke(null,
                    Integer.valueOf(userId));
            if (handle instanceof UserHandle) {
                return (UserHandle) handle;
            }
        } catch (Throwable ignored) {
        }
        try {
            Constructor<UserHandle> ctor = UserHandle.class
                    .getDeclaredConstructor(int.class);
            ctor.setAccessible(true);
            return ctor.newInstance(Integer.valueOf(userId));
        } catch (Throwable ignored) {
        }
        try {
            return Process.myUserHandle();
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Storage totals with the exact Patch 73 derivation, so
     * StorageStats, StatFs and File space answers agree on
     * the total and the base free fraction. Keep in sync with
     * BActivityThread.derivePatch73StatvfsProfile.
     */
    public static long storageTotalBytes() {
        return storageProfile()[0];
    }

    public static long storageFreeBytes() {
        return storageProfile()[1];
    }

    private static long[] storageProfile() {
        int totalGiB = 128;
        int freePermille = 380;
        try {
            String androidId = VirtualUserSettings.effectiveAndroidId();
            if (androidId == null || androidId.isEmpty()) {
                androidId = "0000000000000000";
            }
            UUID uuid = UUID.nameUUIDFromBytes(
                    ("statfs:" + androidId).getBytes(StandardCharsets.UTF_8));
            long msb = uuid.getMostSignificantBits();
            long lsb = uuid.getLeastSignificantBits();
            byte[] bytes = new byte[16];
            for (int i = 0; i < 8; i++) {
                bytes[i] = (byte) (msb >> (56 - 8 * i));
                bytes[8 + i] = (byte) (lsb >> (56 - 8 * i));
            }
            totalGiB = (bytes[0] & 0x01) == 0 ? 128 : 256;
            freePermille = 350 + ((bytes[1] & 0xFF) * 250 / 255);
        } catch (Throwable ignored) {
            totalGiB = 128;
            freePermille = 380;
        }
        long total = (long) totalGiB * 1024L * 1024L * 1024L;
        long free = total / 4096L * freePermille / 1000L * 4096L;
        return new long[]{total, free};
    }

    /**
     * Baseband version shape for the effective manufacturer,
     * seed stable. The exact modem build of a profile phone
     * is not knowable, so this is a format plausible derived
     * value, never the host modem string.
     */
    public static String basebandVersion() {
        try {
            String manufacturer =
                    VirtualUserSettings.effectiveManufacturer();
            String incremental =
                    VirtualUserSettings.effectiveIncremental();
            int seed = seedInt("baseband");
            if (manufacturer != null
                    && manufacturer.equalsIgnoreCase("samsung")) {
                return incremental == null || incremental.isEmpty()
                        ? "A546BXXU8DXA1" : incremental;
            }
            if (manufacturer != null
                    && manufacturer.equalsIgnoreCase("google")) {
                return "g5123b-" + (110000 + (seed % 20000))
                        + "-231113-B-" + (10000000 + (seed % 9000000));
            }
            if (manufacturer != null
                    && (manufacturer.equalsIgnoreCase("xiaomi")
                            || manufacturer.equalsIgnoreCase("oneplus"))) {
                return "MPSS.HI.2.5.c3-000"
                        + (10 + (seed % 89)) + "-"
                        + String.format(Locale.US, "%05d", seed % 100000);
            }
            if (manufacturer != null
                    && manufacturer.equalsIgnoreCase("vivo")) {
                return "MOLY.LR12A.R3.MP.V"
                        + (100 + (seed % 800)) + ".P"
                        + (10 + (seed % 89));
            }
            return incremental == null || incremental.isEmpty()
                    ? "1.0.0" : incremental;
        } catch (Throwable ignored) {
            return "";
        }
    }

    /**
     * Widevine service certificate shape: a deterministic
     * DER headed byte string of realistic certificate length,
     * expanded from the profile service certificate seed.
     * The old answer was 16 bytes, a length no real service
     * certificate has. This is shape only; it is not a valid
     * certificate and no license path uses it.
     */
    public static byte[] widevineServiceCertificateBytes() {
        try {
            String hex = VirtualUserSettings.effectiveServiceCertificateHex();
            int length = 1024 + (seedInt("widevine-cert-len") % 512);
            byte[] out = new byte[length];
            int filled = 0;
            int round = 0;
            while (filled < length) {
                byte[] block = MessageDigest.getInstance("SHA-256")
                        .digest(("widevine-cert:" + hex + ":" + round)
                                .getBytes(StandardCharsets.UTF_8));
                int take = Math.min(block.length, length - filled);
                System.arraycopy(block, 0, out, filled, take);
                filled += take;
                round++;
            }
            int body = length - 4;
            out[0] = 0x30;
            out[1] = (byte) 0x82;
            out[2] = (byte) ((body >> 8) & 0xff);
            out[3] = (byte) (body & 0xff);
            return out;
        } catch (Throwable ignored) {
            try {
                return VirtualUserSettings.effectiveServiceCertificate();
            } catch (Throwable ignoredAgain) {
                return new byte[16];
            }
        }
    }

    /** Touchscreen input device name shape per manufacturer. */
    public static String inputDeviceName() {
        try {
            String manufacturer =
                    VirtualUserSettings.effectiveManufacturer();
            if (manufacturer != null
                    && manufacturer.equalsIgnoreCase("samsung")) {
                return "sec_touchscreen";
            }
            if (manufacturer != null
                    && manufacturer.equalsIgnoreCase("google")) {
                return "fts_ts";
            }
            if (manufacturer != null
                    && manufacturer.equalsIgnoreCase("xiaomi")) {
                return "xiaomi-touch";
            }
        } catch (Throwable ignored) {
        }
        return "touchscreen";
    }

    /** Stable 40 hex input device descriptor for this profile. */
    public static String inputDeviceDescriptor() {
        byte[] bytes = seedBytes("input-descriptor");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 20; i++) {
            sb.append(String.format(Locale.US, "%02x", bytes[i] & 0xff));
        }
        return sb.toString();
    }

    public static int inputVendorId() {
        return 0x1000 + (seedInt("input-vendor") % 0x7000);
    }

    public static int inputProductId() {
        return 0x1000 + (seedInt("input-product") % 0x7000);
    }

}
