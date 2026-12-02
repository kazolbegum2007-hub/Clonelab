package top.niunaijun.blackbox.fake.hook;

import android.text.TextUtils;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.utils.MethodParameterUtils;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Created by Milk on 3/30/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public abstract class ClassInvocationStub implements InvocationHandler, IInjectHook {
    public static final String TAG = ClassInvocationStub.class.getSimpleName();

    private final Map<String, MethodHook> mMethodHookMap = new HashMap<>();
    private Object mBase;
    private Object mProxyInvocation;
    private boolean onlyProxy;

    protected abstract Object getWho();

    protected abstract void inject(Object baseInvocation, Object proxyInvocation);

    protected void onBindMethod() {

    }

    protected Object getProxyInvocation() {
        return mProxyInvocation;
    }

    protected Object getBase() {
        return mBase;
    }

    protected void onlyProxy(boolean o) {
        onlyProxy = o;
    }

    @Override
    public void injectHook() {
        mBase = getWho();
        if (mBase == null) {
            // Patch 21 (Audit 7 S4-D6): a null getWho() used to kill
            // the whole proxy silently (NPE on the next line, with
            // nothing in the log). Log loudly; behaviour is unchanged
            // (the NPE still follows) — this line only makes the
            // failure visible in Diagnostics.
            Slog.e(TAG, "getWho() returned null for " + getClass().getSimpleName()
                    + ", proxy will fail to inject");
        }
        mProxyInvocation = Proxy.newProxyInstance(mBase.getClass().getClassLoader(), MethodParameterUtils.getAllInterface(mBase.getClass()), this);
        if (!onlyProxy) {
            inject(mBase, mProxyInvocation);
        }

        onBindMethod();
        Class<?>[] declaredClasses = this.getClass().getDeclaredClasses();
        for (Class<?> declaredClass : declaredClasses) {
            initAnnotation(declaredClass);
        }
        ScanClass scanClass = this.getClass().getAnnotation(ScanClass.class);
        if (scanClass != null) {
            for (Class<?> aClass : scanClass.value()) {
                for (Class<?> declaredClass : aClass.getDeclaredClasses()) {
                    initAnnotation(declaredClass);
                }
            }
        }
    }

    protected void initAnnotation(Class<?> clazz) {
        ProxyMethod proxyMethod = clazz.getAnnotation(ProxyMethod.class);
        if (proxyMethod != null) {
            final String name = proxyMethod.value();
            if (!TextUtils.isEmpty(name)) {
                try {
                    addMethodHook(name, (MethodHook) clazz.newInstance());
                } catch (Throwable t) {
                    t.printStackTrace();
                }
            }
        }
        ProxyMethods proxyMethods = clazz.getAnnotation(ProxyMethods.class);
        if (proxyMethods != null) {
            String[] value = proxyMethods.value();
            for (String name : value) {
                try {
                    addMethodHook(name, (MethodHook) clazz.newInstance());
                } catch (Throwable t) {
                    t.printStackTrace();
                }
            }
        }
    }

    protected void addMethodHook(MethodHook methodHook) {
        mMethodHookMap.put(methodHook.getMethodName(), methodHook);
    }

    protected void addMethodHook(String name, MethodHook methodHook) {
        mMethodHookMap.put(name, methodHook);
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        MethodHook methodHook = mMethodHookMap.get(method.getName());
        boolean matched = (methodHook != null);
        Object result = null;
        Throwable error = null;
        try {
            if (methodHook == null || !methodHook.isEnable()) {
                try {
                    result = method.invoke(mBase, args);
                    return result;
                } catch (Throwable e) {
                    // Patch 21 (Audit 7 S4-D9): e.getCause() can be
                    // null, and throwing it then NPEs, masking the
                    // real error. Throw the original exception when
                    // there is no cause.
                    throw (e.getCause() != null ? e.getCause() : e);
                }
            }

            try {
                result = methodHook.beforeHook(mBase, method, args);
                if (result != null) {
                    return result;
                }
                result = methodHook.hook(mBase, method, args);
                result = methodHook.afterHook(result);
                return result;
            } catch (Throwable hookError) {
                // Patch 21 (Audit 7 S4-D9): a failing hook used to
                // escape to the app uncaught and crash it. Log loudly
                // and fall back to the real call instead, so the app
                // keeps running (with the real value, which the hook
                // audit below will classify as a REAL return).
                Slog.e(TAG, "Hook failed for " + method.getName()
                        + ", falling back to real call", hookError);
                try {
                    result = method.invoke(mBase, args);
                    return result;
                } catch (Throwable e) {
                    throw (e.getCause() != null ? e.getCause() : e);
                }
            }
        } catch (Throwable t) {
            error = t;
            throw t;
        } finally {
            try {
                if (HookAudit.isWatched(method.getName())) {
                    HookAudit.record(this.getClass().getSimpleName(), method.getName(), matched, result, error);
                }
            } catch (Throwable ignored) {
            }
        }
    }
}
