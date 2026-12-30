package top.niunaijun.blackbox.fake.frameworks;

import android.location.Location;
import android.os.IBinder;
import android.os.IInterface;
import android.os.RemoteException;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import black.android.location.BRILocationListener;
import black.android.location.BRILocationListenerStub;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.core.system.ServiceManager;
import top.niunaijun.blackbox.core.system.location.IBLocationManagerService;
import top.niunaijun.blackbox.entity.location.BCell;
import top.niunaijun.blackbox.entity.location.BLocation;
import top.niunaijun.blackbox.fake.hook.Patch131Marker;

/**
 * Created by BlackBoxing on 3/8/22.
 **/
public class BLocationManager extends BlackManager<IBLocationManagerService> {
    private static final BLocationManager sLocationManager = new BLocationManager();

    public static final int CLOSE_MODE = 0;
    public static final int GLOBAL_MODE = 1;
    public static final int OWN_MODE = 2;
    // Patch 131: pattern could not be read (fake-location
    // service down / binder dead / holder not ready). Unknown
    // is NOT "off": every caller must fail closed (fake or
    // empty), never delegate to the real GPS / real cell.
    public static final int UNKNOWN_MODE = -1;

    public static BLocationManager get() {
        return sLocationManager;
    }

    @Override
    protected String getServiceName() {
        return ServiceManager.LOCATION_MANAGER;
    }

    /**
     * Patch 131 fail-closed gate. True (serve fake / empty,
     * never real) when any of these holds:
     * - the stored pattern is OWN/GLOBAL (fake chosen), or
     * - the pattern cannot be read at all (UNKNOWN_MODE —
     *   before this patch getPattern() swallowed the error
     *   into CLOSE_MODE, and a null service NPE escaped the
     *   hook into ClassInvocationStub, which retries the REAL
     *   call: two fail-open paths to the real GPS), or
     * - a profile location exists (stored point, else the
     *   profile country's capital) but was never seeded into
     *   this app (pattern CLOSE with no stored point — the
     *   seed-gap BlackBoxLoader.seedProfileLocation closes at
     *   clone start; if it failed or has not run yet, the
     *   profile still wins over the real GPS).
     * False (real pass-through, Patch 125 design) only when
     * the pattern read succeeded as CLOSE and either there is
     * no profile location, or a stored point exists beside
     * CLOSE — that pair is the user's explicit per-app OFF
     * (seedProfileLocation reads it the same way), and this
     * patch does not override a deliberate OFF.
     * Never throws.
     */
    public static boolean isFakeLocationEnable() {
        try {
            int userId = BActivityThread.getUserId();
            String pkg = BActivityThread.getAppPackageName();
            int pattern = get().getPatternOrUnknown(userId, pkg);
            if (pattern == UNKNOWN_MODE) {
                Patch131Marker.mark("Location.gate.unknownPattern",
                        "FAKE", "pattern unreadable, fail closed");
                return true;
            }
            if (pattern != CLOSE_MODE) {
                return true;
            }
            if (profileLocation() == null) {
                return false;
            }
            boolean explicitOff = get().getStoredLocation(userId, pkg) != null;
            if (!explicitOff) {
                Patch131Marker.mark("Location.gate.profileSeedGap",
                        "PROFILE", "profile location, pattern CLOSE, no stored point");
            }
            return !explicitOff;
        } catch (Throwable t) {
            Patch131Marker.mark("Location.gate.error", "FAKE",
                    t.getClass().getSimpleName());
            return true;
        }
    }

    /** Profile point (stored, else capital), or null. Never throws. */
    public static BLocation profileLocation() {
        try {
            Double lat = VirtualUserSettings.effectiveLocationLatitude();
            Double lon = VirtualUserSettings.effectiveLocationLongitude();
            if (lat == null || lon == null) {
                return null;
            }
            double la = lat.doubleValue();
            double lo = lon.doubleValue();
            if (Double.isNaN(la) || Double.isNaN(lo)
                    || la < -90.0 || la > 90.0
                    || lo < -180.0 || lo > 180.0) {
                return null;
            }
            return new BLocation(la, lo);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * The fake location to serve while the gate is on: the
     * pattern location first, then the profile location, then
     * any stored point. Null means "no fake fix" — callers
     * answer empty / swallow, still never real. Never throws.
     */
    public static BLocation resolvedFakeLocation() {
        try {
            int userId = BActivityThread.getUserId();
            String pkg = BActivityThread.getAppPackageName();
            BLocation location = get().getLocation(userId, pkg);
            if (location != null) {
                return location;
            }
            location = profileLocation();
            if (location != null) {
                return location;
            }
            return get().getStoredLocation(userId, pkg);
        } catch (Throwable ignored) {
            return profileLocation();
        }
    }

    /**
     * Patch 131: close the seed gap from the hook side, the
     * same write BlackBoxLoader.seedProfileLocation does at
     * clone start (profile point + OWN_MODE), only in the
     * exact gap state (pattern CLOSE read OK, no stored
     * point, profile location present). Seeding makes the
     * fake service's delivery loop serve this listener;
     * without it the loop reads getLocation() == null under
     * CLOSE and never delivers. Explicit OFF (stored point
     * beside CLOSE) and UNKNOWN are never seeded over.
     * Best effort, never throws.
     */
    public static boolean seedProfileLocationIfGap() {
        try {
            int userId = BActivityThread.getUserId();
            String pkg = BActivityThread.getAppPackageName();
            if (pkg == null) {
                return false;
            }
            if (get().getPatternOrUnknown(userId, pkg) != CLOSE_MODE) {
                return false;
            }
            if (get().getStoredLocation(userId, pkg) != null) {
                return false;
            }
            BLocation profile = profileLocation();
            if (profile == null) {
                return false;
            }
            get().setLocation(userId, pkg, profile);
            get().setPattern(userId, pkg, OWN_MODE);
            boolean seeded = get().getPatternOrUnknown(userId, pkg) == OWN_MODE;
            Patch131Marker.mark("Location.seedGap",
                    seeded ? "PROFILE" : "FAKE",
                    seeded ? "seeded OWN_MODE" : "seed write did not stick");
            return seeded;
        } catch (Throwable t) {
            Patch131Marker.mark("Location.seedGap.error", "FAKE",
                    t.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * Patch 131: deliver one fake fix (or an empty answer when
     * {@code location} is null) through whichever callback
     * shape this Android release uses, resolved on the actual
     * listener object instead of guessed by version:
     * ILocationListener.onLocationChanged(List) (Android 12+),
     * ILocationListener.onLocationChanged(Location) (older),
     * ILocationCallback.onLocation(Location) (newer
     * getCurrentLocation). The repo mirror only declares the
     * single-Location shape, so calling it on Android 12+
     * threw / never delivered. Returns true iff a callback
     * method was invoked. Never throws.
     */
    public static boolean deliverLocation(IBinder listener, Location location) {
        if (listener == null) {
            return false;
        }
        try {
            // Resolve the callback interface by its own
            // descriptor: wrapping an ILocationCallback binder
            // as ILocationListener would transact the wrong
            // codes. Local stub first (queryLocalInterface
            // returns the real transport object), then that
            // descriptor's Stub.asInterface by reflection,
            // then the repo mirror as last resort.
            IInterface iface = null;
            try {
                String descriptor = listener.getInterfaceDescriptor();
                if (descriptor != null) {
                    iface = listener.queryLocalInterface(descriptor);
                }
                if (iface == null && descriptor != null
                        && descriptor.startsWith("android.location.")) {
                    try {
                        Method asInterface = Class.forName(
                                descriptor + "$Stub")
                                .getMethod("asInterface", IBinder.class);
                        Object resolved = asInterface.invoke(null, listener);
                        if (resolved instanceof IInterface) {
                            iface = (IInterface) resolved;
                        }
                    } catch (Throwable ignored) {
                    }
                }
            } catch (Throwable ignored) {
            }
            if (iface == null) {
                iface = BRILocationListenerStub.get().asInterface(listener);
            }
            Object target = iface != null ? (Object) iface : (Object) listener;
            Method listMethod = null;
            Method singleMethod = null;
            for (Method m : target.getClass().getMethods()) {
                if (m.getParameterTypes().length != 1) {
                    continue;
                }
                Class<?> param = m.getParameterTypes()[0];
                if ("onLocationChanged".equals(m.getName())
                        && List.class.isAssignableFrom(param)) {
                    listMethod = m;
                } else if (("onLocationChanged".equals(m.getName())
                        || "onLocation".equals(m.getName()))
                        && param == Location.class) {
                    singleMethod = m;
                }
            }
            if (listMethod != null) {
                try {
                    listMethod.setAccessible(true);
                } catch (Throwable ignored) {
                }
                listMethod.invoke(target, location == null
                        ? Collections.emptyList()
                        : Collections.singletonList(location));
                return true;
            }
            if (singleMethod != null) {
                try {
                    singleMethod.setAccessible(true);
                } catch (Throwable ignored) {
                }
                singleMethod.invoke(target, location);
                return true;
            }
            // No recognisable shape: last resort is the old
            // mirror call, only with a real fix to send.
            if (iface != null && location != null) {
                BRILocationListener.get(iface).onLocationChanged(location);
                return true;
            }
            Patch131Marker.mark("Location.deliver.noShape", "FAKE",
                    target.getClass().getSimpleName());
            return false;
        } catch (Throwable t) {
            Patch131Marker.mark("Location.deliver.error", "FAKE",
                    t.getClass().getSimpleName());
            return false;
        }
    }

    public static void disableFakeLocation(int userId,String pkg){
        get().setPattern(userId,pkg,CLOSE_MODE);
    }

    public void setPattern(int userId, String pkg, int pattern) {
        try {
            getService().setPattern(userId, pkg, pattern);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public int getPattern(int userId, String pkg) {
        try {
            return getService().getPattern(userId, pkg);
        } catch (Throwable e) {
            e.printStackTrace();
        }
        return CLOSE_MODE;
    }

    /**
     * Patch 131: like getPattern(), but a failed read is
     * UNKNOWN_MODE, never CLOSE_MODE — "could not ask" must
     * not read as "user turned fake location off".
     */
    public int getPatternOrUnknown(int userId, String pkg) {
        try {
            IBLocationManagerService service = getService();
            if (service == null) {
                return UNKNOWN_MODE;
            }
            return service.getPattern(userId, pkg);
        } catch (Throwable e) {
            return UNKNOWN_MODE;
        }
    }

    public void setCell(int userId, String pkg, BCell cell) {
        try {
            getService().setCell(userId, pkg, cell);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public void setAllCell(int userId, String pkg, List<BCell> cells) {
        try {
            getService().setAllCell(userId, pkg, cells);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public List<BCell> getNeighboringCell(int userId, String pkg) {
        try {
            return getService().getNeighboringCell(userId, pkg);
        } catch (Throwable e) {
            e.printStackTrace();
        }
        return null;
    }

    public List<BCell> getGlobalNeighboringCell() {
        try {
            return getService().getGlobalNeighboringCell();
        } catch (Throwable e) {
            e.printStackTrace();
        }
        return null;
    }

    public void setNeighboringCell(int userId, String pkg, List<BCell> cells) {
        try {
            getService().setNeighboringCell(userId, pkg, cells);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public void setGlobalCell(BCell cell) {
        try {
            getService().setGlobalCell(cell);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public void setGlobalAllCell(List<BCell> cells) {
        try {
            getService().setGlobalAllCell(cells);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public void setGlobalNeighboringCell(List<BCell> cells) {
        try {
            getService().setGlobalNeighboringCell(cells);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public BCell getCell(int userId, String pkg) {
        try {
            return getService().getCell(userId, pkg);
        } catch (Throwable e) {
            e.printStackTrace();
        }
        return null;
    }

    public List<BCell> getAllCell(int userId, String pkg) {
        try {
            return getService().getAllCell(userId, pkg);
        } catch (Throwable e) {
            e.printStackTrace();
        }
        return new ArrayList<>();
    }

    public void setLocation(int userId, String pkg, BLocation location) {
        try {
            getService().setLocation(userId, pkg, location);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public BLocation getLocation(int userId, String pkg) {
        try {
            return getService().getLocation(userId, pkg);
        } catch (Throwable e) {
            e.printStackTrace();
        }
        return null;
    }

    /**
     * Patch 32: the stored per-app location IGNORING the pattern
     * (getLocation() returns null in CLOSE_MODE even when a
     * location was stored). The clone-start seed uses this to
     * tell "never seeded" (null) from "seeded, then turned off".
     */
    public BLocation getStoredLocation(int userId, String pkg) {
        try {
            return getService().getStoredLocation(userId, pkg);
        } catch (Throwable e) {
            e.printStackTrace();
        }
        return null;
    }

    public void setGlobalLocation(BLocation location) {
        try {
            getService().setGlobalLocation(location);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public BLocation getGlobalLocation() {
        try {
            return getService().getGlobalLocation();
        } catch (Throwable e) {
            e.printStackTrace();
        }
        return null;
    }

    public void requestLocationUpdates(IBinder listener) {
        try {
            getService().requestLocationUpdates(listener, BActivityThread.getAppPackageName(), BActivityThread.getUserId());
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public void removeUpdates(IBinder listener) {
        try {
            getService().removeUpdates(listener);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }
}
