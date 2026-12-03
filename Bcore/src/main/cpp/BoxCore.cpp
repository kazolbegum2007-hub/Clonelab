//
// Created by Milk on 4/9/21.
//

#include "BoxCore.h"
#include "Log.h"
#include "IO.h"
#include <jni.h>
#include <JniHook/JniHook.h>
#include <Hook/VMClassLoaderHook.h>
#include <Hook/UnixFileSystemHook.h>
#include <Hook/NativeIOHook.h>
#include <Hook/NativePropertyHook.h>
#include <Hook/UnityCompatPatch.h>
#include <Hook/LibXposedNative.h>
#include <Hook/BinderHook.h>
#include <Hook/RuntimeHook.h>
#include "Utils/HexDump.h"

struct {
    JavaVM *vm;
    jclass NativeCoreClass;
    jmethodID getCallingUidId;
    jmethodID redirectPathString;
    jmethodID redirectPathFile;
    jmethodID loadEmptyDex;
    jmethodID loadEmptyDexL;
    jmethodID getFakeSystemPropertyId;
    int api_level;
} VMEnv;


JNIEnv *getEnv() {
    JNIEnv *env;
    VMEnv.vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6);
    return env;
}

JNIEnv *ensureEnvCreated() {
    JNIEnv *env = getEnv();
    if (env == NULL) {
        VMEnv.vm->AttachCurrentThread(&env, NULL);
    }
    return env;
}

int BoxCore::getCallingUid(JNIEnv *env, int orig) {
    env = ensureEnvCreated();
    return env->CallStaticIntMethod(VMEnv.NativeCoreClass, VMEnv.getCallingUidId, orig);
}

jstring BoxCore::redirectPathString(JNIEnv *env, jstring path) {
    env = ensureEnvCreated();
    return (jstring) env->CallStaticObjectMethod(VMEnv.NativeCoreClass, VMEnv.redirectPathString, path);
}

jobject BoxCore::redirectPathFile(JNIEnv *env, jobject path) {
    env = ensureEnvCreated();
    return env->CallStaticObjectMethod(VMEnv.NativeCoreClass, VMEnv.redirectPathFile, path);
}

jlongArray BoxCore::loadEmptyDex(JNIEnv *env) {
    env = ensureEnvCreated();
    return (jlongArray) env->CallStaticObjectMethod(VMEnv.NativeCoreClass, VMEnv.loadEmptyDex);
}

// Patch 26: NativePropertyHook's value lookup. Same pattern as
// redirectPathString above — native calls back into a Java static method.
// Fail-open by contract: any failure (no method id, no env, JNI exception,
// null result) returns false and the hook passes through the real value.
bool BoxCore::fakeSystemProperty(const char *key, std::string *out) {
    if (key == nullptr || out == nullptr) {
        return false;
    }
    if (VMEnv.getFakeSystemPropertyId == nullptr) {
        return false;
    }
    JNIEnv *env = ensureEnvCreated();
    if (env == nullptr) {
        return false;
    }
    jstring jkey = env->NewStringUTF(key);
    if (jkey == nullptr) {
        env->ExceptionClear();
        return false;
    }
    jstring result = (jstring) env->CallStaticObjectMethod(
            VMEnv.NativeCoreClass, VMEnv.getFakeSystemPropertyId, jkey);
    env->DeleteLocalRef(jkey);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return false;
    }
    if (result == nullptr) {
        return false;
    }
    const char *chars = env->GetStringUTFChars(result, nullptr);
    if (chars == nullptr) {
        env->ExceptionClear();
        env->DeleteLocalRef(result);
        return false;
    }
    *out = chars;
    env->ReleaseStringUTFChars(result, chars);
    env->DeleteLocalRef(result);
    return true;
}

int BoxCore::getApiLevel() {
    return VMEnv.api_level;
}

JavaVM *BoxCore::getJavaVM() {
    return VMEnv.vm;
}

void nativeHook(JNIEnv *env) {
    BaseHook::init(env);
    UnixFileSystemHook::init(env);
    VMClassLoaderHook::init(env);
//    RuntimeHook::init(env);
    BinderHook::init(env);
}

void hideXposed(JNIEnv *env, jclass clazz) {
    ALOGD("set hideXposed");
    VMClassLoaderHook::hideXposed();
}

void init(JNIEnv *env, jobject clazz, jint api_level) {
    ALOGD("NativeCore init.");
    VMEnv.api_level = api_level;
    VMEnv.NativeCoreClass = (jclass) env->NewGlobalRef(env->FindClass(VMCORE_CLASS));
    VMEnv.getCallingUidId = env->GetStaticMethodID(VMEnv.NativeCoreClass, "getCallingUid", "(I)I");
    VMEnv.redirectPathString = env->GetStaticMethodID(VMEnv.NativeCoreClass, "redirectPath",
                                                      "(Ljava/lang/String;)Ljava/lang/String;");
    VMEnv.redirectPathFile = env->GetStaticMethodID(VMEnv.NativeCoreClass, "redirectPath",
                                                    "(Ljava/io/File;)Ljava/io/File;");
    VMEnv.loadEmptyDex = env->GetStaticMethodID(VMEnv.NativeCoreClass, "loadEmptyDex",
                                                "()[J");
    // Patch 26: may be absent on an older build — a null id only disables
    // the native property fakes (fail-open), so clear any exception here
    // instead of letting it poison later JNI calls in init().
    VMEnv.getFakeSystemPropertyId = env->GetStaticMethodID(VMEnv.NativeCoreClass,
                                                           "getFakeSystemProperty",
                                                           "(Ljava/lang/String;)Ljava/lang/String;");
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        VMEnv.getFakeSystemPropertyId = nullptr;
    }

    JniHook::InitJniHook(env, api_level);
}

void addIORule(JNIEnv *env, jclass clazz, jstring target_path,
               jstring relocate_path) {
    IO::addRule(env->GetStringUTFChars(target_path, JNI_FALSE),
                env->GetStringUTFChars(relocate_path, JNI_FALSE));
}

// 部分应用的反作弊会扫描 GOT/PLT 里被改写的 libc 导入项，
// 按应用禁用后跳过 NativeIOHook（Java 层重定向与 JniHook 不受影响）
static bool g_libc_hook_enabled = true;

void enableLibcHook(JNIEnv *env, jclass clazz, jboolean enabled) {
    g_libc_hook_enabled = enabled;
    ALOGD("libc got hook enabled: %d", enabled ? 1 : 0);
}

void enableIO(JNIEnv *env, jclass clazz) {
    IO::init(env);
    nativeHook(env);
    if (g_libc_hook_enabled) {
        NativeIOHook::install();
        // Patch 26: shadowhook_init + bytehook_init + the four
        // __system_property_* hooks. Same per-app opt-out as the GOT hook
        // above (bytehook also rewrites GOT entries, so an app that scans
        // GOT tables would see it too). Runs only in :pN processes:
        // enableIO is reached only from IOCore.enableRedirect, called
        // only from BActivityThread.handleBindApplication.
        NativePropertyHook::install();
    }
}

void rescanIOHook(JNIEnv *env, jclass clazz) {
    if (g_libc_hook_enabled) {
        NativeIOHook::install();
    }
}

// 对容器内解压的 libunity.so 打安装位置校验补丁（纯文件改写，与 hook 开关无关）
jboolean patchUnityCompat(JNIEnv *env, jclass clazz, jstring lib_dir) {
    if (lib_dir == nullptr) return JNI_FALSE;
    const char *dir = env->GetStringUTFChars(lib_dir, JNI_FALSE);
    if (dir == nullptr) return JNI_FALSE;
    bool changed = UnityCompatPatch::patchLibDir(dir);
    env->ReleaseStringUTFChars(lib_dir, dir);
    return changed ? JNI_TRUE : JNI_FALSE;
}

// Patch 34: JNI fallback for BuildFields — writes one android.os.Build
// static field with SetStaticObjectField / SetStaticIntField, which
// bypass the Java final-field check ART applies to Field.set. Called
// from Java only for a field whose reflection write already failed.
// Fail-open by contract: any failure (class/field not found, JNI
// exception, null argument) returns JNI_FALSE and the Java side
// records REAL for the field. One shared helper does the lookup;
// the two entry points differ only in the field signature + setter.
static jboolean setBuildFieldImpl(JNIEnv *env, const char *name,
                                  jstring strValue, jint intValue,
                                  bool isInt) {
    if (name == nullptr) return JNI_FALSE;
    if (!isInt && strValue == nullptr) return JNI_FALSE;
    jclass build = env->FindClass("android/os/Build");
    if (build == nullptr) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        return JNI_FALSE;
    }
    jfieldID fid = nullptr;
    if (isInt) {
        fid = env->GetStaticFieldID(build, name, "I");
    } else {
        fid = env->GetStaticFieldID(build, name, "Ljava/lang/String;");
    }
    if (fid == nullptr) {
        // No such field on this Android version (e.g. SOC_MODEL
        // below Android 12) — not an error, just unwritable here.
        if (env->ExceptionCheck()) env->ExceptionClear();
        env->DeleteLocalRef(build);
        return JNI_FALSE;
    }
    if (isInt) {
        env->SetStaticIntField(build, fid, intValue);
    } else {
        env->SetStaticObjectField(build, fid, strValue);
    }
    env->DeleteLocalRef(build);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

jboolean setBuildField(JNIEnv *env, jclass clazz, jstring field, jstring value) {
    if (field == nullptr || value == nullptr) return JNI_FALSE;
    const char *name = env->GetStringUTFChars(field, nullptr);
    if (name == nullptr) return JNI_FALSE;
    jboolean ok = setBuildFieldImpl(env, name, value, 0, false);
    env->ReleaseStringUTFChars(field, name);
    return ok;
}

jboolean setBuildIntField(JNIEnv *env, jclass clazz, jstring field, jint value) {
    if (field == nullptr) return JNI_FALSE;
    const char *name = env->GetStringUTFChars(field, nullptr);
    if (name == nullptr) return JNI_FALSE;
    jboolean ok = setBuildFieldImpl(env, name, nullptr, value, true);
    env->ReleaseStringUTFChars(field, name);
    return ok;
}

// 登记 libxposed 102 模块 native_init.list 的 so 名单；模块 Java 入口里
// System.loadLibrary 这些 so 时，dlopen 包装按名单拦截并调用其 native_init
void addXposedNativeLibs(JNIEnv *env, jclass clazz, jobjectArray libs) {
    if (libs == nullptr) return;
    jsize count = env->GetArrayLength(libs);
    for (jsize i = 0; i < count; ++i) {
        jstring s = (jstring) env->GetObjectArrayElement(libs, i);
        if (s == nullptr) continue;
        const char *name = env->GetStringUTFChars(s, nullptr);
        if (name != nullptr) {
            LibXposedNative::addPendingLib(name);
            env->ReleaseStringUTFChars(s, name);
        }
        env->DeleteLocalRef(s);
    }
}

static JNINativeMethod gMethods[] = {
        {"hideXposed", "()V",                                     (void *) hideXposed},
        {"addIORule",  "(Ljava/lang/String;Ljava/lang/String;)V", (void *) addIORule},
        {"enableLibcHook", "(Z)V",                                (void *) enableLibcHook},
        {"enableIO",   "()V",                                     (void *) enableIO},
        {"rescanIOHook", "()V",                                   (void *) rescanIOHook},
        {"patchUnityCompat", "(Ljava/lang/String;)Z",             (void *) patchUnityCompat},
        {"addXposedNativeLibs", "([Ljava/lang/String;)V",         (void *) addXposedNativeLibs},
        {"setBuildField", "(Ljava/lang/String;Ljava/lang/String;)Z", (void *) setBuildField},
        {"setBuildIntField", "(Ljava/lang/String;I)Z",            (void *) setBuildIntField},
        {"init",       "(I)V",                                    (void *) init},
};

int registerNativeMethods(JNIEnv *env, const char *className,
                          JNINativeMethod *gMethods, int numMethods) {
    jclass clazz;
    clazz = env->FindClass(className);
    if (clazz == nullptr) {
        return JNI_FALSE;
    }
    if (env->RegisterNatives(clazz, gMethods, numMethods) < 0) {
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

int registerNatives(JNIEnv *env) {
    if (!registerNativeMethods(env, VMCORE_CLASS, gMethods,
                               sizeof(gMethods) / sizeof(gMethods[0])))
        return JNI_FALSE;
    return JNI_TRUE;
}

void registerMethod(JNIEnv *jenv) {
    registerNatives(jenv);
}

JNIEXPORT jint JNI_OnLoad(JavaVM *vm, void *reserved) {
    JNIEnv *env;
    VMEnv.vm = vm;
    if (vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) != JNI_OK) {
        return JNI_EVERSION;
    }
    registerMethod(env);
    return JNI_VERSION_1_6;
}