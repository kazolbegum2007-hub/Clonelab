package top.niunaijun.blackbox.fake.service;


import java.lang.reflect.Array;
import java.lang.reflect.Method;

import black.android.hardware.location.BRIContextHubServiceStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.service.base.ValueMethodProxy;
import top.niunaijun.blackbox.utils.compat.BuildCompat;

/**
 * Created by BlackBox on 2022/3/2.
 */
public class IContextHubServiceProxy extends BinderInvocationStub {

    public IContextHubServiceProxy() {
        super(BRServiceManager.get().getService(getServiceName()));
    }

    private static String getServiceName() {
        return BuildCompat.isOreo() ? "contexthub" : "contexthub_service";
    }

    @Override
    protected Object getWho() {
        return BRIContextHubServiceStub.get().asInterface(BRServiceManager.get().getService(getServiceName()));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(getServiceName());
    }

    @Override
    protected void onBindMethod() {
        super.onBindMethod();
        addMethodHook(new ValueMethodProxy("registerCallback", 0));
        // AuditFix CRS-11: array contract; empty array of the
        // declared component type, never null.
        addMethodHook(new MethodHook() {
            @Override
            protected String getMethodName() {
                return "getContextHubInfo";
            }

            @Override
            protected Object hook(Object who, Method method, Object[] args) {
                Class<?> type = method.getReturnType();
                return type.isArray()
                        ? Array.newInstance(type.getComponentType(), 0)
                        : null;
            }
        });
        addMethodHook(new ValueMethodProxy("getContextHubHandles",new int[]{}));
        // Re-audit: getContextHubs() List was unhooked (real
        // hub info on Android 16); empty list, fail-closed.
        addMethodHook(new ValueMethodProxy("getContextHubs",
                java.util.Collections.emptyList()));
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }
}
