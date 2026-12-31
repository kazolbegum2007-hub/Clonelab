package top.niunaijun.blackbox.fake.frameworks;

import android.os.RemoteException;

import java.util.Collections;
import java.util.List;

import top.niunaijun.blackbox.core.system.ServiceManager;
import top.niunaijun.blackbox.core.system.user.BUserInfo;
import top.niunaijun.blackbox.core.system.user.IBUserManagerService;
import top.niunaijun.blackbox.fake.hook.Patch132Marker;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Created by Milk on 4/28/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class BUserManager extends BlackManager<IBUserManagerService> {
    private static final BUserManager sUserManager = new BUserManager();

    public static BUserManager get() {
        return sUserManager;
    }

    @Override
    protected String getServiceName() {
        return ServiceManager.USER_MANAGER;
    }

    public BUserInfo createUser(int userId) {
        try {
            return getService().createUser(userId);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        return null;
    }

    public void deleteUser(int userId) {
        try {
            getService().deleteUser(userId);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }

    public List<BUserInfo> getUsers() {
        // Patch 162: getService() returns null when the :black
        // server binder is dead/absent; only RemoteException
        // was caught, so the host NPE-crashed. Guard + marker
        // so an empty list is visibly "server dead", not
        // "no users/clones".
        IBUserManagerService service = getService();
        if (service == null) {
            Slog.e("BUserManager", "Patch162 getUsers: server service null");
            Patch132Marker.mark("Patch162ServerDead", "ERROR",
                    "BUserManager.getUsers service null");
            return Collections.emptyList();
        }
        try {
            List<BUserInfo> users = service.getUsers();
            return users == null ? Collections.<BUserInfo>emptyList() : users;
        } catch (RemoteException e) {
            Slog.e("BUserManager", "Patch162 getUsers failed", e);
            Patch132Marker.mark("Patch162ServerDead", "ERROR",
                    "BUserManager.getUsers " + e);
        }
        return Collections.emptyList();
    }
}
