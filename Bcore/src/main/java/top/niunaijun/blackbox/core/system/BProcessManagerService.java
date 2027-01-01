package top.niunaijun.blackbox.core.system;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Process;
import android.os.RemoteException;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.IBActivityThread;
import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.core.system.notification.BNotificationManagerService;
import top.niunaijun.blackbox.core.system.pm.BPackageManagerService;
import top.niunaijun.blackbox.core.system.user.BUserHandle;
import top.niunaijun.blackbox.entity.AppConfig;
import top.niunaijun.blackbox.fake.hook.Patch131Marker;
import top.niunaijun.blackbox.proxy.ProxyManifest;
import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.compat.ApplicationThreadCompat;
import top.niunaijun.blackbox.utils.compat.BundleCompat;
import top.niunaijun.blackbox.utils.provider.ProviderCall;

/**
 * Created by Milk on 4/2/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class BProcessManagerService implements ISystemService {
    public static final String TAG = "BProcessManager";

    public static BProcessManagerService sBProcessManagerService = new BProcessManagerService();
    private final Map<Integer, Map<String, ProcessRecord>> mProcessMap = new HashMap<>();
    private final List<ProcessRecord> mPidsSelfLocked = new ArrayList<>();
    private final Object mProcessLock = new Object();
    // Patch 115 (item 1): last stub slot (bpid) intentionally
    // stopped per package+user, so a second Stop can still
    // cancel a pending sticky restart after the process record
    // is already gone. Guarded by mProcessLock. Entries are
    // only used while that bpid is not assigned to a live
    // process (checked at use), so a reused slot belonging to
    // another clone is never stopped through a stale entry.
    private final Map<String, Integer> mIntentionalStopBpid = new HashMap<>();
    // Patch 163 step 1d: bpid -> {package, process, user}
    // tombstone so a record-less stub slot can restart only
    // the exact clone that last occupied its slot.
    private final Map<Integer, String[]> mSlotTombstone =
            new HashMap<>();

    public static BProcessManagerService get() {
        return sBProcessManagerService;
    }

    public ProcessRecord startProcessLocked(String packageName, String processName, int userId, int bpid, int callingPid) {
        ApplicationInfo info = BPackageManagerService.get().getApplicationInfo(packageName, 0, userId);
        if (info == null)
            return null;
        // Patch 162/225: merge+sweep this clone's legacy
        // host-dir WebView folders server-side before guest
        // bind. Server-side only: in the guest the IO
        // redirect would rewrite the host path into the
        // virtual folder and wipe live WebView data.
        // Patch225: ONLY when no process of this clone is
        // running. The old every-start sweep ran while a
        // secondary process held the virtual DBs open and
        // deleted legacy login storage the dstSize==0 guard
        // had refused to migrate. The check and the sweep
        // are serialized on mProcessLock so no process of
        // this clone can register mid-merge; a concurrent
        // start re-checks (and re-merges idempotently)
        // under the same lock before it registers.
        try {
            synchronized (mProcessLock) {
                int running225 = countCloneProcesses225(
                        packageName, userId);
                if (running225 > 0) {
                    Slog.w(TAG, "Patch225.SweepSkippedRunning"
                            + " processes=" + running225
                            + " pkg=" + packageName);
                    top.niunaijun.blackbox.app.HookAudit
                            .recordPine(
                                    "Patch225.SweepSkippedRunning",
                                    "BY_DESIGN",
                                    "processes=" + running225);
                } else {
                    File hostDataDir = BlackBoxCore.getContext()
                            .getFilesDir().getParentFile();
                    int legacyRemoved = FileUtils
                            .deleteLegacyHostWebViewDirs(
                                    hostDataDir, userId,
                                    packageName);
                    // Patch245: quota state + one-time
                    // quarantine, same no-running-clone
                    // gate, after the sweep. Rename only,
                    // never delete; see FileUtils.
                    FileUtils.quotaStateAndQuarantine245(
                            hostDataDir, userId,
                            packageName);
                    if (legacyRemoved > 0) {
                        Slog.w(TAG, "Patch225 legacy host"
                                + " WebView roots merged+removed="
                                + legacyRemoved
                                + " pkg=" + packageName);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        ProcessRecord app;
        int buid = BUserHandle.getUid(userId, BPackageManagerService.get().getAppId(packageName));
        synchronized (mProcessLock) {
            Map<String, ProcessRecord> bProcess = mProcessMap.get(buid);

            if (bProcess == null) {
                bProcess = new HashMap<>();
            }
            if (bpid == -1) {
                app = bProcess.get(processName);
                if (app != null) {
                    if (app.initLock != null) {
                        app.initLock.block();
                    }
                    if (app.bActivityThread != null) {
                        return app;
                    }
                }
                bpid = getUsingBPidL();
                Slog.d(TAG, "init bUid = " + buid + ", bPid = " + bpid);
            }
            if (bpid == -1) {
                throw new RuntimeException("No processes available");
            }
            app = new ProcessRecord(info, processName);
            app.uid = Process.myUid();
            app.bpid = bpid;
            app.buid = BPackageManagerService.get().getAppId(packageName);
            app.callingBUid = getBUidByPidOrPackageName(callingPid, packageName);
            app.userId = userId;

            bProcess.put(processName, app);
            mPidsSelfLocked.add(app);

            synchronized (mProcessMap) {
                mProcessMap.put(buid, bProcess);
            }
            if (!initAppProcessL(app)) {
                //init process fail
                bProcess.remove(processName);
                mPidsSelfLocked.remove(app);
                app = null;
            } else {
                app.pid = getPid(BlackBoxCore.getContext(), ProxyManifest.getProcessName(app.bpid));
                mSlotTombstone.put(app.bpid, new String[]{
                        packageName, processName,
                        String.valueOf(userId)});
            }
        }
        return app;
    }

    /** Patch225: live records of one clone. Caller holds
     * mProcessLock. Any process name counts: a secondary
     * process holds the same virtual WebView tree. */
    private int countCloneProcesses225(String packageName,
            int userId) {
        int count225 = 0;
        for (ProcessRecord record225 : mPidsSelfLocked) {
            if (record225.userId == userId
                    && record225.info != null
                    && packageName != null
                    && packageName.equals(
                            record225.info.packageName)) {
                count225++;
            }
        }
        return count225;
    }

    /** Patch225: true while any process of this clone is
     * registered (legacy WebView sweep/removal gate). */
    public boolean isCloneRunning225(String packageName,
            int userId) {
        synchronized (mProcessLock) {
            return countCloneProcesses225(packageName, userId)
                    > 0;
        }
    }

    private int getUsingBPidL() {
        ActivityManager manager = (ActivityManager) BlackBoxCore.getContext().getSystemService(Context.ACTIVITY_SERVICE);
        List<ActivityManager.RunningAppProcessInfo> runningAppProcesses = manager.getRunningAppProcesses();
        // Patch 162: null list must not read as "all slots
        // free" (that handed out slot 0 over a running :p0).
        // Fail closed: no slot.
        if (runningAppProcesses == null) {
            return -1;
        }
        Set<Integer> usingPs = new HashSet<>();
        for (ActivityManager.RunningAppProcessInfo runningAppProcess : runningAppProcesses) {
            int i = parseBPid(runningAppProcess.processName);
            usingPs.add(i);
        }
        for (int i = 0; i < ProxyManifest.FREE_COUNT; i++) {
            if (usingPs.contains(i)) {
                continue;
            }
            return i;
        }
        return -1;
    }

    public void restartAppProcess(String packageName, String processName, int userId) {
        synchronized (mProcessLock) {
            int callingUid = Binder.getCallingUid();
            int callingPid = Binder.getCallingPid();
            ProcessRecord app = findProcessByPid(callingPid);;
            if (app == null) {
                String stubProcessName = getProcessName(BlackBoxCore.getContext(), callingPid);
                int bpid = parseBPid(stubProcessName);
                // Patch 163 step 1d: record-less slot may
                // restart only its tombstone clone, exact
                // package/process/user, consumed once.
                String[] tomb = bpid >= 0
                        ? mSlotTombstone.get(bpid) : null;
                if (tomb == null
                        || !tomb[0].equals(packageName)
                        || !tomb[1].equals(processName)
                        || !tomb[2].equals(
                                String.valueOf(userId))) {
                    return;
                }
                mSlotTombstone.remove(bpid);
                startProcessLocked(packageName, processName, userId, bpid, callingPid);
            }
        }
    }

    private int parseBPid(String stubProcessName) {
        String prefix;
        if (stubProcessName == null) {
            return -1;
        } else {
            prefix = BlackBoxCore.getHostPkg() + ":p";
        }
        if (stubProcessName.startsWith(prefix)) {
            try {
                return Integer.parseInt(stubProcessName.substring(prefix.length()));
            } catch (NumberFormatException e) {
                // ignore
            }
        }
        return -1;
    }

    private boolean initAppProcessL(ProcessRecord record) {
        Log.d(TAG, "initProcess: " + record.processName);
        AppConfig appConfig = record.getClientConfig();
        Bundle bundle = new Bundle();
        bundle.putParcelable(AppConfig.KEY, appConfig);
        Bundle init = ProviderCall.callSafely(record.getProviderAuthority(), "_Black_|_init_process_", null, bundle);
        // Patch 95 (Phase 2 F2, server side): the client can die before
        // answering, then callSafely returns null — BundleCompat.getBinder
        // has no null-check, so the next line would NPE and kill :black.
        // A null init Bundle just means the client is gone: fail the
        // start like a dead appThread below.
        if (init == null) {
            Log.e(TAG, "initAppProcessL: null init Bundle from " + record.processName + " (client dead?)");
            return false;
        }
        IBinder appThread = BundleCompat.getBinder(init, "_Black_|_client_");
        if (appThread == null || !appThread.isBinderAlive()) {
            return false;
        }
        attachClientL(record, appThread);

        createProc(record);
        return true;
    }

    private void attachClientL(final ProcessRecord app, final IBinder appThread) {
        IBActivityThread activityThread = IBActivityThread.Stub.asInterface(appThread);
        if (activityThread == null) {
            app.kill();
            return;
        }
        try {
            appThread.linkToDeath(new IBinder.DeathRecipient() {
                @Override
                public void binderDied() {
                    Log.d(TAG, "App Died: " + app.processName);
                    appThread.unlinkToDeath(this, 0);
                    onProcessDie(app);
                }
            }, 0);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        app.bActivityThread = activityThread;
        try {
            app.appThread = ApplicationThreadCompat.asInterface(activityThread.getActivityThread());
        } catch (RemoteException e) {
            e.printStackTrace();
        }
        app.initLock.open();
    }

    public void onProcessDie(ProcessRecord record) {
        synchronized (mProcessLock) {
            record.kill();
            Map<String, ProcessRecord> process = mProcessMap.get(record.buid);
            if (process != null) {
                process.remove(record.processName);
                if (process.isEmpty()) {
                    mProcessMap.remove(record.buid);
                }
            }
            mPidsSelfLocked.remove(record);

            removeProc(record);
            BNotificationManagerService.get().deletePackageNotification(record.getPackageName(), record.userId);
        }
    }

    public ProcessRecord findProcessRecord(String packageName, String processName, int userId) {
        synchronized (mProcessMap) {
            int appId = BPackageManagerService.get().getAppId(packageName);
            int buid = BUserHandle.getUid(userId, appId);
            Map<String, ProcessRecord> processRecordMap = mProcessMap.get(buid);
            if (processRecordMap == null)
                return null;
            return processRecordMap.get(processName);
        }
    }

    public void killAllByPackageName(String packageName) {
        synchronized (mProcessLock) {
            synchronized (mPidsSelfLocked) {
                List<ProcessRecord> tmp = new ArrayList<>(mPidsSelfLocked);
                int appId = BPackageManagerService.get().getAppId(packageName);
                for (ProcessRecord processRecord : mPidsSelfLocked) {
                    int appId1 = BUserHandle.getAppId(processRecord.buid);
                    if (appId == appId1) {
                        mProcessMap.remove(processRecord.buid);
                        tmp.remove(processRecord);
                        processRecord.kill();
                    }
                }
                mPidsSelfLocked.clear();
                mPidsSelfLocked.addAll(tmp);
            }
        }
    }

    public void killPackageAsUser(String packageName, int userId) {
        synchronized (mProcessLock) {
            int buid = BUserHandle.getUid(userId, BPackageManagerService.get().getAppId(packageName));
            Map<String, ProcessRecord> process = mProcessMap.get(buid);
            if (process == null) {
                // Patch 115 (item 1): no live record — a sticky
                // restart of the stub may still be pending from
                // an earlier intentional Stop. Cancel it through
                // the remembered slot, but only while no live
                // process owns that slot now.
                Integer remembered = mIntentionalStopBpid.get(userId + ":" + packageName);
                if (remembered != null && !isBpidInUseLocked(remembered.intValue())) {
                    stopStubServiceLocked(remembered.intValue());
                }
                return;
            }
            for (ProcessRecord value : process.values()) {
                // Patch 115 (item 1): tell AMS the stub service
                // is stopping intentionally BEFORE killing the
                // process. killProcess alone left the
                // START_STICKY ProxyService$PN record in AMS,
                // which restarted the empty :pN process about a
                // second later (Stop resurrection; a second
                // Stop was needed). stopService removes that
                // record synchronously in system_server, so no
                // restart is scheduled. The bpid slot is unique
                // to this clone process (getUsingBPidL) and
                // mProcessLock is held, so no other clone can
                // take the slot in between. Fail-open: any
                // failure falls through to the Patch 114 kill.
                stopStubServiceLocked(value.bpid);
                mIntentionalStopBpid.put(userId + ":" + packageName,
                        Integer.valueOf(value.bpid));
                value.kill();
                mPidsSelfLocked.remove(value);
            }
            mProcessMap.remove(buid);
        }
    }

    /** Patch 115 (item 1): true while a live record owns bpid. Caller holds mProcessLock. */
    private boolean isBpidInUseLocked(int bpid) {
        for (ProcessRecord record : mPidsSelfLocked) {
            if (record.bpid == bpid) {
                return true;
            }
        }
        return false;
    }

    /**
     * Patch 131: stop every clone process of ONE virtual
     * user, and no other user. Profile save calls this (via
     * BPackageManagerService.stopAllPackagesAsUser) after
     * the new profile and its early snapshot are on disk: a
     * running clone holds the old profile in memory and
     * would keep serving it until it happened to restart.
     *
     * The package set comes from the live process records
     * themselves, so infrastructure clones of this user
     * (GMS, WebView) that the installed-apps list hides are
     * stopped too; the host main and server processes are
     * never in mPidsSelfLocked, so they cannot be stopped
     * here. Each package goes through killPackageAsUser,
     * keeping the Patch 115 intentional-stop stub handling.
     * A negative user id (USER_ALL, USER_XPOSED, ...) is
     * refused: this must never widen into kill-everything.
     * One package failing never skips the rest. Returns the
     * number of packages a stop was issued for (0 when that
     * user had nothing running, which is a clean result,
     * not a failure).
     */
    public int killAllByUserId(int userId) {
        if (userId < 0) {
            Patch131Marker.mark("StopUserClones.fallback", "REAL",
                    "refused negative user=" + userId);
            return 0;
        }
        Set<String> packages = new HashSet<String>();
        synchronized (mProcessLock) {
            for (ProcessRecord record : mPidsSelfLocked) {
                if (record.userId == userId
                        && record.info != null
                        && record.info.packageName != null) {
                    packages.add(record.info.packageName);
                }
            }
        }
        int stopped = 0;
        for (String packageName : packages) {
            try {
                killPackageAsUser(packageName, userId);
                stopped++;
            } catch (Throwable e) {
                Patch131Marker.mark("StopUserClones.fallback", "ERROR",
                        "user=" + userId + " pkg=" + packageName
                                + " " + e.getClass().getSimpleName());
            }
        }
        Patch131Marker.mark("StopUserClones.served", "BY_DESIGN",
                "user=" + userId + " packages=" + stopped
                        + " of=" + packages.size());
        return stopped;
    }

    /**
     * Patch136 gap4: distinct running packages of one
     * user (the profile wipe's stop verification). -1 for
     * a negative user id, never a widened count.
     */
    public int countRunningPackagesByUserId(int userId) {
        if (userId < 0) {
            return -1;
        }
        java.util.Set<String> packages =
                new java.util.HashSet<String>();
        synchronized (mProcessLock) {
            for (ProcessRecord record : mPidsSelfLocked) {
                if (record.userId == userId
                        && record.info != null
                        && record.info.packageName != null) {
                    packages.add(record.info.packageName);
                }
            }
        }
        return packages.size();
    }

    /**
     * Patch 115 (item 1): stopService for one stub slot.
     * Component-only intent: AMS matches the service record by
     * component; a non-matching stop returns false and changes
     * nothing. Never throws.
     */
    private void stopStubServiceLocked(int bpid) {
        try {
            Intent stub = new Intent();
            stub.setComponent(new ComponentName(BlackBoxCore.getHostPkg(),
                    ProxyManifest.getProxyService(bpid)));
            BlackBoxCore.getContext().stopService(stub);
        } catch (Throwable ignored) {
            // Fail-open: the kill below is the Patch 114 path.
        }
    }

    /**
     * 杀掉全部容器应用进程。全局配置（如启用 Xposed、模块开关）变更时调用：
     * 已运行的容器进程在 bindApplication 里 isInit() 短路，不会再执行
     * loadXposed 等初始化，复用旧进程会让新配置永远不生效。
     */
    public void killAllProcesses() {
        synchronized (mProcessLock) {
            synchronized (mPidsSelfLocked) {
                for (ProcessRecord processRecord : mPidsSelfLocked) {
                    processRecord.kill();
                }
                mPidsSelfLocked.clear();
                mProcessMap.clear();
            }
        }
    }

    public List<ProcessRecord> getPackageProcessAsUser(String packageName, int userId) {
        synchronized (mProcessMap) {
            int buid = BUserHandle.getUid(userId, BPackageManagerService.get().getAppId(packageName));
            Map<String, ProcessRecord> process = mProcessMap.get(buid);
            if (process == null)
                return new ArrayList<>();
            return new ArrayList<>(process.values());
        }
    }

    public int getBUidByPidOrPackageName(int pid, String packageName) {
        ProcessRecord callingProcess = findProcessByPid(pid);
        if (callingProcess == null) {
            return BPackageManagerService.get().getAppId(packageName);
        }
        return BUserHandle.getAppId(callingProcess.buid);
    }

    public int getUserIdByCallingPid(int callingPid) {
        ProcessRecord callingProcess = findProcessByPid(callingPid);
        if (callingProcess == null) {
            return 0;
        }
        return callingProcess.userId;
    }

    public ProcessRecord findProcessByPid(int pid) {
        synchronized (mPidsSelfLocked) {
            for (ProcessRecord processRecord : mPidsSelfLocked) {
                if (processRecord.pid == pid)
                    return processRecord;
            }
            return null;
        }
    }

    // Patch 163 step 1b (leak audit 1.1/1.3): server methods
    // trusted their userId/packageName parameters, so a guest
    // holding a server binder (SystemCallProvider "VM") could
    // ask for another user/package/host record and the real
    // value went out before any check. Caller identity now
    // comes from Binder.getCallingPid() -> ProcessRecord.
    // Trusted = this server process itself (local calls) or
    // the host main process (CloneLab UI). A guest caller is
    // bound to its own user/package; an unknown caller (no
    // record, not host main/server) is untrusted and gets
    // empty/denied from identity-returning methods. Doubt =
    // block, before the value goes out.
    public ProcessRecord callingGuestRecord() {
        return findProcessByPid(Binder.getCallingPid());
    }

    public String callingGuestPackage() {
        ProcessRecord r = callingGuestRecord();
        return r != null && r.info != null ? r.info.packageName : null;
    }

    public boolean isTrustedCaller() {
        int callingPid = Binder.getCallingPid();
        if (callingPid == Process.myPid()) {
            return true;
        }
        if (findProcessByPid(callingPid) != null) {
            return false;
        }
        // Patch 163 step 5: process-name spoof by another
        // app (different uid) is not trusted.
        if (Binder.getCallingUid() != Process.myUid()) {
            return false;
        }
        try {
            String processName = getProcessName(
                    BlackBoxCore.getContext(), callingPid);
            return BlackBoxCore.getHostPkg().equals(processName)
                    || (BlackBoxCore.getHostPkg() + ":black")
                            .equals(processName);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Effective userId for a server call: trusted callers
     * keep the requested user, guest callers are forced to
     * their own, unknown callers get -1 (deny). */
    public int effectiveCallerUserId(int requestedUserId) {
        if (isTrustedCaller()) {
            return requestedUserId;
        }
        ProcessRecord record = callingGuestRecord();
        if (record == null) {
            return -1;
        }
        // USER_XPOSED is the shared module domain: a known
        // guest loads module code from it during bind
        // (BActivityThread.loadXposed ->
        // InstalledModule.getApplication), so reading module
        // records there is intentional sharing, not another
        // clone's data. Unknown callers still denied above.
        if (requestedUserId == BUserHandle.USER_XPOSED) {
            return BUserHandle.USER_XPOSED;
        }
        return record.userId;
    }

    /** Strict variant without the USER_XPOSED module-domain
     * exception, for sensitive per-user stores (accounts):
     * a guest asking for -4 there would reach a store shared
     * by every clone. Guest is forced to its own user,
     * unknown denied, trusted unchanged. */
    public int effectiveCallerUserIdStrict(int requestedUserId) {
        if (isTrustedCaller()) {
            return requestedUserId;
        }
        ProcessRecord record = callingGuestRecord();
        return record != null ? record.userId : -1;
    }

    private static String getProcessName(Context context, int pid) {
        String processName = null;
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        for (ActivityManager.RunningAppProcessInfo info : am.getRunningAppProcesses()) {
            if (info.pid == pid) {
                processName = info.processName;
                break;
            }
        }
        if (processName == null) {
            throw new RuntimeException("processName = null");
        }
        return processName;
    }

    public static int getPid(Context context, String processName) {
        try {
            ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            List<ActivityManager.RunningAppProcessInfo> runningAppProcesses = manager.getRunningAppProcesses();
            for (ActivityManager.RunningAppProcessInfo runningAppProcess : runningAppProcesses) {
                if (runningAppProcess.processName.equals(processName)) {
                    return runningAppProcess.pid;
                }
            }
        } catch (Throwable e) {
            e.printStackTrace();
        }
        return -1;
    }

    private static void createProc(ProcessRecord record) {
        File cmdline = new File(BEnvironment.getProcDir(record.bpid), "cmdline");
        try {
            FileUtils.writeToFile(record.processName.getBytes(), cmdline);
        } catch (IOException ignored) {
        }
    }

    private static void removeProc(ProcessRecord record) {
        FileUtils.deleteDir(BEnvironment.getProcDir(record.bpid));
    }

    @Override
    public void systemReady() {
        FileUtils.deleteDir(BEnvironment.getProcDir());
    }
}
