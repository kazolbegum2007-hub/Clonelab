package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.os.LocaleList;

import java.util.Locale;

import top.niunaijun.blackbox.app.VirtualUserSettings;
import android.os.LocaleList;

import java.lang.reflect.Method;

import black.android.app.BRILocaleManagerStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;

/**
 * LocaleManager 的 setApplicationLocales 需要 CHANGE_CONFIGURATION 系统权限，
 * 虚拟包名会被真实 LocaleManagerService 拒绝（SecurityException），并把调用方
 * （如哔哩哔哩 Localization 类初始化）拖入 ExceptionInInitializerError →
 * NoClassDefFoundError 连锁崩溃。
 * 容器暂不支持 per-app 语言设置，这里吞掉该调用保证应用不崩溃。
 *
 * getApplicationLocales 同样会崩溃：真实 LocaleManagerService 要求
 * READ_APP_SPECIFIC_LOCALES 权限，虚拟 UID 没有这个权限，所以转发后
 * SecurityException 抛出，调用方（Compose 登录页等）直接 FATAL EXCEPTION
 * 退出。克隆里本来就没有 per-app 语言设置，所以这里转发不做，直接返回
 * 空 LocaleList（即“未设置”，系统默认语言生效）——应用不再崩溃，
 * 但 per-clone 语言设置仍然不支持。
 */
public class ILocaleManagerProxy extends BinderInvocationStub {
    public static final String TAG = "ILocaleManagerProxy";

    public ILocaleManagerProxy() {
        super(BRServiceManager.get().getService("locale"));
    }

    @Override
    protected Object getWho() {
        return BRILocaleManagerStub.get().asInterface(BRServiceManager.get().getService("locale"));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService("locale");
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @ProxyMethod("setApplicationLocales")
    public static class SetApplicationLocales extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // 忽略语言设置请求，避免 SecurityException 引发调用方初始化失败
            return null;
        }
    }

    @ProxyMethod("getApplicationLocales")
    public static class GetApplicationLocales extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // 真实服务会以 READ_APP_SPECIFIC_LOCALES 缺失为由 SecurityException
            // 抛出，所以这里不转发。用户在该虚拟用户里选了语言时，返回该语言
            // （即“已设置 per-app 语言”）；没选时返回空列表（系统默认生效）。
            String tag = VirtualUserSettings.getLocaleTag();
            if (tag == null || tag.isEmpty()) {
                return new LocaleList();
            }
            return new LocaleList(Locale.forLanguageTag(tag));
        }
    }

    // Patch 21 (Audit 7 S4-D8): getSystemLocales used to pass through
    // to the real service, returning the host's real system locales.
    // Answer with the profile locale list instead — or an empty list
    // (system default) when the profile sets no locale.
    @ProxyMethod("getSystemLocales")
    public static class GetSystemLocales extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            String tag = VirtualUserSettings.getLocaleTag();
            if (tag == null || tag.isEmpty()) {
                return new LocaleList();
            }
            return new LocaleList(Locale.forLanguageTag(tag));
        }
    }

    @ProxyMethod("setSystemLocales")
    public static class SetSystemLocales extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Swallowed by design (same as setApplicationLocales): a
            // clone must not change the host's system locales, and
            // forwarding would throw SecurityException.
            return null;
        }
    }

    @ProxyMethod("setOverrideLocaleConfig")
    public static class SetOverrideLocaleConfig extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Swallowed by design, same reason as setSystemLocales.
            return null;
        }
    }
}
