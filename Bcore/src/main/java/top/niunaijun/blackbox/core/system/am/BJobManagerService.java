package top.niunaijun.blackbox.core.system.am;

import android.app.job.JobInfo;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.Binder;
import android.os.RemoteException;
import android.text.TextUtils;

import java.util.HashMap;
import java.util.Map;

import black.android.app.job.BRJobInfo;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.system.BProcessManagerService;
import top.niunaijun.blackbox.core.system.ISystemService;
import top.niunaijun.blackbox.core.system.ProcessRecord;
import top.niunaijun.blackbox.core.system.pm.BPackageManagerService;
import top.niunaijun.blackbox.entity.JobRecord;
import top.niunaijun.blackbox.fake.hook.Patch131Marker;
import top.niunaijun.blackbox.proxy.ProxyManifest;

/**
 * Created by Milk on 4/2/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class BJobManagerService extends IBJobManagerService.Stub implements ISystemService {
    private static final BJobManagerService sService = new BJobManagerService();

    // Patch 131: userId_process_jobId. The old
    // process_jobId key collided across virtual users: the
    // same app cloned into two users shares process name and
    // usually job ids, so the second user schedule overwrote
    // the first user record and a query for either user
    // answered the last writer record. Guarded by
    // synchronized (mJobRecords): schedule, query and
    // cancelAll arrive on binder threads.
    private final Map<String, JobRecord> mJobRecords = new HashMap<>();

    public static BJobManagerService get() {
        return sService;
    }

    @Override
    public JobInfo schedule(JobInfo info, int userId) throws RemoteException {
        userId = top.niunaijun.blackbox.core.system.BProcessManagerService.get().effectiveCallerUserIdStrict(userId);
        if (userId < 0) { return null; }
        // A null JobInfo (or one without a service) used to NPE here at
        // info.getService() and kill the calling clone process — WhatsApp
        // Business hit this during startup init. Return null, not the
        // job itself: the caller (IJobServiceProxy) answers
        // RESULT_FAILURE for a null job and never hands it to the real
        // scheduler, which would NPE on a serviceless job itself when
        // it builds the JobStatus.
        if (info == null || info.getService() == null) {
            return null;
        }
        { top.niunaijun.blackbox.core.system.ProcessRecord _r =
                top.niunaijun.blackbox.core.system.BProcessManagerService.get().callingGuestRecord();
          if (_r != null && !_r.getPackageName().equals(
                  info.getService().getPackageName())) {
              return null;
          } }
        ComponentName componentName = info.getService();
        Intent intent = new Intent();
        intent.setComponent(componentName);
        ResolveInfo resolveInfo = BPackageManagerService.get().resolveService(intent, PackageManager.GET_META_DATA, null, userId);
        if (resolveInfo == null) {
            // Patch 21 (Audit 7 S4-D3): return null, matching the
            // null/serviceless branch above. Returning the original
            // JobInfo here handed an unresolvable job to the real
            // scheduler (via IJobServiceProxy, which only answers
            // RESULT_FAILURE for a null job) — breaking this method's
            // own stated contract.
            return null;
        }
        // Patch 60 (review R6): a ResolveInfo with a null serviceInfo
        // (package not installed for this user) fails the same way as
        // an unresolved service.
        if (resolveInfo.serviceInfo == null) {
            return null;
        }
        ServiceInfo serviceInfo = resolveInfo.serviceInfo;
        ProcessRecord processRecord = BProcessManagerService.get().findProcessRecord(serviceInfo.packageName, serviceInfo.processName, userId);
        if (processRecord == null) {
            processRecord = BProcessManagerService.get().
                    startProcessLocked(serviceInfo.packageName, serviceInfo.processName, userId, -1, Binder.getCallingPid());
            if (processRecord == null) {
                throw new RuntimeException(
                        "Unable to create Process " + serviceInfo.processName);
            }
        }
        return scheduleJob(processRecord, info, serviceInfo);
    }

    @Override
    public JobRecord queryJobRecord(String processName, int jobId, int userId) throws RemoteException {
        { top.niunaijun.blackbox.core.system.ProcessRecord _r =
                top.niunaijun.blackbox.core.system.BProcessManagerService.get().callingGuestRecord();
          if (_r != null) processName = _r.processName; }
        userId = top.niunaijun.blackbox.core.system.BProcessManagerService.get().effectiveCallerUserIdStrict(userId);
        if (userId < 0) { return null; }
        synchronized (mJobRecords) {
            return mJobRecords.get(formatKey(userId, processName, jobId));
        }
    }

    public JobInfo scheduleJob(ProcessRecord processRecord, JobInfo info, ServiceInfo serviceInfo) {
        JobRecord jobRecord = new JobRecord();
        jobRecord.mJobInfo = info;
        jobRecord.mServiceInfo = serviceInfo;

        // Patch 131: the user id comes from the process record
        // the server itself created for this schedule, never
        // from the guest supplied JobInfo.
        synchronized (mJobRecords) {
            mJobRecords.put(formatKey(processRecord.userId,
                    processRecord.processName, info.getId()), jobRecord);
        }
        Patch131Marker.mark("JobKey.served", "BY_DESIGN",
                "user=" + processRecord.userId
                        + " process=" + processRecord.processName
                        + " jobId=" + info.getId());
        BRJobInfo.get(info)._set_service(new ComponentName(BlackBoxCore.getHostPkg(), ProxyManifest.getProxyJobService(processRecord.bpid)));
        return info;
    }

    @Override
    public void cancelAll(String processName, int userId) throws RemoteException {
        { top.niunaijun.blackbox.core.system.ProcessRecord _r =
                top.niunaijun.blackbox.core.system.BProcessManagerService.get().callingGuestRecord();
          if (_r != null) processName = _r.processName; }
        userId = top.niunaijun.blackbox.core.system.BProcessManagerService.get().effectiveCallerUserIdStrict(userId);
        if (userId < 0) { return; }
        if (TextUtils.isEmpty(processName)) return;
        int matched = 0;
        synchronized (mJobRecords) {
            for (String key : mJobRecords.keySet()) {
                // Patch 131: only this user records match; the
                // old process prefix also matched every other
                // user clone of the same app.
                if (key.startsWith(userId + "_" + processName + "_")) {
                    JobRecord jobRecord = mJobRecords.get(key);
                    matched++;
                    // todo
                }
            }
        }
        Patch131Marker.mark("JobKey.cancelAll", "BY_DESIGN",
                "user=" + userId + " process=" + processName
                        + " matched=" + matched);
    }

    @Override
    public int cancel(String processName, int jobId, int userId) throws RemoteException {
        { top.niunaijun.blackbox.core.system.ProcessRecord _r =
                top.niunaijun.blackbox.core.system.BProcessManagerService.get().callingGuestRecord();
          if (_r != null) processName = _r.processName; }
        userId = top.niunaijun.blackbox.core.system.BProcessManagerService.get().effectiveCallerUserIdStrict(userId);
        if (userId < 0) { return 0; }
        return jobId;
    }

    private String formatKey(int userId, String processName, int jobId) {
        return userId + "_" + processName + "_" + jobId;
    }

    @Override
    public void systemReady() {

    }
}
