package top.niunaijun.blackbox.fake.hook;

import android.app.ActivityManager;
import android.content.Intent;
import android.os.BatteryManager;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Calendar;

import top.niunaijun.blackbox.app.HookAudit;
import top.canyie.pine.Pine;
import top.canyie.pine.callback.MethodHook;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Patch 125 item C: battery and RAM consistency.
 *
 * Battery level is a mid band value between 40 and 70 percent
 * derived from a per profile seed and the wall clock, so every
 * process of the same clone agrees and the value moves slowly
 * instead of jumping. Plugged state stays real: it is read
 * from the delivered battery intent, and status is derived
 * from it. Voltage, temperature, technology and health are
 * plausible fixed profile values. The intent scrub runs on a
 * copy at RegisterReceiver return and in InnerReceiverDelegate,
 * so the system sticky intent is never mutated.
 *
 * BatteryManager capacity and status answer the same level
 * and status. Charge counter, current and energy answer the
 * unsupported sentinel. Is charging follows the last real
 * plugged state seen in an intent when one was seen, and the
 * derived status otherwise. Charge time remaining is minus
 * one, the documented unknown value.
 *
 * RAM total uses the exact meminfo formula already served in
 * the fake proc meminfo file, available memory keeps the real
 * available ratio, and lowMemory stays real. An unknown model
 * RAM size skips the rewrite. Heap size and memory class are
 * never touched.
 *
 * Before the profile loads every path passes the real value
 * through, so framework bind sees the phone as it is.
 */
public final class Patch125BatteryRamHook {
    private static final String TAG = "Patch125BatteryRam";
    private static volatile boolean sInstalled;
    private static volatile int sLastPlugged = -1;

    private Patch125BatteryRamHook() {
    }

    public static synchronized void install() {
        if (sInstalled) {
            return;
        }
        sInstalled = true;
        hookBatteryManager();
        hookMemoryInfo();
    }

    private static int seed() {
        try {
            String id = VirtualUserSettings.effectiveAndroidId();
            int hash = id == null ? 0 : id.hashCode();
            return hash & 0x7fffffff;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /** Mid band level, 40 to 70, triangular over twelve hours. */
    public static int levelPercent() {
        try {
            Calendar cal = Calendar.getInstance();
            int minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60
                    + cal.get(Calendar.MINUTE);
            int phase = (minuteOfDay + (seed() % 720)) % 720;
            int tri = phase < 360 ? phase / 12 : (720 - phase) / 12;
            int level = 40 + tri;
            if (level < 35) {
                level = 35;
            } else if (level > 90) {
                level = 90;
            }
            return level;
        } catch (Throwable ignored) {
            return 55;
        }
    }

    private static int statusForPlugged(int plugged) {
        if (plugged > 0) {
            return BatteryManager.BATTERY_STATUS_CHARGING;
        }
        if (plugged == 0) {
            return BatteryManager.BATTERY_STATUS_DISCHARGING;
        }
        return BatteryManager.BATTERY_STATUS_DISCHARGING;
    }

    private static int currentStatus() {
        return statusForPlugged(sLastPlugged);
    }

    /**
     * Copy and scrub a battery intent. A non battery intent, a
     * null intent and the pre profile window return the input
     * unchanged. The real plugged value is remembered for
     * BatteryManager consistency and kept in the copy.
     */
    public static Intent scrubBatteryIntent(Intent intent) {
        try {
            if (intent == null
                    || !Intent.ACTION_BATTERY_CHANGED.equals(
                            intent.getAction())) {
                return intent;
            }
            int plugged = intent.getIntExtra(
                    BatteryManager.EXTRA_PLUGGED, -1);
            if (plugged >= 0) {
                sLastPlugged = plugged;
            }
            // Patch 126 item 1.21: the early window answers
            // the same mid band level instead of the real
            // battery. Plugged state stays real. The seed
            // before profile load is the derived holder, so
            // the level can move inside the band at load.
            boolean early = !VirtualUserSettings.isIdentityReady();
            Intent copy = new Intent(intent);
            int level = levelPercent();
            copy.putExtra(BatteryManager.EXTRA_LEVEL, level);
            copy.putExtra(BatteryManager.EXTRA_SCALE, 100);
            copy.putExtra(BatteryManager.EXTRA_STATUS,
                    statusForPlugged(plugged));
            copy.putExtra(BatteryManager.EXTRA_HEALTH,
                    BatteryManager.BATTERY_HEALTH_GOOD);
            copy.putExtra(BatteryManager.EXTRA_PRESENT, true);
            copy.putExtra(BatteryManager.EXTRA_VOLTAGE, 3800 + level * 4);
            copy.putExtra(BatteryManager.EXTRA_TEMPERATURE,
                    270 + (seed() % 40));
            copy.putExtra(BatteryManager.EXTRA_TECHNOLOGY, "Li-ion");
            copy.removeExtra("max_charging_current");
            copy.removeExtra("max_charging_voltage");
            copy.removeExtra("charge_counter");
            copy.removeExtra("energy_counter");
            if (early) {
                Patch126Marker.mark("Battery.early", "FAKE",
                        "level=" + level + " plugged=" + plugged);
            } else {
                Patch125Marker.mark("Battery.intent", "PROFILE",
                        "level=" + level + " plugged=" + plugged
                                + " status="
                                + statusForPlugged(plugged));
            }
            return copy;
        } catch (Throwable e) {
            Patch125Marker.mark("Battery.intentFail", "REAL",
                    e.getClass().getSimpleName());
            return intent;
        }
    }

    private static String batterySource() {
        return VirtualUserSettings.isIdentityReady()
                ? "PROFILE" : "FAKE";
    }

    private static void hookBatteryManager() {
        hookMethod(BatteryManager.class, "getIntProperty",
                new Class<?>[]{int.class}, new HookBody() {
            @Override
            public boolean before(Pine.CallFrame frame) {
                // Patch 126 item 1.21: early band answer.
                int id = frame.args != null && frame.args.length > 0
                        && frame.args[0] instanceof Number
                        ? ((Number) frame.args[0]).intValue() : -1;
                frame.setResult(Integer.valueOf(intProperty(id)));
                Patch125Marker.mark("Battery.getIntProperty", batterySource(),
                        "id=" + id);
                return true;
            }
        });
        hookMethod(BatteryManager.class, "getLongProperty",
                new Class<?>[]{int.class}, new HookBody() {
            @Override
            public boolean before(Pine.CallFrame frame) {
                // Patch 126 item 1.21: early band answer.
                int id = frame.args != null && frame.args.length > 0
                        && frame.args[0] instanceof Number
                        ? ((Number) frame.args[0]).intValue() : -1;
                frame.setResult(Long.valueOf(longProperty(id)));
                Patch125Marker.mark("Battery.getLongProperty", batterySource(),
                        "id=" + id);
                return true;
            }
        });
        hookMethod(BatteryManager.class, "isCharging",
                new Class<?>[0], new HookBody() {
            @Override
            public boolean before(Pine.CallFrame frame) {
                // Patch 126 item 1.21: early band answer.
                boolean charging = sLastPlugged > 0
                        || (sLastPlugged < 0
                                && currentStatus()
                                        == BatteryManager
                                                .BATTERY_STATUS_CHARGING);
                frame.setResult(Boolean.valueOf(charging));
                Patch125Marker.mark("Battery.isCharging", batterySource(),
                        "charging=" + charging
                                + " plugged=" + sLastPlugged);
                return true;
            }
        });
        hookMethod(BatteryManager.class, "computeChargeTimeRemaining",
                new Class<?>[0], new HookBody() {
            @Override
            public boolean before(Pine.CallFrame frame) {
                // Patch 126 item 1.21: early band answer.
                frame.setResult(Long.valueOf(-1L));
                Patch125Marker.mark("Battery.chargeTime", "FAKE",
                        "minus one unknown");
                return true;
            }
        });
    }

    private static int intProperty(int id) {
        if (id == BatteryManager.BATTERY_PROPERTY_CAPACITY) {
            return levelPercent();
        }
        if (id == BatteryManager.BATTERY_PROPERTY_STATUS) {
            return currentStatus();
        }
        if (id == BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER
                || id == BatteryManager.BATTERY_PROPERTY_CURRENT_NOW
                || id == BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE
                || id == BatteryManager.BATTERY_PROPERTY_ENERGY_COUNTER) {
            return Integer.MIN_VALUE;
        }
        return Integer.MIN_VALUE;
    }

    private static long longProperty(int id) {
        if (id == BatteryManager.BATTERY_PROPERTY_CAPACITY) {
            return levelPercent();
        }
        if (id == BatteryManager.BATTERY_PROPERTY_STATUS) {
            return currentStatus();
        }
        return Long.MIN_VALUE;
    }

    private static void hookMemoryInfo() {
        try {
            Method method = ActivityManager.class.getMethod(
                    "getMemoryInfo", ActivityManager.MemoryInfo.class);
            if (Modifier.isFinal(method.getModifiers())) {
                Patch125Marker.mark("Ram.skip", "REAL",
                        "getMemoryInfo final");
                return;
            }
            Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame frame) {
                    try {
                        if (frame.getThrowable() != null
                                || !VirtualUserSettings.isIdentityReady()) {
                            return;
                        }
                        if (frame.args == null || frame.args.length == 0
                                || !(frame.args[0]
                                        instanceof ActivityManager
                                                .MemoryInfo)) {
                            return;
                        }
                        int totalMb =
                                VirtualUserSettings.effectiveTotalRamMB();
                        if (totalMb <= 0) {
                            Patch125Marker.mark("Ram.skip", "REAL",
                                    "unknown model ram");
                            return;
                        }
                        ActivityManager.MemoryInfo info =
                                (ActivityManager.MemoryInfo) frame.args[0];
                        long realTotal = info.totalMem;
                        long realAvail = info.availMem;
                        long realThreshold = info.threshold;
                        // Exact meminfo formula: total MB times
                        // 1024 minus 262144 kB, in bytes.
                        long fakeTotal =
                                ((long) totalMb * 1024L - 262144L) * 1024L;
                        if (fakeTotal <= 0) {
                            return;
                        }
                        double ratio = realTotal > 0
                                ? (double) realAvail / (double) realTotal
                                : 0.45d;
                        if (ratio < 0d) {
                            ratio = 0d;
                        } else if (ratio > 1d) {
                            ratio = 1d;
                        }
                        info.totalMem = fakeTotal;
                        info.availMem = (long) (fakeTotal * ratio);
                        if (realTotal > 0 && realThreshold > 0) {
                            info.threshold = (long) (fakeTotal
                                    * ((double) realThreshold
                                            / (double) realTotal));
                        }
                        // lowMemory stays real on purpose.
                        Patch125Marker.mark("Ram.getMemoryInfo", "PROFILE",
                                "totalMb=" + totalMb
                                        + " lowMemory=" + info.lowMemory);
                    } catch (Throwable ignored) {
                        // Real values stand on any failure.
                    }
                }
            });
            Patch125Marker.mark("Ram.installed", "PROFILE",
                    "ActivityManager.getMemoryInfo");
        } catch (Throwable e) {
            Slog.w(TAG, "hook getMemoryInfo skipped: " + e);
            Patch125Marker.mark("Ram.skip", "REAL",
                    e.getClass().getSimpleName());
        }
    }

    private interface HookBody {
        /** True when the result was set and the real call must not run. */
        boolean before(Pine.CallFrame frame);
    }

    private static void hookMethod(Class<?> clazz, final String name,
            Class<?>[] params, final HookBody body) {
        try {
            Method method = clazz.getMethod(name, params);
            if (Modifier.isFinal(method.getModifiers())) {
                Patch125Marker.mark("Battery.skip", "REAL",
                        name + " final");
                HookAudit.noteInstallFailure("Battery." + name);
                return;
            }
            Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame frame) {
                    try {
                        body.before(frame);
                    } catch (Throwable e) {
                        // Battery answers must never throw to the
                        // guest. Unknown shape answers the
                        // unsupported sentinel by return type.
                        try {
                            Class<?> type = frame.method instanceof Method
                                    ? ((Method) frame.method).getReturnType()
                                    : Void.TYPE;
                            if (type == int.class) {
                                frame.setResult(
                                        Integer.valueOf(Integer.MIN_VALUE));
                            } else if (type == long.class) {
                                frame.setResult(
                                        Long.valueOf(Long.MIN_VALUE));
                            } else if (type == boolean.class) {
                                frame.setResult(Boolean.FALSE);
                            }
                        } catch (Throwable ignored) {
                        }
                        Patch125Marker.mark("Battery.failClosed", "EMPTY",
                                name + " " + e.getClass().getSimpleName());
                    }
                }
            });
            Patch125Marker.mark("Battery.installed", "PROFILE", name);
        } catch (Throwable e) {
            Slog.w(TAG, "hook BatteryManager." + name + " skipped: " + e);
            Patch125Marker.mark("Battery.skip", "REAL",
                    name + " " + e.getClass().getSimpleName());
            if (!(e instanceof NoSuchMethodException)) {
                HookAudit.noteInstallFailure("Battery." + name);
            }
        }
    }
}
