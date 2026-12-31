package top.niunaijun.blackbox.fake.service;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.os.IBinder;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import black.android.app.job.BRJobInfo;
import black.android.app.job.BRIJobSchedulerStub;
import black.android.content.pm.BRParceledListSlice;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.entity.AppConfig;
import top.niunaijun.blackbox.entity.JobRecord;
import top.niunaijun.blackbox.proxy.ProxyManifest;
import top.niunaijun.blackbox.utils.compat.ParceledListSliceCompat;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.compat.BuildCompat;

/**
 * Created by Milk on 4/2/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class IJobServiceProxy extends BinderInvocationStub {
    public static final String TAG = "JobServiceStub";

    public IJobServiceProxy() {
        super(BRServiceManager.get().getService(Context.JOB_SCHEDULER_SERVICE));
    }

    @Override
    protected Object getWho() {
        IBinder jobScheduler = BRServiceManager.get().getService("jobscheduler");
        return BRIJobSchedulerStub.get().asInterface(jobScheduler);
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.JOB_SCHEDULER_SERVICE);
    }

    // API 34 (Android 14) added a `namespace: String` first arg to
    // schedule/enqueue/cancel on IJobScheduler, so the JobInfo / job id
    // moved from args[0] to args[1]; cancelAll became
    // cancelAllInNamespace. The repo's android-mirror IJobScheduler
    // carries no method signatures (only Stub.asInterface), so the
    // indices below follow the AOSP API 34 change and the pre-34 layout.
    // BuildCompat.isUpsideDownCake() uses the literal 34 because this
    // module compiles against SDK 28, where
    // VERSION_CODES.UPSIDE_DOWN_CAKE does not exist.
    private static int jobArgIndex() {
        return BuildCompat.isUpsideDownCake() ? 1 : 0;
    }

    // Patch 21 (Audit 7 S4-D2): getAppConfig() can be null (e.g. a
    // job call before the app config is bound), and dereferencing
    // .processName on it NPEs. The black job service tolerates a
    // null process name (cancel returns the job id, cancelAll
    // no-ops on an empty name), so pass null through instead of
    // crashing the calling app.
    private static String getProcessName() {
        AppConfig appConfig = BActivityThread.getAppConfig();
        return appConfig != null ? appConfig.processName : null;
    }

    @ProxyMethod("schedule")
    public static class Schedule extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            int index = jobArgIndex();
            if (args == null || args.length <= index || args[index] == null) {
                return JobScheduler.RESULT_FAILURE;
            }
            JobInfo jobInfo = (JobInfo) args[index];
            JobInfo proxyJobInfo = BlackBoxCore.getBJobManager()
                    .schedule(jobInfo);
            if (proxyJobInfo == null) {
                // The black service could not schedule the job (or the
                // JobInfo was null). Passing null to the real scheduler
                // would crash the app, so report failure instead — the
                // app just sees "job not scheduled" and carries on.
                return JobScheduler.RESULT_FAILURE;
            }
            args[index] = proxyJobInfo;
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("cancel")
    public static class Cancel extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // A null job id used to NPE here when (Integer) args[0] was
            // unboxed into the primitive int (seen in the wild as a
            // Firebase worker-thread NPE at $Proxy95.cancel — caught by
            // the app, so non-fatal, but the same family as the Patch 10
            // query crash). A cancel that carries no job id cancels
            // nothing. On API >= 34 the job id is args[1] (args[0] is
            // the namespace String), so casting args[0] would throw
            // ClassCastException on every cancel on Android 14+.
            int index = jobArgIndex();
            if (args == null || args.length <= index || args[index] == null) {
                return null;
            }
            args[index] = BlackBoxCore.getBJobManager()
                    .cancel(getProcessName(), (Integer) args[index]);
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("cancelAll")
    public static class CancelAll extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            BlackBoxCore.getBJobManager().cancelAll(getProcessName());
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("cancelAllInNamespace")
    public static class CancelAllInNamespace extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // API 34 renamed cancelAll to cancelAllInNamespace(namespace)
            // and it returns void, so this hook returns null. The
            // namespace in args[0] is passed through untouched; the
            // cancelAll hook above only fires on API <= 33, this one
            // only on API >= 34.
            BlackBoxCore.getBJobManager().cancelAll(getProcessName());
            method.invoke(who, args);
            return null;
        }
    }


    @ProxyMethod("enqueue")
    public static class Enqueue extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            int index = jobArgIndex();
            if (args == null || args.length <= index || args[index] == null) {
                return JobScheduler.RESULT_FAILURE;
            }
            JobInfo jobInfo = (JobInfo) args[index];
            JobInfo proxyJobInfo = BlackBoxCore.getBJobManager()
                    .schedule(jobInfo);
            if (proxyJobInfo == null) {
                // Same as Schedule above: a null proxy job must not reach
                // the real scheduler (it would crash the app). WhatsApp
                // Business hit this during its startup init.
                return JobScheduler.RESULT_FAILURE;
            }
            args[index] = proxyJobInfo;
            return method.invoke(who, args);
        }
    }

    // Patch 166: getAllPendingJobs/getPendingJob hit the
    // unknown-getter fail-closed, so a clone always saw zero
    // pending jobs even for jobs it scheduled itself. The real
    // scheduler keys jobs by the host uid and returns every
    // clone's and the host's jobs with the proxy service
    // component, so delegate-then-filter: keep only jobs whose
    // service is this clone slot's proxy job service, and
    // restore the guest's original service component from the
    // job record before returning. A job with no record is
    // not this clone's and is dropped, never leaked.
    private static JobInfo restoreOwnJob(JobInfo job) {
        if (job == null || job.getService() == null) {
            return null;
        }
        AppConfig config = BActivityThread.getAppConfig();
        if (config == null) {
            return null;
        }
        ComponentName service = job.getService();
        if (!BlackBoxCore.getHostPkg().equals(service.getPackageName())
                || !ProxyManifest.getProxyJobService(config.bpid)
                        .equals(service.getClassName())) {
            return null;
        }
        JobRecord record = BlackBoxCore.getBJobManager()
                .queryJobRecord(getProcessName(), job.getId());
        if (record == null || record.mServiceInfo == null) {
            return null;
        }
        BRJobInfo.get(job)._set_service(new ComponentName(
                record.mServiceInfo.packageName,
                record.mServiceInfo.name));
        return job;
    }

    @ProxyMethod("getAllPendingJobs")
    public static class GetAllPendingJobs extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Object result = method.invoke(who, args);
            List<JobInfo> own = new ArrayList<>();
            if (result != null
                    && ParceledListSliceCompat.isParceledListSlice(result)) {
                List<?> jobs = BRParceledListSlice.get(result).getList();
                if (jobs != null) {
                    for (Object item : jobs) {
                        if (item instanceof JobInfo) {
                            JobInfo restored =
                                    restoreOwnJob((JobInfo) item);
                            if (restored != null) {
                                own.add(restored);
                            }
                        }
                    }
                }
            }
            return ParceledListSliceCompat.create(own);
        }
    }

    // Patch 172: API 34 namespace variant of getAllPendingJobs,
    // same delegate-filter-restore as above.
    @ProxyMethod("getAllPendingJobsInNamespace")
    public static class GetAllPendingJobsInNamespace extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Object result = method.invoke(who, args);
            List<JobInfo> own = new ArrayList<>();
            if (result != null
                    && ParceledListSliceCompat.isParceledListSlice(result)) {
                List<?> jobs = BRParceledListSlice.get(result).getList();
                if (jobs != null) {
                    for (Object item : jobs) {
                        if (item instanceof JobInfo) {
                            JobInfo restored =
                                    restoreOwnJob((JobInfo) item);
                            if (restored != null) {
                                own.add(restored);
                            }
                        }
                    }
                }
            }
            return ParceledListSliceCompat.create(own);
        }
    }

    @ProxyMethod("getPendingJob")
    public static class GetPendingJob extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Object result = method.invoke(who, args);
            if (result instanceof JobInfo) {
                return restoreOwnJob((JobInfo) result);
            }
            return null;
        }
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }
}
