package top.niunaijun.blackbox.core.system.user;

import android.os.Parcel;
import android.os.RemoteException;

import androidx.core.util.AtomicFile;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import top.niunaijun.blackbox.app.Patch127Snapshot;
import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.core.system.BlackBoxSystem;
import top.niunaijun.blackbox.core.system.ISystemService;
import top.niunaijun.blackbox.core.system.accounts.BAccountManagerService;
import top.niunaijun.blackbox.core.system.pm.BPackageManagerService;
import top.niunaijun.blackbox.utils.CloseUtils;
import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Created by Milk on 4/22/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class BUserManagerService extends IBUserManagerService.Stub implements ISystemService {
    private static BUserManagerService sService = new BUserManagerService();
    public final HashMap<Integer, BUserInfo> mUsers = new HashMap<>();
    public final Object mUserLock = new Object();

    public static BUserManagerService get() {
        return sService;
    }

    @Override
    public void systemReady() {
        scanUserL();
    }

    @Override
    public BUserInfo getUserInfo(int userId) {
        // Patch 163 step 1c: guest sees only its own user.
        userId = top.niunaijun.blackbox.core.system
                .BProcessManagerService.get()
                .effectiveCallerUserId(userId);
        if (userId < 0) return null;
        synchronized (mUserLock) {
            return mUsers.get(userId);
        }
    }

    @Override
    public boolean exists(int userId) {
        synchronized (mUsers) {
            return mUsers.get(userId) != null;
        }
    }

    @Override
    public BUserInfo createUser(int userId) throws RemoteException {
        // Patch 163 step 1c: user management is host-only.
        // Internal server creation (module install creating
        // USER_XPOSED, startup) runs with trusted identity:
        // local server call or host UI install flow.
        if (!top.niunaijun.blackbox.core.system
                .BProcessManagerService.get().isTrustedCaller()) {
            return null;
        }
        BUserInfo created;
        synchronized (mUserLock) {
            if (exists(userId)) {
                return getUserInfo(userId);
            }
            created = createUserLocked(userId);
        }
        // Patch 90: a virtual user created AFTER startup gets the
        // pre-install packages (WebView + Trichrome) too, or its
        // clones hit the same MissingWebViewPackageException. The hook
        // lives here in createUser() — NOT inside createUserLocked(),
        // which also runs under mUserLock during the startup scan
        // (scanUserL loads persisted users straight into mUsers; those
        // are covered by BlackBoxSystem.startup() instead). Installed
        // OUTSIDE mUserLock: installPackageAsUser takes mInstallLock
        // and can call back into createUser for a missing user — the
        // user exists by now, so that call returns immediately and
        // cannot recurse. Phantom ids (USER_ALL = -1) never get
        // packages. Failures are logged, never thrown: user creation
        // must not fail because a WebView variant is absent.
        if (userId >= 0) {
            try {
                BlackBoxSystem.installPreInstallPackagesForUser(userId);
            } catch (Throwable t) {
                Slog.e("BUserManagerService", "P90 pre-install for new user " + userId + " failed", t);
            }
            // Patch 110 (item 7): repair the WebView renderer pool
            // now that the pre-install above may have created the
            // WebView record. On a fresh CloneLab install startup()
            // runs with no users (its ensureWebViewRendererServices()
            // no-ops: no WebView record yet), then user 0 is created
            // here and WebView is pre-installed with only
            // SandboxedProcessService0/1 in the resolver (2/40,
            // missing 2..39) — nothing re-ran the repair, so H5
            // pages (Mako Task/Credit) could never bind a renderer
            // (Service12/13) and spun forever. Existing users are
            // already covered by BlackBoxSystem.startup(), so this
            // call lives only on the createUser path rather than in
            // installPreInstallPackagesForUser(), where it would
            // re-run per user during startup for no new coverage.
            // Idempotent; fail-open: ensureWebViewRendererServices()
            // already guards itself, and this try/catch keeps even a
            // failure there from breaking user creation. Separate
            // try so it still runs if the pre-install threw after
            // creating the record.
            try {
                BPackageManagerService.get().ensureWebViewRendererServices();
            } catch (Throwable t) {
                Slog.e("BUserManagerService", "P110 webview renderer ensure for new user " + userId + " failed", t);
            }
        }
        return created;
    }

    @Override
    public List<BUserInfo> getUsers() {
        // Patch 163 step 1b: a guest caller sees only its own
        // virtual user, never the full user list; unknown
        // caller sees none. Trusted (host UI/server) unchanged.
        top.niunaijun.blackbox.core.system.BProcessManagerService
                processManager = top.niunaijun.blackbox.core
                        .system.BProcessManagerService.get();
        boolean trusted = processManager.isTrustedCaller();
        top.niunaijun.blackbox.core.system.ProcessRecord caller =
                trusted ? null
                        : processManager.callingGuestRecord();
        synchronized (mUsers) {
            ArrayList<BUserInfo> bUsers = new ArrayList<>();
            for (BUserInfo value : mUsers.values()) {
                if (value.id < 0) {
                    continue;
                }
                if (trusted || (caller != null
                        && value.id == caller.userId)) {
                    bUsers.add(value);
                }
            }
            return bUsers;
        }
    }

    public List<BUserInfo> getAllUsers() {
        synchronized (mUsers) {
            return new ArrayList<>(mUsers.values());
        }
    }

    @Override
    public void deleteUser(int userId) throws RemoteException {
        if (!top.niunaijun.blackbox.core.system
                .BProcessManagerService.get().isTrustedCaller()) {
            return;
        }
        synchronized (mUserLock) {
            synchronized (mUsers) {
                BPackageManagerService.get().deleteUser(userId);

                mUsers.remove(userId);
                saveUserInfoLocked();
                FileUtils.deleteDir(BEnvironment.getUserDir(userId));
                FileUtils.deleteDir(BEnvironment.getExternalUserDir(userId));
                // Patch 28: the deleted user's per-user accounts file
                // (accounts-<userId>.conf) must go too, or its accounts
                // would come back if the user id is ever reused. This is
                // the single deletion point — NOT RemoveUserExecutor,
                // which also runs on clear-data of a single app.
                BAccountManagerService.get().deleteUserAccounts(userId);
                // Patch 131: the deleted user early profile
                // snapshot (system/profile-snapshot-<userId>.txt)
                // must go too, for the same reused-id reason as
                // the accounts file above: it lives in the
                // system dir, so the user-dir deletes above do
                // not reach it, and a recreated user with this
                // id would preload the deleted profile before
                // bind. Runs after BPackageManagerService
                // .deleteUser above, which stops that user
                // clones, so no running guest can refresh the
                // snapshot back after this delete. Fail-open
                // inside (Patch131.SnapshotDelete marker): a
                // failed snapshot delete must not abort a user
                // deletion whose packages are already gone.
                Patch127Snapshot.deleteSnapshot(userId);
            }
        }
    }

    private BUserInfo createUserLocked(int userId) {
        BUserInfo bUserInfo = new BUserInfo();
        bUserInfo.id = userId;
        bUserInfo.status = BUserStatus.ENABLE;
        // Patch 28: record the real per-user creation time — BUserInfo.createTime
        // was never set anywhere (always 0). Future per-user timestamps (e.g.
        // install-time migration) can use it.
        bUserInfo.createTime = System.currentTimeMillis();
        mUsers.put(userId, bUserInfo);
        synchronized (mUsers) {
            saveUserInfoLocked();
        }
        return bUserInfo;
    }

    private void saveUserInfoLocked() {
        Parcel parcel = Parcel.obtain();
        AtomicFile atomicFile = new AtomicFile(BEnvironment.getUserInfoConf());
        FileOutputStream fileOutputStream = null;
        try {
            ArrayList<BUserInfo> bUsers = new ArrayList<>(mUsers.values());
            parcel.writeTypedList(bUsers);
            try {
                fileOutputStream = atomicFile.startWrite();
                FileUtils.writeParcelToOutput(parcel, fileOutputStream);
                atomicFile.finishWrite(fileOutputStream);
            } catch (IOException e) {
                e.printStackTrace();
                atomicFile.failWrite(fileOutputStream);
            } finally {
                CloseUtils.close(fileOutputStream);
            }
        } finally {
            parcel.recycle();
        }
    }

    private void scanUserL() {
        synchronized (mUserLock) {
            Parcel parcel = Parcel.obtain();
            InputStream is = null;
            try {
                // AuditFix ISO-10: read through AtomicFile so a crash between
                // startWrite renaming user.conf to .bak and finishWrite
                // recovers the last good copy instead of zero users.
                try {
                    is = new AtomicFile(BEnvironment.getUserInfoConf()).openRead();
                } catch (java.io.FileNotFoundException e) {
                    return;
                }
                byte[] bytes = FileUtils.toByteArray(is);
                parcel.unmarshall(bytes, 0, bytes.length);
                parcel.setDataPosition(0);

                ArrayList<BUserInfo> loadUsers = parcel.createTypedArrayList(BUserInfo.CREATOR);
                if (loadUsers == null)
                    return;
                synchronized (mUsers) {
                    mUsers.clear();
                    for (BUserInfo loadUser : loadUsers) {
                        mUsers.put(loadUser.id, loadUser);
                    }
                }
            } catch (Exception e) {
                e.printStackTrace();
            } finally {
                parcel.recycle();
                CloseUtils.close(is);
            }
        }
    }
}