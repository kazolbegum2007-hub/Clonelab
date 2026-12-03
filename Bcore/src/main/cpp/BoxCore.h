//
// Created by Milk on 4/9/21.
//

#ifndef VIRTUALM_VMCORE_H
#define VIRTUALM_VMCORE_H

#include <jni.h>
#include <string>

#define VMCORE_CLASS "top/niunaijun/blackbox/core/NativeCore"

class BoxCore {
public:
    static JavaVM *getJavaVM();
    static int getApiLevel();
    static int getCallingUid(JNIEnv *env, int orig);
    static jstring redirectPathString(JNIEnv *env, jstring path);
    static jobject redirectPathFile(JNIEnv *env, jobject path);
    static jlongArray loadEmptyDex(JNIEnv *env);
    // NativePropertyHook's value lookup: calls back into Java
    // (NativeCore.getFakeSystemProperty -> BActivityThread.fakeSystemProperty),
    // the same source as the Pine SystemProperties hook. True + *out set
    // when Java has a fake value for this key; false means pass through to
    // the real value (no fake, or any JNI failure — fail-open).
    static bool fakeSystemProperty(const char *key, std::string *out);
};


#endif //VIRTUALM_VMCORE_H
