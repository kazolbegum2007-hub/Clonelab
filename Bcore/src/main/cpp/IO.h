//
// Created by Milk on 4/10/21.
//

#ifndef VIRTUALM_IO_H
#define VIRTUALM_IO_H

#include <jni.h>

#include <list>
#include <string>
#include <iostream>
#include "BoxCore.h"

using namespace std;

class IO {
public:
    static void init(JNIEnv *env);

    // Patch 79: these MUST be std::string, not const char*.
    // P78's addIORule released the GetStringUTFChars buffers right
    // after IO::addRule, on the (false) claim that addRule copies
    // the strings — but the fields were raw pointers, so addRule
    // only stored the pointers and the release freed the memory
    // the rules pointed at (use-after-free). redirectPath's strstr
    // then never matched and the whole native redirect died
    // (Diagnostics #31: fstatat64 ENOENT on fake paths, mkdirat
    // EACCES, PathAccessException at GetStorage._init:49).
    // With std::string the assignment in addRule COPIES the text,
    // so releasing the JNI buffers afterwards is safe, and the
    // rule strings outlive the rules for the process lifetime.
    struct RelocateInfo {
        std::string targetPath;
        std::string relocatePath;
    };

    static void addRule(const char *targetPath, const char *relocatePath);

    // Patch136 gap3: publish this guest process's blackbox
    // scope (see IOCore gap3). Strings are copied.
    // Fail-closed: returns true only when the scope is
    // actually set (virtualRoot, ownPackage and blockedSink
    // all non-empty). On false every scope field is cleared
    // first, so a reused slot process can never keep the
    // previous guest's scope; the Java caller then fails
    // the critical enableRedirect key and the launch gate
    // blocks the clone.
    static bool setScope(const char *virtualRoot,
                         const char *externalRoot, int userId,
                         const char *ownPackage,
                         const char *const *extraPackages,
                         int extraCount, const char *blockedSink,
                         int appPid, int hostUserId,
                         const char *hostPackage);

    // Patch136 gap3: malloc'd copy of the blocked sink, or
    // nullptr before scope is published. NativeIOHook uses
    // it when a dirfd-relative escape cannot be resolved.
    static char *blockedSinkPath();

    // Patch 165: true when path is exactly the blocked sink.
    // Creating/mutating wrappers refuse with ENOENT instead of
    // materialising the sink (which would make every blocked
    // path report exists()==true afterwards).
    static bool isBlockedSink(const char *path);

    static jstring redirectPath(JNIEnv *env, jstring path);

    static jobject redirectPath(JNIEnv *env, jobject path);

    static const char *redirectPath(const char *__path);
};


#endif //VIRTUALM_IO_H
