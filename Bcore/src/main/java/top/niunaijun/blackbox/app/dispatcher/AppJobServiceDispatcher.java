package top.niunaijun.blackbox.app.dispatcher;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.content.res.Configuration;

import java.util.HashMap;
import java.util.Map;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.entity.JobRecord;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Created by Milk on 4/1/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class AppJobServiceDispatcher {
    private static final String TAG = "AppJobServiceDispatcher";
    private static final AppJobServiceDispatcher sServiceDispatcher = new AppJobServiceDispatcher();
    private final Map<Integer, JobRecord> mJobRecords = new HashMap<>();

    // Patch 102: the null-record warning below logs once per
    // process — a missing JobRecord recurs on every start/stop
    // for the same jobId, and the fact is one line, not a stream.
    // Patch 102 repair (auditor N3): volatile — concurrent
    // binder threads must not emit the one-time log line twice.
    private static volatile boolean sNullJobRecordLogged;

    public static AppJobServiceDispatcher get() {
        return sServiceDispatcher;
    }

    public boolean onStartJob(JobParameters params) {
        try {
            JobService jobService = getJobService(params.getJobId());
            if (jobService == null)
                return false;
            return jobService.onStartJob(params);
        } catch (Exception e) {
            e.printStackTrace();
        }
        return false;
    }

    public boolean onStopJob(JobParameters params) {
        JobService jobService = getJobService(params.getJobId());
        if (jobService == null)
            return false;
        boolean b = jobService.onStopJob(params);
        jobService.onDestroy();
        synchronized (mJobRecords) {
            mJobRecords.remove(params.getJobId());
        }
        return b;
    }

    public void onConfigurationChanged(Configuration newConfig) {
        for (JobRecord jobRecord : mJobRecords.values()) {
            if (jobRecord.mJobService != null) {
                jobRecord.mJobService.onConfigurationChanged(newConfig);
            }
        }
    }

    public void onDestroy() {
//        for (JobRecord jobRecord : mJobRecords.values()) {
//            if (jobRecord.mJobService != null) {
//                jobRecord.mJobService.onDestroy();
//            }
//        }
    }

    public void onLowMemory() {
        for (JobRecord jobRecord : mJobRecords.values()) {
            if (jobRecord.mJobService != null) {
                jobRecord.mJobService.onLowMemory();
            }
        }
    }

    public void onTrimMemory(int level) {
        for (JobRecord jobRecord : mJobRecords.values()) {
            if (jobRecord.mJobService != null) {
                jobRecord.mJobService.onTrimMemory(level);
            }
        }
    }

    JobService getJobService(int jobId) {
        synchronized (mJobRecords) {
            JobRecord jobRecord = mJobRecords.get(jobId);
            if (jobRecord != null && jobRecord.mJobService != null) {
                return jobRecord.mJobService;
            }
            try {
                JobRecord record = BlackBoxCore.getBJobManager().queryJobRecord(BActivityThread.getAppProcessName(), jobId);
                // Patch 102: queryJobRecord returns null when no job
                // was ever scheduled for (processName, jobId) in
                // this process (BJobManagerService.queryJobRecord is
                // a plain mJobRecords.get, and BJobManager returns
                // null on RemoteException too). The old code
                // dereferenced record.mServiceInfo unconditionally
                // and NPE'd (Diagnostics #21, Diary 4550: "Attempt
                // to read from field 'ServiceInfo
                // JobRecord.mServiceInfo' on a null object
                // reference", via onStartJob:32 ->
                // ProxyJobService.onStartJob:23). A missing record
                // (or a record with no ServiceInfo) means "no such
                // job" — return null, the same as the create-failure
                // path below. Both callers (onStartJob, onStopJob)
                // already null-check the result and return false,
                // so returning null cannot NPE upstream.
                if (record == null || record.mServiceInfo == null) {
                    logNullJobRecordOnce(jobId, record == null);
                    return null;
                }
                record.mJobService = BActivityThread.currentActivityThread().createJobService(record.mServiceInfo);
                if (record.mJobService == null)
                    return null;
                mJobRecords.put(jobId, record);
                return record.mJobService;
            } catch (Throwable t) {
                t.printStackTrace();
            }
            return null;
        }
    }

    // Patch 102: one Slog.w + one HookAudit line (the same pair
    // BActivityThread.createJobService uses for a failed JobService
    // create) for the first null-record guard above, then silence —
    // the guard itself stays in place for every later jobId.
    private static void logNullJobRecordOnce(int jobId, boolean recordNull) {
        if (sNullJobRecordLogged) {
            return;
        }
        sNullJobRecordLogged = true;
        String detail = recordNull
                ? "no JobRecord for jobId=" + jobId + " (never scheduled in this process)"
                : "JobRecord for jobId=" + jobId + " has null mServiceInfo";
        Slog.w(TAG, "Patch102 getJobService: " + detail + " — returning null instead of NPE");
        HookAudit.recordPine("AppJobServiceDispatcher.getJobService", "ERROR", detail);
    }
}
