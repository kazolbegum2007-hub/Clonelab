package top.niunaijun.blackbox.core.system.pm;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Parcel;

import androidx.core.util.AtomicFile;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.core.system.BProcessManagerService;
import top.niunaijun.blackbox.core.system.ISystemService;
import top.niunaijun.blackbox.core.system.user.BUserHandle;
import top.niunaijun.blackbox.entity.pm.InstalledModule;
import top.niunaijun.blackbox.entity.pm.XposedConfig;
import top.niunaijun.blackbox.utils.CloseUtils;
import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.compat.XposedParserCompat;

/**
 * Created by Milk on 5/2/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class BXposedManagerService extends IBXposedManagerService.Stub implements ISystemService, PackageMonitor {
    private static final BXposedManagerService sService = new BXposedManagerService();

    private XposedConfig mXposedConfig;
    private final Object mLock = new Object();
    private BPackageManagerService mPms;
    private final Map<String, InstalledModule> mCacheModule = new HashMap<>();

    public static BXposedManagerService get() {
        return sService;
    }

    public BXposedManagerService() {
    }

    @Override
    public void systemReady() {
        loadModuleStateLr();
        mPms = BPackageManagerService.get();
        mPms.addPackageMonitor(this);
    }

    @Override
    public boolean isXPEnable() {
        synchronized (mLock) {
            return mXposedConfig.enable;
        }
    }

    @Override
    public void setXPEnable(boolean enable) {
        synchronized (mLock) {
            mXposedConfig.enable = enable;
            saveModuleStateLw();
        }
        // 已运行的容器进程不会再走 loadXposed，杀掉后下次启动才生效
        BProcessManagerService.get().killAllProcesses();
    }

    @Override
    public boolean isModuleEnable(String packageName) {
        synchronized (mLock) {
            Boolean enable = mXposedConfig.moduleState.get(packageName);
            return enable != null && enable;
        }
    }

    @Override
    public void setModuleEnable(String packageName, boolean enable) {
        synchronized (mLock) {
            if (!mPms.isInstalled(packageName, BUserHandle.USER_XPOSED)) {
                return;
            }
            mXposedConfig.moduleState.put(packageName, enable);
            saveModuleStateLw();
        }
        BProcessManagerService.get().killAllProcesses();
    }

    @Override
    public List<InstalledModule> getInstalledModules() {
        List<ApplicationInfo> installedApplications = mPms.getInstalledApplications(PackageManager.GET_META_DATA, BUserHandle.USER_XPOSED);
        synchronized (mCacheModule) {
            for (ApplicationInfo installedApplication : installedApplications) {
                if (mCacheModule.containsKey(installedApplication.packageName))
                    continue;
                InstalledModule installedModule = XposedParserCompat.parseModule(installedApplication);
                if (installedModule != null) {
                    mCacheModule.put(installedApplication.packageName, installedModule);
                }
            }
            ArrayList<InstalledModule> installedModules = new ArrayList<>(mCacheModule.values());
            for (InstalledModule installedModule : installedModules) {
                installedModule.enable = isModuleEnable(installedModule.packageName);
            }
            return installedModules;
        }
    }

    @Override
    public void killAllProcesses() {
        BProcessManagerService.get().killAllProcesses();
    }

    @Override
    public void killPackageAsUser(String packageName, int userId) {
        BProcessManagerService.get().killPackageAsUser(packageName, userId);
    }

    // ------------------------------------------------------------------
    // Patch 30: per-clone Xposed scope.
    //
    // Data: XposedConfig.scopeState, userId -> modulePkg -> set of
    // clone packages the module may load in. A null set means ALL
    // clones; an empty set means NO clone; a missing (userId,
    // modulePkg) entry means "never scoped" — the effective rule
    // then depends on the module: C Lab (com.hazbu.xcam) is
    // default-deny (it must be scoped to at least one clone before
    // it loads anywhere, so a fresh C Lab install cannot suddenly
    // fake the camera in every clone); every other module keeps
    // the old behaviour (loads in all clones). This is the
    // LSPosed scope gate's equivalent: the check runs in
    // BActivityThread.loadXposed before the module class is even
    // loaded — a skipped module hooks nothing.
    //
    // First-scope rule: the first setModuleScope call for a
    // (userId, modulePkg) materialises the CURRENT effective state
    // (all installed clones for a normal module, empty for C Lab)
    // and then adds/removes the one clone — so toggling one clone
    // off a normal module does not silently restrict it to a
    // single clone, and toggling one clone on for C Lab does not
    // open every clone. If the installed-clone list cannot be
    // read, the set materialises empty (fail-closed: scope is a
    // restriction, never an opening).
    //
    // Every scope write kills only the affected clone's process
    // (setModuleScope) or all processes (setModuleScopeAllClones):
    // a running clone process never re-runs loadXposed, so the
    // new scope only takes effect after the kill.
    // ------------------------------------------------------------------

    @Override
    public boolean isModuleScoped(String modulePkg, int userId, String clonePkg) {
        if (modulePkg == null || clonePkg == null) {
            return false;
        }
        synchronized (mLock) {
            Set<String> clones = scopeSetLr(modulePkg, userId);
            if (clones == null) {
                // No entry, or an explicit all-clones entry.
                // Missing entry: C Lab denies, others allow.
                Map<String, Set<String>> modules = mXposedConfig.scopeState.get(userId);
                boolean hasEntry = modules != null && modules.containsKey(modulePkg);
                if (!hasEntry) {
                    return !XposedConfig.CLAB_PACKAGE.equals(modulePkg);
                }
                return true;
            }
            return clones.contains(clonePkg);
        }
    }

    @Override
    public boolean isModuleScopedForUser(String modulePkg, int userId) {
        if (modulePkg == null) {
            return false;
        }
        synchronized (mLock) {
            Set<String> clones = scopeSetLr(modulePkg, userId);
            if (clones == null) {
                Map<String, Set<String>> modules = mXposedConfig.scopeState.get(userId);
                boolean hasEntry = modules != null && modules.containsKey(modulePkg);
                if (!hasEntry) {
                    return !XposedConfig.CLAB_PACKAGE.equals(modulePkg);
                }
                return true;
            }
            return !clones.isEmpty();
        }
    }

    @Override
    public void setModuleScope(String modulePkg, int userId, String clonePkg, boolean scoped) {
        if (modulePkg == null || clonePkg == null) {
            return;
        }
        synchronized (mLock) {
            Map<String, Set<String>> modules = mXposedConfig.scopeState.get(userId);
            if (modules == null) {
                modules = new HashMap<String, Set<String>>();
                mXposedConfig.scopeState.put(userId, modules);
            }
            Set<String> clones = modules.get(modulePkg);
            if (clones == null) {
                if (modules.containsKey(modulePkg)) {
                    // Explicit all-clones entry: narrowing it starts
                    // from every installed clone, for ANY module —
                    // C Lab included (it was explicitly opened).
                    clones = installedClonesLr(userId);
                } else {
                    // First scope for this (user, module):
                    // materialise the CURRENT effective state —
                    // all installed clones for a normal module
                    // (its effective state is "all clones"),
                    // empty for C Lab (its effective state is
                    // "no clone").
                    clones = XposedConfig.CLAB_PACKAGE.equals(modulePkg)
                            ? new HashSet<String>()
                            : installedClonesLr(userId);
                }
                modules.put(modulePkg, clones);
            }
            if (scoped) {
                clones.add(clonePkg);
            } else {
                clones.remove(clonePkg);
            }
            saveModuleStateLw();
        }
        BProcessManagerService.get().killPackageAsUser(clonePkg, userId);
    }

    @Override
    public void setModuleScopeAllClones(String modulePkg, int userId, boolean scoped) {
        if (modulePkg == null) {
            return;
        }
        synchronized (mLock) {
            Map<String, Set<String>> modules = mXposedConfig.scopeState.get(userId);
            if (modules == null) {
                modules = new HashMap<String, Set<String>>();
                mXposedConfig.scopeState.put(userId, modules);
            }
            // null = all clones, empty set = no clones.
            modules.put(modulePkg, scoped ? null : new HashSet<String>());
            saveModuleStateLw();
        }
        BProcessManagerService.get().killAllProcesses();
    }

    /**
     * The stored set for (modulePkg, userId), or null when there is
     * no entry OR the entry is an explicit all-clones (null) set.
     * Callers that need the two cases apart must check containsKey
     * themselves (see isModuleScoped above). Must hold mLock.
     */
    private Set<String> scopeSetLr(String modulePkg, int userId) {
        Map<String, Set<String>> modules = mXposedConfig.scopeState.get(userId);
        if (modules == null) {
            return null;
        }
        return modules.get(modulePkg);
    }

    /**
     * Every clone package installed for this user. Fail-closed on
     * any error (an unreadable list materialises empty, so a
     * scope-off toggle can never silently open a module in a clone
     * it should not reach). Must hold mLock.
     */
    private Set<String> installedClonesLr(int userId) {
        Set<String> clones = new HashSet<String>();
        try {
            List<ApplicationInfo> installed = mPms.getInstalledApplications(0, userId);
            if (installed != null) {
                for (ApplicationInfo app : installed) {
                    if (app != null && app.packageName != null) {
                        clones.add(app.packageName);
                    }
                }
            }
        } catch (Throwable ignored) {
            clones.clear();
        }
        return clones;
    }


    private void loadModuleStateLr() {
        File xpModuleConf = BEnvironment.getXPModuleConf();
        if (!xpModuleConf.exists()) {
            mXposedConfig = new XposedConfig();
            saveModuleStateLw();
            return;
        }
        Parcel parcel = null;
        try {
            parcel = FileUtils.readToParcel(xpModuleConf);
            mXposedConfig = new XposedConfig(parcel);
        } catch (Exception e) {
            e.printStackTrace();
            // 解析失败（如旧版本字段错位）不能让 mXposedConfig 保持 null，
            // 否则后续所有调用都会 NPE，主页会永远停在加载中
            if (mXposedConfig == null) {
                mXposedConfig = new XposedConfig();
            }
        } finally {
            if (parcel != null) {
                parcel.recycle();
            }
        }
    }

    private void saveModuleStateLw() {
        Parcel parcel = Parcel.obtain();
        AtomicFile atomicFile = new AtomicFile(BEnvironment.getXPModuleConf());
        FileOutputStream fileOutputStream = null;
        try {
            mXposedConfig.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            fileOutputStream = atomicFile.startWrite();
            FileUtils.writeParcelToOutput(parcel, fileOutputStream);
            atomicFile.finishWrite(fileOutputStream);
        } catch (Exception ignored) {
            atomicFile.failWrite(fileOutputStream);
        } finally {
            parcel.recycle();
            CloseUtils.close(fileOutputStream);
        }
    }

    @Override
    public void onPackageUninstalled(String packageName, boolean removeApp, int userId) {
        if (userId != BUserHandle.USER_XPOSED && userId != BUserHandle.USER_ALL) {
            return;
        }
        synchronized (mCacheModule) {
            mCacheModule.remove(packageName);
        }
        synchronized (mLock) {
            mXposedConfig.moduleState.remove(packageName);
            // Patch 30: an uninstalled module keeps no scope behind
            // — otherwise reinstalling it would inherit a stale
            // per-clone scope (C Lab especially must start
            // default-deny again, not re-open old clones).
            for (Map<String, Set<String>> modules : mXposedConfig.scopeState.values()) {
                if (modules != null) {
                    modules.remove(packageName);
                }
            }
            saveModuleStateLw();
        }
    }

    @Override
    public void onPackageInstalled(String packageName, int userId) {
        if (userId != BUserHandle.USER_XPOSED && userId != BUserHandle.USER_ALL) {
            return;
        }
        synchronized (mCacheModule) {
            mCacheModule.remove(packageName);
        }
        synchronized (mLock) {
            mXposedConfig.moduleState.put(packageName, false);
            saveModuleStateLw();
        }
    }
}
