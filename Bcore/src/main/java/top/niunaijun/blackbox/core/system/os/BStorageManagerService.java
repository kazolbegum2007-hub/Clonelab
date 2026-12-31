package top.niunaijun.blackbox.core.system.os;

import android.net.Uri;
import android.os.Process;
import android.os.RemoteException;
import android.os.storage.StorageVolume;

import java.io.File;

import black.android.os.storage.BRStorageManager;
import black.android.os.storage.BRStorageVolume;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.core.system.ISystemService;
import top.niunaijun.blackbox.core.system.user.BUserHandle;
import top.niunaijun.blackbox.fake.provider.FileProvider;
import top.niunaijun.blackbox.proxy.ProxyManifest;
import top.niunaijun.blackbox.utils.compat.BuildCompat;

/**
 * Created by Milk on 4/10/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class BStorageManagerService extends IBStorageManagerService.Stub implements ISystemService {
    private static final BStorageManagerService sService = new BStorageManagerService();

    public static BStorageManagerService get() {
        return sService;
    }

    public BStorageManagerService() {
    }

    @Override
    public StorageVolume[] getVolumeList(int uid, String packageName, int flags, int userId) throws RemoteException {
        // Patch 163 step 1b: guest caller bound to own user.
        userId = top.niunaijun.blackbox.core.system
                .BProcessManagerService.get()
                .effectiveCallerUserId(userId);
        if (userId < 0) return new StorageVolume[0];
        if (BRStorageManager.get().getVolumeList(0, 0) == null) {
            return null;
        }
        try {
            StorageVolume[] storageVolumes = BRStorageManager.get().getVolumeList(BUserHandle.getUserId(Process.myUid()), 0);
            if (storageVolumes == null || storageVolumes.length == 0)
                return new StorageVolume[0];
            // Patch 163 step 2c: one synthetic primary volume
            // only; real uuid/description/label/id scrubbed.
            StorageVolume volume = storageVolumes[0];
            BRStorageVolume.get(volume)._set_mPath(BEnvironment.getExternalUserDir(userId));
            if (BuildCompat.isPie()) {
                BRStorageVolume.get(volume)._set_mInternalPath(BEnvironment.getExternalUserDir(userId));
            }
            scrubVolumeField(volume, "mUuid", null);
            scrubVolumeField(volume, "mStorageUuid", null);
            scrubVolumeField(volume, "mDescription", null);
            scrubVolumeField(volume, "mUserLabel", null);
            scrubVolumeField(volume, "mId", "emulated");
            scrubVolumeField(volume, "mPrimary", Boolean.TRUE);
            scrubVolumeField(volume, "mRemovable", Boolean.FALSE);
            scrubVolumeField(volume, "mEmulated", Boolean.TRUE);
            scrubVolumeField(volume, "mFsUuid", null);
            scrubVolumeField(volume, "mDiskId", null);
            scrubVolumeField(volume, "mDescriptionId", 0);
            scrubVolumeField(volume, "mState", "mounted");
            // Read-back verify: any scrub that did not take
            // means empty, never the real volume.
            if (!volumeFieldEquals(volume, "mUuid", null)
                    || !volumeFieldEquals(volume,
                            "mStorageUuid", null)
                    || !volumeFieldEquals(volume,
                            "mDescription", null)
                    || !volumeFieldEquals(volume,
                            "mUserLabel", null)
                    || !volumeFieldEquals(volume, "mId",
                            "emulated")
                    || !volumeFieldEquals(volume, "mPrimary",
                            Boolean.TRUE)
                    || !volumeFieldEquals(volume, "mRemovable",
                            Boolean.FALSE)
                    || !volumeFieldEquals(volume, "mEmulated",
                            Boolean.TRUE)
                    || !volumeFieldEquals(volume, "mFsUuid",
                            null)
                    || !volumeFieldEquals(volume, "mDiskId",
                            null)
                    || !volumeFieldEquals(volume,
                            "mDescriptionId", 0)
                    || !volumeFieldEquals(volume, "mState",
                            "mounted")) {
                return new StorageVolume[0];
            }
            return new StorageVolume[]{volume};
        } catch (Exception e) {
            e.printStackTrace();
        }
        return new StorageVolume[0];
    }

    private static boolean volumeFieldEquals(
            StorageVolume volume, String field, Object expected) {
        try {
            java.lang.reflect.Field f = StorageVolume.class
                    .getDeclaredField(field);
            f.setAccessible(true);
            Object actual = f.get(volume);
            return expected == null ? actual == null
                    : expected.equals(actual);
        } catch (NoSuchFieldException e) {
            // Proven absent on this build: nothing to leak
            // through it.
            return true;
        } catch (Throwable e) {
            // Field exists but could not be verified:
            // doubt = block.
            return false;
        }
    }

    private static void scrubVolumeField(StorageVolume volume,
            String field, Object value) {
        try {
            java.lang.reflect.Field f = StorageVolume.class
                    .getDeclaredField(field);
            f.setAccessible(true);
            f.set(volume, value);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public Uri getUriForFile(String file) throws RemoteException {
        // Patch 130: filepath.xml is empty now; never throw into callers.
        try {
            return FileProvider.getUriForFile(BlackBoxCore.getContext(), ProxyManifest.getProxyFileProvider(), new File(file));
        } catch (Throwable e) {
            return null;
        }
    }

    @Override
    public void systemReady() {

    }
}
