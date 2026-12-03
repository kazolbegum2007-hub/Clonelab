// IBXposedManagerService.aidl

package top.niunaijun.blackbox.core.system.pm;

import java.util.List;
import top.niunaijun.blackbox.entity.pm.InstalledModule;

interface IBXposedManagerService {
    boolean isXPEnable();
    void setXPEnable(boolean enable);
    boolean isModuleEnable(String packageName);
    void setModuleEnable(String packageName, boolean enable);
    List<InstalledModule> getInstalledModules();
    void killAllProcesses();
    void killPackageAsUser(String packageName, int userId);
    // Patch 30: per-clone Xposed scope. isModuleScoped is the
    // load-time gate (BActivityThread.loadXposed); the other three
    // are the profile screen's read/write API.
    boolean isModuleScoped(String modulePkg, int userId, String clonePkg);
    boolean isModuleScopedForUser(String modulePkg, int userId);
    void setModuleScope(String modulePkg, int userId, String clonePkg, boolean scoped);
    void setModuleScopeAllClones(String modulePkg, int userId, boolean scoped);
}