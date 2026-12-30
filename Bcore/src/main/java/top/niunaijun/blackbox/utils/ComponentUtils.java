package top.niunaijun.blackbox.utils;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PermissionInfo;
import android.content.pm.ActivityInfo;
import android.content.pm.ComponentInfo;
import android.content.pm.ProviderInfo;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import top.niunaijun.blackbox.app.BActivityThread;

import static android.content.pm.ActivityInfo.LAUNCH_SINGLE_INSTANCE;

public class ComponentUtils {

    /**
     * Patch 131: install-forwarding detection. Patch 130 only
     * checked the MIME type, so an ACTION_INSTALL_PACKAGE intent
     * with a content/file Uri and no type (or a spoofed type)
     * sailed through to the real installer under the host
     * identity. Block on ANY of: install/uninstall action, APK
     * MIME type, explicit real-installer component, or an
     * APK-family file extension in the data Uri. Null-safe.
     */
    public static boolean isRequestInstall(Intent intent) {
        if (intent == null) {
            return false;
        }
        String action = intent.getAction();
        if (Intent.ACTION_INSTALL_PACKAGE.equals(action)
                || "android.intent.action.PACKAGE_INSTALL".equals(action)
                || Intent.ACTION_UNINSTALL_PACKAGE.equals(action)) {
            return true;
        }
        if ("application/vnd.android.package-archive".equals(intent.getType())) {
            return true;
        }
        ComponentName component = intent.getComponent();
        String targetPkg = intent.getPackage();
        if (targetPkg == null && component != null) {
            targetPkg = component.getPackageName();
        }
        if ("com.android.packageinstaller".equals(targetPkg)
                || "com.google.android.packageinstaller".equals(targetPkg)) {
            return true;
        }
        if (component != null) {
            String cls = component.getClassName();
            if (cls != null && (cls.endsWith(".PackageInstallerActivity")
                    || cls.endsWith(".InstallStart")
                    || cls.endsWith(".InstallAppProgress"))) {
                return true;
            }
        }
        if (intent.getData() != null) {
            String path = intent.getData().getPath();
            if (path != null) {
                String lower = path.toLowerCase(java.util.Locale.US);
                if (lower.endsWith(".apk") || lower.endsWith(".apks")
                        || lower.endsWith(".xapk") || lower.endsWith(".apkm")) {
                    return true;
                }
            }
        }
        return false;
    }

    // Patch 131: receiver-permission resolution, shared by the
    // dynamic registerReceiver hook and manifest-receiver
    // registration. Patch 130 kept ANY android.*/com.android.*
    // permission, but many of those are normal/dangerous
    // (INTERNET, ACCESS_NETWORK_STATE, BLUETOOTH_CONNECT, ...)
    // that any sender app can hold — keeping them left the
    // broadcast-injection hole open. Now the original permission
    // is kept ONLY when it is a protected (signature /
    // signatureOrSystem / internal) permission defined by the
    // system or GMS — e.g. com.google.android.c2dm.permission.SEND,
    // which GMS must be able to send with, and which no ordinary
    // app can obtain. Everything else (missing, custom, normal,
    // dangerous, unknown) is gated behind the host signature
    // permission, which only our own UID and the system can
    // satisfy. Fail closed on any lookup error.
    private static final ConcurrentHashMap<String, Boolean> sProtectedPermCache =
            new ConcurrentHashMap<>();

    public static String stubBroadcastPermission(String hostPkg) {
        return hostPkg + ".permission.STUB_BROADCAST";
    }

    public static String resolveReceiverPermission(Context context, String original, String hostPkg) {
        String stub = stubBroadcastPermission(hostPkg);
        if (original == null || original.isEmpty() || stub.equals(original)) {
            return stub;
        }
        return isProtectedSystemOrGmsPermission(context, original) ? original : stub;
    }

    static boolean isProtectedSystemOrGmsPermission(Context context, String permission) {
        // Known signature sender permissions, kept even if the
        // permission-info lookup below is unavailable in-process.
        if ("com.google.android.c2dm.permission.SEND".equals(permission)
                || "android.permission.BROADCAST_SMS".equals(permission)
                || "android.permission.BROADCAST_WAP_PUSH".equals(permission)
                || "android.permission.BROADCAST_PACKAGE_REMOVED".equals(permission)) {
            return true;
        }
        Boolean cached = sProtectedPermCache.get(permission);
        if (cached != null) {
            return cached;
        }
        boolean result = false;
        try {
            if (context != null) {
                PermissionInfo info = context.getPackageManager()
                        .getPermissionInfo(permission, 0);
                // Literal values (PROTECTION_MASK_BASE=0xf,
                // SIGNATURE=2, SIGNATURE_OR_SYSTEM=3, INTERNAL=4):
                // some of these constants are not in every SDK stub.
                int base = info.protectionLevel & 0xf;
                boolean protectedLevel = base == 2 || base == 3 || base == 4;
                String owner = info.packageName;
                boolean systemOrGmsOwner = owner != null
                        && ("android".equals(owner)
                        || owner.startsWith("com.android.")
                        || owner.startsWith("com.google.android.gms")
                        || owner.startsWith("com.google.android.gsf")
                        || owner.startsWith("com.google.android.c2dm"));
                result = protectedLevel && systemOrGmsOwner;
            }
        } catch (Throwable ignored) {
            // Unknown permission / lookup failure: gate it.
            result = false;
        }
        sProtectedPermCache.put(permission, result);
        return result;
    }

    public static boolean isSelf(Intent intent) {
        ComponentName component = intent.getComponent();
        if (component == null || BActivityThread.getAppPackageName() == null) return false;
        return component.getPackageName().equals(BActivityThread.getAppPackageName());
    }

    public static boolean isSelf(Intent[] intent) {
        for (Intent intent1 : intent) {
            if (!isSelf(intent1)) {
                return false;
            }
        }
        return true;
    }

    public static String getTaskAffinity(ActivityInfo info) {
        if (info.launchMode == LAUNCH_SINGLE_INSTANCE) {
            return "-SingleInstance-" + info.packageName + "/" + info.name;
        } else if (info.taskAffinity == null && info.applicationInfo.taskAffinity == null) {
            return info.packageName;
        } else if (info.taskAffinity != null) {
            return info.taskAffinity;
        }
        return info.applicationInfo.taskAffinity;
    }

    public static String getFirstAuthority(ProviderInfo info) {
        if (info == null) {
            return null;
        }
        String[] authorities = info.authority.split(";");
        return authorities.length == 0 ? info.authority : authorities[0];
    }

    public static boolean intentFilterEquals(Intent a, Intent b) {
        if (a != null && b != null) {
            if (!Objects.equals(a.getAction(), b.getAction())) {
                return false;
            }
            if (!Objects.equals(a.getData(), b.getData())) {
                return false;
            }
            if (!Objects.equals(a.getType(), b.getType())) {
                return false;
            }
            Object pkgA = a.getPackage();
            if (pkgA == null && a.getComponent() != null) {
                pkgA = a.getComponent().getPackageName();
            }
            String pkgB = b.getPackage();
            if (pkgB == null && b.getComponent() != null) {
                pkgB = b.getComponent().getPackageName();
            }
            if (!Objects.equals(pkgA, pkgB)) {
                return false;
            }
            if (!Objects.equals(a.getComponent(), b.getComponent())) {
                return false;
            }
            if (!Objects.equals(a.getCategories(), b.getCategories())) {
                return false;
            }
        }
        return true;
    }

    public static String getProcessName(ComponentInfo componentInfo) {
        String processName = componentInfo.processName;
        if (processName == null) {
            processName = componentInfo.packageName;
            componentInfo.processName = processName;
        }
        return processName;
    }

    public static boolean isSameComponent(ComponentInfo first, ComponentInfo second) {

        if (first != null && second != null) {
            String pkg1 = first.packageName + "";
            String pkg2 = second.packageName + "";
            String name1 = first.name + "";
            String name2 = second.name + "";
            return pkg1.equals(pkg2) && name1.equals(name2);
        }
        return false;
    }

    public static ComponentName toComponentName(ComponentInfo componentInfo) {
        return new ComponentName(componentInfo.packageName, componentInfo.name);
    }
}
