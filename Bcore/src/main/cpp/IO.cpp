//
// Created by Milk on 4/10/21.
//

#include "IO.h"
#include "Log.h"

#include <mutex>

jmethodID getAbsolutePathMethodId;

list<IO::RelocateInfo> relocate_rule;

// Patch 78: relocate_rule is read on EVERY wrapped native call
// (redirectPath, via tryRedirect) and written from Java setup
// (addRule, via NativeCore.addIORule — IOCore.addRedirect runs
// while clones are starting, on a different thread from the app
// threads already calling redirectPath). A std::list push_back
// racing an iteration is a real data race (iterator invalidation /
// torn RelocateInfo copy). One dedicated mutex guards both sides.
// Deadlock check: neither side holds any other lock while taking
// it — redirectPath does only strstr/replace/malloc, addRule only
// std::string copies + push_back, and the mkdirat path (which takes
// no lock today) still takes no lock except this one, taken and
// released inside redirectPath with no nested call back into it.
static std::mutex g_relocateMutex;

char *replace(const char *str, const char *src, const char *dst) {
    const char *pos = str;
    int count = 0;
    while ((pos = strstr(pos, src))) {
        count++;
        pos += strlen(src);
    }

    size_t result_len = strlen(str) + (strlen(dst) - strlen(src)) * count + 1;
    char *result = (char *) malloc(result_len);
    // Patch 54: the old code read strlen() of the fresh malloc
    // (uninitialised memory) as the memset length — undefined
    // behaviour that could zero past the allocation when the
    // reused chunk held a longer string. Zero the whole
    // allocation, which is the length this function owns.
    memset(result, 0, result_len);

    const char *left = str;
    const char *right = nullptr;

    while ((right = strstr(left, src))) {
        strncat(result, left, right - left);
        strcat(result, dst);
        right += strlen(src);
        left = right;
    }
    strcat(result, left);
    return result;
}

const char *IO::redirectPath(const char *__path) {
    // Patch 78: locked (see g_relocateMutex) — addRule may push
    // while an app thread iterates.
    std::lock_guard<std::mutex> lock(g_relocateMutex);
    list<IO::RelocateInfo>::iterator iterator;
    for (iterator = relocate_rule.begin(); iterator != relocate_rule.end(); ++iterator) {
        IO::RelocateInfo info = *iterator;
        // Patch 79: RelocateInfo fields are std::string now — pass
        // c_str() where replace()/strstr() need const char*.
        if (strstr(__path, info.targetPath.c_str()) && !strstr(__path, "/blackbox/")) {
            char *ret = replace(__path, info.targetPath.c_str(), info.relocatePath.c_str());
            // ALOGD("redirectPath %s  => %s", __path, ret);
            return ret;
        }
    }
    return __path;
}

jstring IO::redirectPath(JNIEnv *env, jstring path) {
//    const char * pathC = env->GetStringUTFChars(path, JNI_FALSE);
//    const char *redirect = redirectPath(pathC);
//    env->ReleaseStringUTFChars(path, pathC);
//    return env->NewStringUTF(redirect);
    return BoxCore::redirectPathString(env, path);
}

jobject IO::redirectPath(JNIEnv *env, jobject path) {
//    auto pathStr =
//            reinterpret_cast<jstring>(env->CallObjectMethod(path, getAbsolutePathMethodId));
//    jstring redirect = redirectPath(env, pathStr);
//    jobject file = env->NewObject(fileClazz, fileNew, redirect);
//    env->DeleteLocalRef(pathStr);
//    env->DeleteLocalRef(redirect);
    return BoxCore::redirectPathFile(env, path);
}

void IO::addRule(const char *targetPath, const char *relocatePath) {
    // Patch 78: locked (see g_relocateMutex) — redirectPath may be
    // iterating on an app thread while setup adds a rule.
    // Patch 79: RelocateInfo fields are std::string, so these two
    // assignments COPY the strings into the rule. That is what
    // makes BoxCore.cpp's addIORule safe to release its JNI
    // buffers right after this call — with the old raw pointers
    // the release freed the rule strings (use-after-free, P78
    // regression; Diagnostics #31).
    std::lock_guard<std::mutex> lock(g_relocateMutex);
    IO::RelocateInfo info{};
    info.targetPath = targetPath;
    info.relocatePath = relocatePath;
    relocate_rule.push_back(info);
}

void IO::init(JNIEnv *env) {
    jclass tmpFile = env->FindClass("java/io/File");
    getAbsolutePathMethodId = env->GetMethodID(tmpFile, "getAbsolutePath", "()Ljava/lang/String;");
}
