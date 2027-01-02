package top.niunaijun.blackbox.core.system.location;

import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.AtomicFile;
import android.util.SparseArray;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.core.system.ISystemService;
import top.niunaijun.blackbox.entity.location.BCell;
import top.niunaijun.blackbox.entity.location.BLocation;
import top.niunaijun.blackbox.entity.location.BLocationConfig;
import top.niunaijun.blackbox.fake.frameworks.BLocationManager;
import top.niunaijun.blackbox.utils.CloseUtils;
import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Fake location
 * plan1: only GPS invocation is valid and other methods like addressed by cells are intercepted at all.
 * plan2: mock fake neighboring cells from LBS database and modify the result of GPS invocation.
 * plan3: cheat internal application at being given permission to access location information but get data from BB.
 * the final testing condition requires UI demo.
 * Created by BlackBoxing on 3/8/22.
 **/
public class BLocationManagerService extends IBLocationManagerService.Stub implements ISystemService {
    public static final String TAG = "BLocationManagerService";

    private static final BLocationManagerService sService = new BLocationManagerService();
    private final SparseArray<HashMap<String, BLocationConfig>> mLocationConfigs = new SparseArray<>();
    private final BLocationConfig mGlobalConfig = new BLocationConfig();
    private final Map<IBinder, LocationRecord> mLocationListeners = new HashMap<>();
    private final Executor mThreadPool = Executors.newCachedThreadPool();

    public static BLocationManagerService get() {
        return sService;
    }

    private BLocationConfig getOrCreateConfig(int userId, String pkg) {
        synchronized (mGlobalConfig) {
            HashMap<String, BLocationConfig> pkgs = mLocationConfigs.get(userId);
            if (pkgs == null) {
                pkgs = new HashMap<>();
                mLocationConfigs.put(userId, pkgs);
            }
            BLocationConfig config = pkgs.get(pkg);
            if (config == null) {
                config = new BLocationConfig();
                config.pattern = BLocationManager.CLOSE_MODE;
                pkgs.put(pkg, config);
            }
            return config;
        }
    }

    public int getPattern(int userId, String pkg) {
        userId = top.niunaijun.blackbox.core.system.BProcessManagerService.get().effectiveCallerUserIdStrict(userId);
        if (userId < 0) { return 0; }
        { top.niunaijun.blackbox.core.system.ProcessRecord _r =
                top.niunaijun.blackbox.core.system.BProcessManagerService.get().callingGuestRecord();
          if (_r != null) pkg = _r.getPackageName(); }
        synchronized (mGlobalConfig) {
            BLocationConfig config = getOrCreateConfig(userId, pkg);
            return config.pattern;
        }
    }

    @Override
    public void setPattern(int userId, String pkg, int pattern) {
        if (!top.niunaijun.blackbox.core.system.BProcessManagerService.get().isTrustedCaller()) { return; }
        synchronized (mGlobalConfig) {
            getOrCreateConfig(userId, pkg).pattern = pattern;
            save();
        }
    }

    @Override
    public void setCell(int userId, String pkg, BCell cell) {
        if (!top.niunaijun.blackbox.core.system.BProcessManagerService.get().isTrustedCaller()) { return; }
        synchronized (mGlobalConfig) {
            getOrCreateConfig(userId, pkg).cell = cell;
            save();
        }
    }

    @Override
    public void setAllCell(int userId, String pkg, List<BCell> cells) {
        if (!top.niunaijun.blackbox.core.system.BProcessManagerService.get().isTrustedCaller()) { return; }
        synchronized (mGlobalConfig) {
            getOrCreateConfig(userId, pkg).allCell = cells;
            save();
        }
    }

    @Override
    public void setNeighboringCell(int userId, String pkg, List<BCell> cells) {
        if (!top.niunaijun.blackbox.core.system.BProcessManagerService.get().isTrustedCaller()) { return; }
        synchronized (mGlobalConfig) {
            getOrCreateConfig(userId, pkg).allCell = cells;
            save();
        }
    }

    @Override
    public List<BCell> getNeighboringCell(int userId, String pkg) {
        userId = top.niunaijun.blackbox.core.system.BProcessManagerService.get().effectiveCallerUserIdStrict(userId);
        if (userId < 0) { return Collections.emptyList(); }
        { top.niunaijun.blackbox.core.system.ProcessRecord _r =
                top.niunaijun.blackbox.core.system.BProcessManagerService.get().callingGuestRecord();
          if (_r != null) pkg = _r.getPackageName(); }
        synchronized (mGlobalConfig) {
            return getOrCreateConfig(userId, pkg).allCell;
        }
    }

    @Override
    public void setGlobalCell(BCell cell) {
        if (!top.niunaijun.blackbox.core.system.BProcessManagerService.get().isTrustedCaller()) { return; }
        synchronized (mGlobalConfig) {
            mGlobalConfig.cell = cell;
            save();
        }
    }

    @Override
    public void setGlobalAllCell(List<BCell> cells) {
        if (!top.niunaijun.blackbox.core.system.BProcessManagerService.get().isTrustedCaller()) { return; }
        synchronized (mGlobalConfig) {
            mGlobalConfig.allCell = cells;
            save();
        }
    }

    @Override
    public void setGlobalNeighboringCell(List<BCell> cells) {
        if (!top.niunaijun.blackbox.core.system.BProcessManagerService.get().isTrustedCaller()) { return; }
        synchronized (mGlobalConfig) {
            mGlobalConfig.neighboringCellInfo = cells;
            save();
        }
    }

    @Override
    public List<BCell> getGlobalNeighboringCell() {
        if (!top.niunaijun.blackbox.core.system.BProcessManagerService.get().isTrustedCaller()) { return Collections.emptyList(); }
        synchronized (mGlobalConfig) {
            return mGlobalConfig.neighboringCellInfo;
        }
    }

    @Override
    public BCell getCell(int userId, String pkg) {
        userId = top.niunaijun.blackbox.core.system.BProcessManagerService.get().effectiveCallerUserIdStrict(userId);
        if (userId < 0) { return null; }
        { top.niunaijun.blackbox.core.system.ProcessRecord _r =
                top.niunaijun.blackbox.core.system.BProcessManagerService.get().callingGuestRecord();
          if (_r != null) pkg = _r.getPackageName(); }
        BLocationConfig config = getOrCreateConfig(userId, pkg);
        switch (config.pattern) {
            case BLocationManager.OWN_MODE:
                return config.cell;
            case BLocationManager.GLOBAL_MODE:
                return mGlobalConfig.cell;
            case BLocationManager.CLOSE_MODE:
            default:
                return null;
        }
    }

    @Override
    public List<BCell> getAllCell(int userId, String pkg) {
        userId = top.niunaijun.blackbox.core.system.BProcessManagerService.get().effectiveCallerUserIdStrict(userId);
        if (userId < 0) { return Collections.emptyList(); }
        { top.niunaijun.blackbox.core.system.ProcessRecord _r =
                top.niunaijun.blackbox.core.system.BProcessManagerService.get().callingGuestRecord();
          if (_r != null) pkg = _r.getPackageName(); }
        BLocationConfig config = getOrCreateConfig(userId, pkg);
        switch (config.pattern) {
            case BLocationManager.OWN_MODE:
                return config.allCell;
            case BLocationManager.GLOBAL_MODE:
                return mGlobalConfig.allCell;
            case BLocationManager.CLOSE_MODE:
            default:
                return null;
        }
    }

    @Override
    public void setLocation(int userId, String pkg, BLocation location) {
        if (!top.niunaijun.blackbox.core.system.BProcessManagerService.get().isTrustedCaller()) { return; }
        synchronized (mGlobalConfig) {
            getOrCreateConfig(userId, pkg).location = location;
            save();
        }
    }

    @Override
    public BLocation getLocation(int userId, String pkg) {
        userId = top.niunaijun.blackbox.core.system.BProcessManagerService.get().effectiveCallerUserIdStrict(userId);
        if (userId < 0) { return null; }
        { top.niunaijun.blackbox.core.system.ProcessRecord _r =
                top.niunaijun.blackbox.core.system.BProcessManagerService.get().callingGuestRecord();
          if (_r != null) pkg = _r.getPackageName(); }
        BLocationConfig config = getOrCreateConfig(userId, pkg);
        switch (config.pattern) {
            case BLocationManager.OWN_MODE:
                return config.location;
            case BLocationManager.GLOBAL_MODE:
                return mGlobalConfig.location;
            case BLocationManager.CLOSE_MODE:
            default:
                return null;
        }
    }

    // Patch 32: stored location ignoring the pattern — see the
    // AIDL comment. Never creates a location, only reports one.
    @Override
    public BLocation getStoredLocation(int userId, String pkg) {
        userId = top.niunaijun.blackbox.core.system.BProcessManagerService.get().effectiveCallerUserIdStrict(userId);
        if (userId < 0) { return null; }
        { top.niunaijun.blackbox.core.system.ProcessRecord _r =
                top.niunaijun.blackbox.core.system.BProcessManagerService.get().callingGuestRecord();
          if (_r != null) pkg = _r.getPackageName(); }
        return getOrCreateConfig(userId, pkg).location;
    }

    @Override
    public void setGlobalLocation(BLocation location) {
        if (!top.niunaijun.blackbox.core.system.BProcessManagerService.get().isTrustedCaller()) { return; }
        synchronized (mGlobalConfig) {
            mGlobalConfig.location = location;
            save();
        }
    }

    @Override
    public BLocation getGlobalLocation() {
        if (!top.niunaijun.blackbox.core.system.BProcessManagerService.get().isTrustedCaller()) { return null; }
        synchronized (mGlobalConfig) {
            return mGlobalConfig.location;
        }
    }

    @Override
    public void requestLocationUpdates(IBinder listener, String packageName, int userId) throws RemoteException {
        userId = top.niunaijun.blackbox.core.system.BProcessManagerService.get().effectiveCallerUserIdStrict(userId);
        if (userId < 0) { return; }
        { top.niunaijun.blackbox.core.system.ProcessRecord _r =
                top.niunaijun.blackbox.core.system.BProcessManagerService.get().callingGuestRecord();
          if (_r != null) packageName = _r.getPackageName(); }
        if (listener == null || !listener.pingBinder()) {
            return;
        }
        if (mLocationListeners.containsKey(listener))
            return;
        listener.linkToDeath(new DeathRecipient() {
            @Override
            public void binderDied() {
                listener.unlinkToDeath(this, 0);
                mLocationListeners.remove(listener);
            }
        }, 0);
        LocationRecord record = new LocationRecord(packageName, userId);
        mLocationListeners.put(listener, record);
        addTask(listener);
    }

    @Override
    public void removeUpdates(IBinder listener) throws RemoteException {
        if (listener == null || !listener.pingBinder()) {
            return;
        }
        mLocationListeners.remove(listener);
    }

    private void addTask(IBinder locationListener) {
        mThreadPool.execute(() -> {
            BLocation lastLocation = null;
            long l = System.currentTimeMillis();
            while (locationListener.pingBinder()) {
                LocationRecord locationRecord = mLocationListeners.get(locationListener);
                if (locationRecord == null) {
                    // Patch 131: was a bare continue — a tight
                    // spin burning a host thread while the
                    // record / fix was absent.
                    sleepQuietly(1000);
                    continue;
                }
                BLocation location = getLocation(locationRecord.userId, locationRecord.packageName);
                if (location == null) {
                    sleepQuietly(1000);
                    continue;
                }
                if (location.equals(lastLocation) && (System.currentTimeMillis() - l) < 3000) {
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException ignored) {
                    }
                    continue;
                }
                lastLocation = location;
                l = System.currentTimeMillis();
                // Patch 131: deliver through the callback
                // shape this release actually has
                // (onLocationChanged(List) on Android 12+);
                // the old mirror call only knew the
                // single-Location shape and threw / never
                // delivered there. deliverLocation never
                // throws, so the host handler stays alive.
                final BLocation fix = location;
                BlackBoxCore.get().getHandler().post(
                        () -> BLocationManager.deliverLocation(
                                locationListener,
                                fix.convert2SystemLocation()));
            }
        });
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ignored) {
        }
    }

    public void save() {
        // AuditFix THR-02: one lock (mGlobalConfig) guards both
        // global and per-package configs; the old two-lock order
        // (configs->save->global vs global->save->configs) deadlocked.
        synchronized (mGlobalConfig) {
            synchronized (mGlobalConfig) {
                Parcel parcel = Parcel.obtain();
                AtomicFile atomicFile = new AtomicFile(BEnvironment.getFakeLocationConf());
                FileOutputStream fileOutputStream = null;
                try {
                    mGlobalConfig.writeToParcel(parcel, 0);

                    parcel.writeInt(mLocationConfigs.size());
                    for (int i = 0; i < mLocationConfigs.size(); i++) {
                        int tmpUserId = mLocationConfigs.keyAt(i);
                        HashMap<String, BLocationConfig> configArrayMap = mLocationConfigs.valueAt(i);
                        parcel.writeInt(tmpUserId);
                        parcel.writeMap(configArrayMap);
                    }
                    parcel.setDataPosition(0);
                    fileOutputStream = atomicFile.startWrite();
                    FileUtils.writeParcelToOutput(parcel, fileOutputStream);
                    atomicFile.finishWrite(fileOutputStream);
                } catch (Throwable e) {
                    e.printStackTrace();
                    atomicFile.failWrite(fileOutputStream);
                } finally {
                    parcel.recycle();
                    CloseUtils.close(fileOutputStream);
                }
            }
        }
    }

    public void loadConfig() {
        Parcel parcel = Parcel.obtain();
        InputStream is = null;
        try {
            // AuditFix ISO-10: AtomicFile.openRead recovers the .bak copy
            // after a crash mid-save; a plain read saw a missing/torn file
            // and the catch below deleted it.
            try {
                is = new AtomicFile(BEnvironment.getFakeLocationConf()).openRead();
            } catch (java.io.FileNotFoundException e) {
                return;
            }
            byte[] bytes = FileUtils.toByteArray(is);
            parcel.unmarshall(bytes, 0, bytes.length);
            parcel.setDataPosition(0);

            synchronized (mGlobalConfig) {
                mGlobalConfig.refresh(parcel);
            }

            synchronized (mGlobalConfig) {
                mLocationConfigs.clear();
                int size = parcel.readInt();
                for (int i = 0; i < size; i++) {
                    int userId = parcel.readInt();
                    HashMap<String, BLocationConfig> configArrayMap = parcel.readHashMap(BLocationConfig.class.getClassLoader());
                    mLocationConfigs.put(userId, configArrayMap);
                    Slog.d(TAG, "load userId: " + userId + ", config: " + configArrayMap);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
            Slog.d(TAG, "bad config");
            FileUtils.deleteDir(BEnvironment.getFakeLocationConf());
        } finally {
            parcel.recycle();
            CloseUtils.close(is);
        }
    }

    @Override
    public void systemReady() {
        loadConfig();
        for (IBinder iBinder : mLocationListeners.keySet()) {
            addTask(iBinder);
        }
    }
}
