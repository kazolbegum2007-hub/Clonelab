//
// Created by Milk on 4/10/21.
//

#include "IO.h"
#include "Log.h"

#include <cstdlib>
#include <cstring>
#include <mutex>
#include <unordered_map>
#include <ctime>
#include <sys/syscall.h>
#include <unistd.h>
#include <vector>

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

// Step7: boundary prefix (exact path or under it), mirroring
// IOCore.boundaryMatch. Only an exact host blackbox redirect
// target is already-redirected; a crafted path merely
// containing "/blackbox/" is not exempt from redirection.
static bool boundaryPrefix(const char *path, const std::string &key) {
    size_t klen = key.size();
    if (klen == 0 || strncmp(path, key.c_str(), klen) != 0) {
        return false;
    }
    return path[klen] == '\0' || key[klen - 1] == '/'
            || path[klen] == '/';
}

// ------------------------------------------------------------------
// Patch136 gap3: blackbox scope, native mirror of IOCore.
// Before, any path under an exact blackbox redirect target
// passed (other user/app included), .. escapes passed, and
// rule matching was strstr anywhere in the path, so a
// crafted /x/data/data/<own>/../../<other> or
// /sdcard/Android/data/<other> reached the real file. Now:
// lexical canonicalise first, boundary-prefix rule match
// (longest key), scope-check the input and the redirect
// result against this process's own user/app scope, and
// answer out-of-scope with the own-data sink. Scope is
// published by IOCore.enableRedirect (setScope) before
// enableIO; before that guest code does not run and the
// old pass-through stays. Symlink-through-own-scope is
// the same documented limit as Java.
// ------------------------------------------------------------------

static bool g_scopeSet = false;
static std::string g_virtualRoot;
static std::string g_externalRoot;
static int g_scopeUserId = 0;
static std::string g_ownPackage;
static std::vector<std::string> g_extraPackages;
static std::string g_blockedSink;
static int g_appPid = -1;
static int g_hostUserId = 0;
static std::string g_hostPackage;

bool IO::setScope(const char *virtualRoot,
                  const char *externalRoot, int userId,
                  const char *ownPackage,
                  const char *const *extraPackages,
                  int extraCount, const char *blockedSink,
                  int appPid, int hostUserId,
                  const char *hostPackage) {
    std::lock_guard<std::mutex> lock(g_relocateMutex);
    // Patch136 scope-publish fail-closed: validate BEFORE
    // mutating, and clear every field on failure. The old
    // void version silently left g_scopeSet=false on an
    // empty required field while Java marked the scope
    // served and the clone launched with native IO
    // unchecked (fail-open); a partial overwrite could also
    // mix the previous guest's fields into this guest in a
    // reused slot process. externalRoot/hostPackage stay
    // optional (empty is tolerated by the verdict/alias
    // code); virtualRoot, ownPackage and blockedSink are
    // the required three, exactly the old g_scopeSet test.
    bool valid = virtualRoot != nullptr && virtualRoot[0] != '\0'
            && ownPackage != nullptr && ownPackage[0] != '\0'
            && blockedSink != nullptr && blockedSink[0] != '\0'
            && extraCount >= 0
            && (extraCount == 0 || extraPackages != nullptr);
    for (int i = 0; valid && i < extraCount; i++) {
        // A null/empty extra entry means the publish was
        // truncated (JNI extraction failure upstream):
        // fail the whole publish rather than silently
        // dropping a scoped module.
        valid = extraPackages[i] != nullptr
                && extraPackages[i][0] != '\0';
    }
    if (!valid) {
        g_scopeSet = false;
        g_virtualRoot.clear();
        g_externalRoot.clear();
        g_scopeUserId = 0;
        g_ownPackage.clear();
        g_extraPackages.clear();
        g_blockedSink.clear();
        g_appPid = -1;
        g_hostUserId = 0;
        g_hostPackage.clear();
        return false;
    }
    g_virtualRoot = virtualRoot;
    g_externalRoot = externalRoot == nullptr ? "" : externalRoot;
    g_scopeUserId = userId;
    g_ownPackage = ownPackage;
    g_extraPackages.clear();
    for (int i = 0; i < extraCount; i++) {
        g_extraPackages.emplace_back(extraPackages[i]);
    }
    g_blockedSink = blockedSink;
    g_appPid = appPid;
    g_hostUserId = hostUserId;
    g_hostPackage = hostPackage == nullptr ? "" : hostPackage;
    g_scopeSet = true;
    return true;
}

static std::string canonicaliseLexical(const std::string &path) {
    std::vector<std::string> parts;
    size_t i = 0;
    while (i < path.size()) {
        size_t slash = path.find('/', i);
        if (slash == std::string::npos) {
            slash = path.size();
        }
        std::string part = path.substr(i, slash - i);
        if (!part.empty() && part != ".") {
            if (part == "..") {
                if (!parts.empty()) {
                    parts.pop_back();
                }
            } else {
                parts.push_back(part);
            }
        }
        i = slash + 1;
    }
    std::string out;
    for (auto &part : parts) {
        out += "/";
        out += part;
    }
    return out.empty() ? "/" : out;
}

static std::vector<std::string> splitRel(const std::string &rel) {
    std::vector<std::string> seg;
    size_t i = 0;
    while (i < rel.size()) {
        size_t slash = rel.find('/', i);
        if (slash == std::string::npos) {
            slash = rel.size();
        }
        if (slash > i) {
            seg.push_back(rel.substr(i, slash - i));
        }
        i = slash + 1;
    }
    return seg;
}

static bool isScopePkg(const std::string &pkg) {
    if (pkg == g_ownPackage) {
        return true;
    }
    for (auto &extra : g_extraPackages) {
        if (pkg == extra) {
            return true;
        }
    }
    return false;
}

static bool isOwnScopeRel(const std::string &rel, bool external) {
    if (rel.empty()) {
        return true;
    }
    std::vector<std::string> seg = splitRel(rel);
    std::string uid = std::to_string(g_scopeUserId);
    if (external) {
        if (seg.size() < 3 || seg[0] != "storage"
                || seg[1] != "emulated" || seg[2] != uid) {
            return false;
        }
        if (seg.size() == 3) {
            return true;
        }
        if (seg[3] == "Android" && seg.size() >= 5
                && (seg[4] == "data" || seg[4] == "obb"
                        || seg[4] == "media")) {
            if (seg.size() == 5) {
                return false;
            }
            return isScopePkg(seg[5]);
        }
        return true;
    }
    if (seg[0] == "data") {
        if (seg.size() == 1) {
            return true;
        }
        if (seg[1] == "user" || seg[1] == "user_de") {
            if (seg.size() == 2) {
                return true;
            }
            if (seg[2] != uid) {
                return false;
            }
            if (seg.size() == 3) {
                return true;
            }
            if (isScopePkg(seg[3])) {
                return true;
            }
            return seg[1] == "user" && seg.size() == 4
                    && seg[3].rfind("fake_", 0) == 0;
        }
        if (seg[1] == "app") {
            if (seg.size() < 3) {
                return false;
            }
            if (isScopePkg(seg[2])) {
                return true;
            }
            if (seg.size() == 4
                    && (seg[3] == "base.apk"
                            || (seg[3].rfind("split", 0) == 0
                                    && seg[3].size() > 4
                                    && seg[3].substr(
                                            seg[3].size() - 4)
                                            == ".apk"))) {
                return true;
            }
            return seg.size() >= 4 && seg[3] == "lib";
        }
        return false;
    }
    if (seg[0] == "system") {
        return seg.size() == 2
                && seg[1] == "profile-snapshot-" + uid + ".txt";
    }
    if (seg[0] == "cache") {
        return seg.size() == 2
                && (seg[1] == "junit.apk"
                        || seg[1] == "empty.apk");
    }
    if (seg[0] == "proc") {
        return seg.size() == 3
                && seg[1] == std::to_string(g_appPid)
                && seg[2] == "cmdline";
    }
    if (seg[0] == "hotfix") {
        if (seg.size() < 2 || seg[1] != "u" + uid) {
            return false;
        }
        if (seg.size() == 2) {
            return true;
        }
        return seg[2] == g_ownPackage + ".dex"
                || seg[2] == g_ownPackage + "_odex";
    }
    return false;
}

// -1 = not under a blackbox root, 1 = own scope, 0 = other.
static int blackboxScopeVerdict(const std::string &canonical) {
    if (!g_scopeSet) {
        return -1;
    }
    std::vector<std::string> roots;
    roots.push_back(g_virtualRoot);
    const std::string dataUser = "/data/user/";
    if (g_virtualRoot.rfind(dataUser, 0) == 0) {
        size_t slash = g_virtualRoot.find('/', dataUser.size());
        if (slash != std::string::npos) {
            roots.push_back("/data/data"
                    + g_virtualRoot.substr(slash));
        }
    }
    if (!g_externalRoot.empty()
            && g_externalRoot != g_virtualRoot) {
        roots.push_back(g_externalRoot);
        const std::string emulated = "/storage/emulated/";
        if (g_externalRoot.rfind(emulated, 0) == 0) {
            size_t slash = g_externalRoot.find(
                    '/', emulated.size());
            if (slash != std::string::npos) {
                roots.push_back("/sdcard"
                        + g_externalRoot.substr(slash));
            }
        }
    }
    for (auto &root : roots) {
        std::string rel;
        if (canonical == root) {
            rel = "";
        } else if (canonical.size() > root.size()
                && canonical.compare(0, root.size(), root) == 0
                && canonical[root.size()] == '/') {
            rel = canonical.substr(root.size() + 1);
        } else {
            continue;
        }
        bool external = rel == "storage"
                || rel.rfind("storage/", 0) == 0;
        if (rel == "external"
                || rel.rfind("external/", 0) == 0) {
            rel = rel.size() == 8 ? "" : rel.substr(9);
            external = true;
            if (rel.empty()) {
                return 1;
            }
        }
        return isOwnScopeRel(rel, external) ? 1 : 0;
    }
    return -1;
}


// ------------------------------------------------------------------
// Patch136 gap3 (alias roots), native mirror of
// IOCore.resolveAliasRoot: /proc/self/root, /proc/self/cwd,
// /storage/self/primary, /mnt/user|runtime|pass_through,
// /data/media, /mnt/expand, another Android user, the
// host's files beside blackbox and real other packages all
// rewrite to the canonical spelling the scope check and
// the redirect rules decide, or to the sink outright.
// Keep in step with the Java side.
// ------------------------------------------------------------------

static bool isDigitsStr(const std::string &value) {
    if (value.empty()) {
        return false;
    }
    for (char c : value) {
        if (c < '0' || c > '9') {
            return false;
        }
    }
    return true;
}

static std::string joinSeg(const std::vector<std::string> &seg,
                           size_t from) {
    std::string out;
    for (size_t i = from; i < seg.size(); i++) {
        out += "/";
        out += seg[i];
    }
    return out;
}

static bool realCwd(std::string &out) {
    char cwd[4096];
    long rc = syscall(SYS_getcwd, cwd, sizeof(cwd));
    if (rc <= 0) {
        return false;
    }
    out = cwd;
    return true;
}


// Alias-aware canonicalisation, mirror of
// IOCore.canonicaliseAliasAware: expand a known alias
// root the moment the segment stack spells it, so a
// following ".." pops the expanded path. Returns false
// only for another process's cwd (caller sinks).
static bool expandAliasStack(
        const std::vector<std::string> &st, std::string &out) {
    std::string host = std::to_string(g_hostUserId);
    std::string emulated = "/storage/emulated/" + host;
    size_t n = st.size();
    if (n == 1 && st[0] == "sdcard") { out = emulated; return true; }
    if (n == 2 && st[0] == "mnt" && st[1] == "sdcard") {
        out = emulated; return true;
    }
    if (n == 2 && st[0] == "data" && st[1] == "data") {
        out = "/data/user/" + host; return true;
    }
    if (n == 3 && st[0] == "storage" && st[1] == "self"
            && st[2] == "primary") {
        out = emulated; return true;
    }
    if (n == 2 && st[0] == "storage" && st[1] == "sdcard0") {
        out = emulated; return true;
    }
    if (n == 3 && st[0] == "storage" && st[1] == "emulated"
            && st[2] == "legacy") {
        out = emulated; return true;
    }
    if (n == 3 && st[0] == "data" && st[1] == "media"
            && st[2] == host) {
        out = emulated; return true;
    }
    if (n == 4 && st[0] == "mnt" && st[1] == "expand"
            && st[3] == "user") {
        out = "/data/user"; return true;
    }
    if (n == 4 && st[0] == "mnt" && st[1] == "expand"
            && st[3] == "media") {
        out = "/data/media"; return true;
    }
    if (n >= 4 && st[0] == "mnt"
            && (st[1] == "user" || st[1] == "user_de"
                    || st[1] == "pass_through"
                    || st[1] == "androidwritable")
            && st[2] == host) {
        if (n == 5 && st[3] == "emulated" && st[4] == host) {
            out = emulated; return true;
        }
        if (n == 5 && st[3] == "self" && st[4] == "primary") {
            out = emulated; return true;
        }
        if (n == 4 && st[3] == "primary") {
            out = emulated; return true;
        }
    }
    if (n >= 4 && st[0] == "mnt" && st[1] == "runtime") {
        if (n == 5 && st[3] == "emulated" && st[4] == host) {
            out = emulated; return true;
        }
        if (n == 5 && st[3] == "self" && st[4] == "primary") {
            out = emulated; return true;
        }
        if (n == 4 && st[3] == "sdcard") {
            out = emulated; return true;
        }
    }
    if (!st.empty() && st[0] == "proc" && (n == 3 || n == 5)) {
        bool self = st[1] == "self" || st[1] == "thread-self";
        bool pid = isDigitsStr(st[1]);
        if (!self && !pid) {
            return false;
        }
        std::string leaf;
        if (n == 3) {
            leaf = st[2];
        } else if (st[2] == "task" && isDigitsStr(st[3])) {
            leaf = st[4];
        }
        if (leaf == "root") {
            out = "/";
            return true;
        }
        if (leaf == "cwd") {
            long myPid = syscall(SYS_getpid);
            bool mine = self
                    || st[1] == std::to_string(myPid);
            std::string dir;
            if (!mine || !realCwd(dir)) {
                out = g_blockedSink;
                return true;
            }
            out = dir;
            return true;
        }
    }
    return false;
}

static std::string canonicaliseAliasAware(
        const std::string &path) {
    std::vector<std::string> stack;
    size_t i = 0;
    while (i < path.size()) {
        size_t slash = path.find('/', i);
        if (slash == std::string::npos) {
            slash = path.size();
        }
        std::string part = path.substr(i, slash - i);
        i = slash + 1;
        if (part.empty() || part == ".") {
            continue;
        }
        if (part == "..") {
            if (!stack.empty()) {
                stack.pop_back();
            }
            continue;
        }
        stack.push_back(part);
        std::string expanded;
        if (expandAliasStack(stack, expanded)) {
            if (expanded == g_blockedSink) {
                return expanded;
            }
            stack = splitRel(expanded.size() > 1
                    ? expanded.substr(1) : "");
        }
    }
    std::string out;
    for (auto &part : stack) {
        out += "/";
        out += part;
    }
    return out.empty() ? "/" : out;
}

static bool needsAliasWalk(const std::string &path) {
    return path.find("//") != std::string::npos
            || path.find("/./") != std::string::npos
            || path.find("/../") != std::string::npos
            || path.rfind("/proc/", 0) == 0
            || path.rfind("/sdcard", 0) == 0
            || path.rfind("/storage/", 0) == 0
            || path.rfind("/mnt/", 0) == 0
            || path.rfind("/data/media", 0) == 0
            || path.rfind("/data/data", 0) == 0;
}

// 0 = no alias, 1 = sink, 2 = rewritten into out.
static int resolveAliasRoot(const std::string &canonical,
                            std::string &out) {
    std::vector<std::string> seg = splitRel(
            canonical.size() > 1 ? canonical.substr(1) : "");
    if (seg.empty()) {
        return 0;
    }
    std::string host = std::to_string(g_hostUserId);
    std::string emulated = "/storage/emulated/" + host;
    if (seg[0] == "proc" && seg.size() >= 3) {
        size_t i = 1;
        bool self = seg[i] == "self" || seg[i] == "thread-self";
        bool pid = isDigitsStr(seg[i]);
        if (self || pid) {
            long myPid = syscall(SYS_getpid);
            bool mine = self
                    || seg[i] == std::to_string(myPid);
            i++;
            if (i + 1 < seg.size() && seg[i] == "task"
                    && isDigitsStr(seg[i + 1])) {
                i += 2;
            }
            if (i < seg.size() && seg[i] == "root") {
                std::string rest = joinSeg(seg, i + 1);
                out = rest.empty() ? "/" : rest;
                return 2;
            }
            if (i < seg.size() && seg[i] == "cwd") {
                std::string dir;
                if (!mine || !realCwd(dir)) {
                    return 1;
                }
                out = dir + joinSeg(seg, i + 1);
                return 2;
            }
        }
        return 0;
    }
    if (seg[0] == "sdcard"
            || (seg[0] == "mnt" && seg.size() >= 2
                    && seg[1] == "sdcard")) {
        out = emulated + joinSeg(seg, seg[0] == "sdcard" ? 1 : 2);
        return 2;
    }
    if (seg[0] == "storage") {
        if (seg.size() == 1) {
            return 1;
        }
        if (seg[1] == "self") {
            if (seg.size() >= 3 && seg[2] == "primary") {
                out = emulated + joinSeg(seg, 3);
                return 2;
            }
            return 1;
        }
        if (seg[1] == "sdcard0") {
            out = emulated + joinSeg(seg, 2);
            return 2;
        }
        if (seg[1] == "emulated") {
            if (seg.size() == 2) {
                return 1;
            }
            if (seg[2] == "legacy") {
                out = emulated + joinSeg(seg, 3);
                return 2;
            }
            if (isDigitsStr(seg[2]) && seg[2] != host) {
                return 1;
            }
            return 0;
        }
        if (seg.size() >= 5 && seg[2] == "Android"
                && (seg[3] == "data" || seg[3] == "obb"
                        || seg[3] == "media")
                && isScopePkg(seg[4])) {
            return 0;
        }
        return 1;
    }
    if (seg[0] == "mnt" && seg.size() >= 2) {
        if (seg[1] == "media_rw") {
            return 1;
        }
        if (seg[1] == "user" || seg[1] == "user_de"
                || seg[1] == "pass_through"
                || seg[1] == "androidwritable") {
            if (seg.size() < 3 || !isDigitsStr(seg[2])
                    || seg[2] != host) {
                return 1;
            }
            if (seg.size() >= 5 && seg[3] == "emulated") {
                if (seg[4] != host) {
                    return 1;
                }
                out = emulated + joinSeg(seg, 5);
                return 2;
            }
            if (seg.size() >= 5 && seg[3] == "self"
                    && seg[4] == "primary") {
                out = emulated + joinSeg(seg, 5);
                return 2;
            }
            if (seg.size() >= 4 && seg[3] == "primary") {
                out = emulated + joinSeg(seg, 4);
                return 2;
            }
            return 1;
        }
        if (seg[1] == "runtime") {
            if (seg.size() >= 5 && seg[3] == "emulated") {
                if (seg[4] != host) {
                    return 1;
                }
                out = emulated + joinSeg(seg, 5);
                return 2;
            }
            if (seg.size() >= 5 && seg[3] == "self"
                    && seg[4] == "primary") {
                out = emulated + joinSeg(seg, 5);
                return 2;
            }
            if (seg.size() >= 4 && seg[3] == "sdcard") {
                out = emulated + joinSeg(seg, 4);
                return 2;
            }
            return 1;
        }
        if (seg[1] == "expand" && seg.size() >= 4) {
            if (seg[3] == "user" && seg.size() >= 6) {
                out = "/data/user/" + seg[4] + "/" + seg[5]
                        + joinSeg(seg, 6);
                return 2;
            }
            if (seg[3] == "media" && seg.size() >= 5) {
                out = "/data/media/" + seg[4]
                        + joinSeg(seg, 5);
                return 2;
            }
            return 1;
        }
        return 0;
    }
    if (seg[0] == "data") {
        std::string uid = std::to_string(g_scopeUserId);
        if (seg.size() == 1) {
            out = g_virtualRoot + "/data";
            return 2;
        }
        if (seg[1] == "media") {
            if (seg.size() >= 3 && isDigitsStr(seg[2])) {
                if (seg[2] != host) {
                    return 1;
                }
                out = emulated + joinSeg(seg, 3);
                return 2;
            }
            if (seg.size() >= 4 && seg[2] == "obb") {
                return isScopePkg(seg[3]) ? 0 : 1;
            }
            return 1;
        }
        if (seg[1] == "user" || seg[1] == "user_de") {
            if (seg.size() == 2) {
                out = g_virtualRoot + "/data/" + seg[1];
                return 2;
            }
            if (!isDigitsStr(seg[2]) || seg[2] != host) {
                return 1;
            }
            if (seg.size() == 3) {
                out = g_virtualRoot + "/data/" + seg[1] + "/"
                        + uid;
                return 2;
            }
            if (seg[3] == g_ownPackage) {
                return 0;
            }
            // Patch 162: WebView data/cache/prefs under the
            // host data dir with this clone's own suffix
            // rewrite into the virtual data dir (Java mirror:
            // IOCore.resolveAliasRoot). Other uid/package
            // suffixes still sink; user_de no exemption.
            if (seg[1] == "user" && seg[3] == g_hostPackage
                    && !g_virtualRoot.empty()) {
                std::string own = uid + ":" + g_ownPackage + ":";
                if (seg.size() >= 5
                        && seg[4].rfind("app_webview_" + own, 0)
                                == 0) {
                    out = g_virtualRoot + "/data/user/" + uid
                            + "/" + g_ownPackage
                            + joinSeg(seg, 4);
                    return 2;
                }
                if (seg.size() >= 6 && seg[4] == "cache"
                        && seg[5].rfind("webview_" + own, 0)
                                == 0) {
                    out = g_virtualRoot + "/data/user/" + uid
                            + "/" + g_ownPackage
                            + joinSeg(seg, 4);
                    return 2;
                }
                if (seg.size() == 6
                        && seg[4] == "shared_prefs"
                        && (seg[5] == "WebViewChromiumPrefs.xml"
                                || seg[5]
                                        == "WebViewChromiumPrefs.xml.bak"
                                // Patch220Fix1 mirror
                                || seg[5]
                                        == "AwOriginVisitLoggerPrefs.xml"
                                || seg[5]
                                        == "AwOriginVisitLoggerPrefs.xml.bak"
                                || seg[5].rfind(
                                        "WebViewProfilePrefsDefault_"
                                                + own, 0) == 0)) {
                    out = g_virtualRoot + "/data/user/" + uid
                            + "/" + g_ownPackage
                            + joinSeg(seg, 4);
                    return 2;
                }
            }
            if (isScopePkg(seg[3])) {
                out = g_virtualRoot + "/data/" + seg[1] + "/"
                        + uid + "/" + seg[3] + joinSeg(seg, 4);
                return 2;
            }
            return 1;
        }
        if (seg[1] == "data") {
            if (seg.size() == 2) {
                out = g_virtualRoot + "/data/user/" + uid;
                return 2;
            }
            if (seg[2] == g_ownPackage) {
                return 0;
            }
            if (isScopePkg(seg[2])) {
                out = g_virtualRoot + "/data/user/" + uid + "/"
                        + seg[2] + joinSeg(seg, 3);
                return 2;
            }
            // Patch225 mirror of IOCore: /data/data/<host>/
            // app_webview_* with ONLY this clone's own
            // suffix rewrites to the virtual data dir (same
            // set as the /data/user branch above); host's
            // own app_webview and other suffixes sink.
            if (seg[2] == g_hostPackage
                    && !g_virtualRoot.empty()) {
                std::string own225 = uid + ":" + g_ownPackage
                        + ":";
                if (seg.size() >= 4
                        && seg[3].rfind("app_webview_" + own225,
                                0) == 0) {
                    out = g_virtualRoot + "/data/user/" + uid
                            + "/" + g_ownPackage
                            + joinSeg(seg, 3);
                    return 2;
                }
                if (seg.size() >= 5 && seg[3] == "cache"
                        && seg[4].rfind("webview_" + own225, 0)
                                == 0) {
                    out = g_virtualRoot + "/data/user/" + uid
                            + "/" + g_ownPackage
                            + joinSeg(seg, 3);
                    return 2;
                }
                if (seg.size() == 5
                        && seg[3] == "shared_prefs"
                        && (seg[4] == "WebViewChromiumPrefs.xml"
                                || seg[4]
                                        == "WebViewChromiumPrefs.xml.bak"
                                || seg[4]
                                        == "AwOriginVisitLoggerPrefs.xml"
                                || seg[4]
                                        == "AwOriginVisitLoggerPrefs.xml.bak"
                                || seg[4].rfind(
                                        "WebViewProfilePrefsDefault_"
                                                + own225, 0)
                                        == 0)) {
                    out = g_virtualRoot + "/data/user/" + uid
                            + "/" + g_ownPackage
                            + joinSeg(seg, 3);
                    return 2;
                }
            }
            return 1;
        }
        if (seg[1] == "app" && seg.size() == 3
                && isScopePkg(seg[2])) {
            out = g_virtualRoot + "/data/app/" + seg[2];
            return 2;
        }
        return 0;
    }
    return 0;
}

// Scope + alias decision, mirror of
// IOCore.scopeAliasDecision. Returns 1 when decided
// (decidedOut = own canonical or sink), 0 when the
// redirect rules still have to run on current.
static int scopeAliasDecision(std::string &current,
                              std::string &decidedOut) {
    for (int step = 0; step < 6; step++) {
        int verdict = blackboxScopeVerdict(current);
        if (verdict == 1) {
            bool linkEscapes = false;
            // Patch 152 native mirror: symlink inside own
            // scope pointing out sinks. realpath via syscall
            // wrapper already in this file; system lib
            // targets pass.
            char resolvedBuf[4096];
            std::string resolvedStr;
            if (realpath(current.c_str(), resolvedBuf)
                    != nullptr) {
                resolvedStr = resolvedBuf;
            } else {
                // Final-component dangling symlink: readlink
                // the link itself and resolve its target
                // (relative to its parent) before the parent
                // walk below.
                std::string linkProbe = current;
                for (int hop = 0; hop < 40; hop++) {
                    char linkBuf[4096];
                    ssize_t linkLen = readlink(
                            linkProbe.c_str(), linkBuf,
                            sizeof(linkBuf) - 1);
                    if (linkLen <= 0) {
                        break;
                    }
                    linkBuf[linkLen] = '\0';
                    std::string target(linkBuf);
                    if (target.empty() || target[0] != '/') {
                        size_t slash = linkProbe.rfind('/');
                        std::string parent = slash
                                == std::string::npos
                                ? std::string(".")
                                : linkProbe.substr(0, slash);
                        target = parent + "/" + target;
                    }
                    linkProbe = canonicaliseLexical(target);
                    resolvedStr = linkProbe;
                    if (hop == 39) {
                        linkEscapes = true;
                        break;
                    }
                }
                // Dangling symlink / not-yet-created target:
                // resolve the parent chain and re-attach the
                // tail, so open(O_CREAT) through a link to
                // outside scope still sinks.
                std::string probe = current;
                std::string tail;
                if (resolvedStr.empty()) {
                while (!probe.empty()) {
                    size_t slash = probe.rfind('/');
                    if (slash == std::string::npos) break;
                    tail = probe.substr(slash) + tail;
                    probe = probe.substr(0, slash);
                    if (probe.empty()) probe = "/";
                    if (realpath(probe.c_str(), resolvedBuf)
                            != nullptr) {
                        resolvedStr =
                                std::string(resolvedBuf) + tail;
                        break;
                    }
                    if (probe == "/") break;
                }
                }
            }
            if (!resolvedStr.empty()) {
                std::string resolved = resolvedStr;
                if (resolved != current) {
                    std::string check =
                            canonicaliseAliasAware(resolved);
                    int rv = blackboxScopeVerdict(check);
                    // Patch 163 step 3b: lib files only.
                    bool systemRoot =
                            resolved.rfind("/system/", 0) == 0
                            || resolved.rfind("/apex/", 0) == 0
                            || resolved.rfind("/vendor/", 0) == 0
                            || resolved.rfind("/product/", 0) == 0
                            || resolved.rfind("/system_ext/", 0) == 0
                            || resolved.rfind("/odm/", 0) == 0;
                    bool libDir =
                            resolved.find("/lib/")
                                    != std::string::npos
                            || resolved.find("/lib64/")
                                    != std::string::npos;
                    bool libFile = false;
                    if (resolved.size() > 3
                            && resolved.compare(
                                    resolved.size() - 3,
                                    3, ".so") == 0) {
                        libFile = true;
                    } else {
                        size_t soPos =
                                resolved.rfind(".so.");
                        if (soPos != std::string::npos
                                && soPos + 4
                                        < resolved.size()) {
                            libFile = true;
                            for (size_t k = soPos + 4;
                                    k < resolved.size();
                                    k++) {
                                if (resolved[k] < '0'
                                        || resolved[k]
                                                > '9') {
                                    libFile = false;
                                    break;
                                }
                            }
                        }
                    }
                    std::string ownApp =
                            "/data/app/" + g_ownPackage;
                    bool ownAppTarget =
                            resolved == ownApp
                            || resolved.rfind(ownApp + "/", 0)
                                    == 0;
                    if (!ownAppTarget
                            && resolved.rfind(ownApp + "-", 0)
                                    == 0) {
                        std::string rest = resolved.substr(
                                ownApp.size() + 1);
                        size_t slash = rest.find('/');
                        std::string segment =
                                slash == std::string::npos
                                        ? rest
                                        : rest.substr(0, slash);
                        ownAppTarget = segment.size() > 2
                                && segment.compare(
                                        segment.size() - 2,
                                        2, "==") == 0;
                    }
                    if (!ownAppTarget
                            && resolved.rfind(
                                    "/data/app/~~", 0) == 0) {
                        size_t segEnd = resolved.find(
                                '/', 12);
                        if (segEnd != std::string::npos
                                && segEnd > 14
                                && resolved.compare(
                                        segEnd - 2, 2,
                                        "==") == 0) {
                            std::string rest =
                                    resolved.substr(
                                            segEnd + 1);
                            std::string prefix =
                                    g_ownPackage + "-";
                            if (rest.rfind(prefix, 0)
                                    == 0) {
                                size_t slash =
                                        rest.find('/');
                                std::string segment =
                                        slash == std::string::npos
                                                ? rest
                                                : rest.substr(
                                                        0, slash);
                                ownAppTarget =
                                        segment.size() > 2
                                        && segment.compare(
                                                segment.size()
                                                        - 2,
                                                2, "==")
                                                == 0;
                            }
                        }
                    }
                    bool systemTarget = ownAppTarget
                            || (systemRoot && libDir
                                    && libFile);
                    if ((rv == 0) || (rv < 0 && !systemTarget)) {
                        linkEscapes = true;
                    }
                }
            }
            decidedOut = linkEscapes ? g_blockedSink : current;
            return 1;
        }
        if (verdict == 0) {
            decidedOut = g_blockedSink;
            return 1;
        }
        std::string resolved;
        int alias = resolveAliasRoot(current, resolved);
        if (alias == 0) {
            return 0;
        }
        if (alias == 1) {
            decidedOut = g_blockedSink;
            return 1;
        }
        current = canonicaliseAliasAware(resolved);
    }
    decidedOut = g_blockedSink;
    return 1;
}

static char *dupString(const std::string &value) {
    char *out = (char *) malloc(value.size() + 1);
    if (out == nullptr) {
        return nullptr;
    }
    memcpy(out, value.c_str(), value.size() + 1);
    return out;
}

char *IO::blockedSinkPath() {
    std::lock_guard<std::mutex> lock(g_relocateMutex);
    if (!g_scopeSet) {
        return nullptr;
    }
    char *out = (char *) malloc(g_blockedSink.size() + 1);
    if (out == nullptr) {
        return nullptr;
    }
    memcpy(out, g_blockedSink.c_str(),
           g_blockedSink.size() + 1);
    return out;
}

bool IO::isBlockedSink(const char *path) {
    if (path == nullptr) {
        return false;
    }
    std::lock_guard<std::mutex> lock(g_relocateMutex);
    return g_scopeSet && g_blockedSink == path;
}

const char *IO::redirectPath(const char *__path) {
    if (__path == nullptr || __path[0] == '\0') {
        return __path;
    }
    // Patch 78: locked (see g_relocateMutex) — addRule may push
    // while an app thread iterates.
    std::lock_guard<std::mutex> lock(g_relocateMutex);
    std::string input(__path);
    bool relative = input[0] != '/';
    std::string canonical;
    if (!relative) {
        canonical = g_scopeSet && needsAliasWalk(input)
                ? canonicaliseAliasAware(input)
                : canonicaliseLexical(input);
    } else if (g_scopeSet) {
        // Patch136 gap3: EVERY relative native path is
        // resolved against the real cwd (syscall, not the
        // hooked libc getcwd) for the scope/alias/rule
        // decision -- a plain "Android/data/<other>/x"
        // from an external-storage cwd escaped before.
        // (*at dirfd paths arrive here already resolved
        // absolute by NativeIOHook.resolveAtPath; an
        // unresolvable dirfd escape is sunk there.) A
        // relative path that decides nothing keeps its
        // original spelling below.
        std::string cwd;
        if (!realCwd(cwd)) {
            bool escape = input == ".."
                    || input.rfind("../", 0) == 0
                    || input.find("/../") != std::string::npos
                    || (input.size() >= 3
                            && input.compare(
                                    input.size() - 3, 3,
                                    "/..") == 0);
            return escape ? dupString(g_blockedSink)
                          : __path;
        }
        canonical = canonicaliseAliasAware(cwd + "/" + input);
    } else {
        // Scope not published yet: guest code does not
        // run, old pass-through stays.
        return __path;
    }
    if (g_scopeSet) {
        std::string decided;
        if (scopeAliasDecision(canonical, decided)) {
            return decided == input ? __path
                                    : dupString(decided);
        }
    }
    // Boundary-prefix rule match, longest key wins (the
    // lib rule beats the data-dir rule). No more strstr:
    // a rule string buried mid-path is not a redirect.
    const RelocateInfo *best = nullptr;
    for (auto &info : relocate_rule) {
        if (boundaryPrefix(canonical.c_str(), info.targetPath)
                && (best == nullptr
                        || info.targetPath.size()
                                > best->targetPath.size())) {
            best = &info;
        }
    }
    if (best == nullptr) {
        // Patch 163 step 3c: /proc, /sys, *.prop default-deny.
        // Patch 165: align with Java IOCore.isOwnMaps, which
        // also exempts own /proc/self/task/<tid>/maps.
        bool ownMaps = canonical == "/proc/self/maps"
                || canonical == "/proc/thread-self/maps"
                || canonical == "/proc/"
                        + std::to_string(getpid()) + "/maps"
                || (canonical.rfind("/proc/self/task/", 0) == 0
                        && canonical.size() > 5
                        && canonical.compare(
                                canonical.size() - 5, 5,
                                "/maps") == 0);
        // Patch179/180: own /proc/self/fd[/n] and exe pass
        // (Chromium renderer sandbox proc_util opens them;
        // ENOENT aborts the renderer). Native mirror of
        // IOCore.isOwnProcFdExe -- Patch179 only fixed the
        // Java side, renderer opens are native.
        std::string pidStr = std::to_string(getpid());
        // Patch188: fd/fdinfo/exe-open exemptions closed --
        // Patch187 markers (log __20) showed only /proc and
        // task exercised; fd, fdinfo, exe-open never opened.
        // Patch203Fix8: narrow task exemption to match Java
        // (dir, tid dir, tid/stat only; status/cmdline/
        // environ/fd under task now sink).
        auto taskOk203 = [](const std::string& c,
                const std::string& prefix) {
            if (c == prefix) return true;
            if (c.rfind(prefix + "/", 0) != 0) return false;
            std::string rest = c.substr(prefix.size() + 1);
            size_t slash = rest.find('/');
            std::string tid = slash == std::string::npos
                    ? rest : rest.substr(0, slash);
            if (tid.empty()) return false;
            for (char ch : tid) if (ch < '0' || ch > '9')
                return false;
            return slash == std::string::npos
                    || rest.substr(slash + 1) == "stat";
        };
        bool ownFdExe = canonical == "/proc"
                || taskOk203(canonical, "/proc/self/task")
                || taskOk203(canonical,
                        "/proc/" + pidStr + "/task");
        // Patch207Fix8: narrow verified against Java
        // isOwnProcFdExe -- task dir, task/<tid> and
        // task/<tid>/stat (self or own pid, numeric tid)
        // pass, so the Chromium renderer stat open is not
        // broken; status/cmdline/environ/fd/maps-under-
        // other-pid and stat/<extra> sink below. Marker
        // only: separate sampled counters for allowed and
        // blocked (the single Patch203 counter could be
        // exhausted by allowed opens, hiding blocked
        // evidence), allowed includes ownMaps and the
        // scope-not-set pass-through, and the bare task
        // dir is logged too. Counters are safe: this
        // function holds g_relocateMutex throughout.
        if (canonical.find("/task/") != std::string::npos
                || (canonical.size() >= 5
                        && canonical.compare(
                                canonical.size() - 5, 5,
                                "/task") == 0)) {
            bool taskAllowed207 = !g_scopeSet || ownMaps
                    || ownFdExe;
            static int fix8Allowed207 = 0;
            static int fix8Blocked207 = 0;
            int &fix8Count207 = taskAllowed207
                    ? fix8Allowed207 : fix8Blocked207;
            if (fix8Count207 < 3) {
                fix8Count207++;
                ALOGE("Patch207Fix8.TaskPath %s allowed=%d"
                        " scope=%d",
                        canonical.c_str(),
                        taskAllowed207 ? 1 : 0,
                        g_scopeSet ? 1 : 0);
            }
        }
        // Patch186: sampled marker proving which exemptions
        // are actually exercised (first 3 opens per process),
        // so unneeded ones can be closed with evidence.
        if (ownFdExe) {
            // Patch187: per-category sampling (186 sampled
            // first 3 overall, all task, hiding other kinds).
            static int exemptCounts187[6] = {0, 0, 0, 0, 0, 0};
            int exemptKind187 = 5;
            if (canonical == "/proc") exemptKind187 = 0;
            else if (canonical.find("/fdinfo") != std::string::npos)
                exemptKind187 = 1;
            else if (canonical.find("/task") != std::string::npos)
                exemptKind187 = 2;
            else if (canonical.find("/fd") != std::string::npos)
                exemptKind187 = 3;
            else if (canonical.find("/exe") != std::string::npos)
                exemptKind187 = 4;
            if (exemptCounts187[exemptKind187] < 2) {
                exemptCounts187[exemptKind187]++;
                ALOGE("Patch187 exempt-open kind=%d %s pid=%d",
                        exemptKind187, canonical.c_str(),
                        (int) getpid());
            }
        }
        if (g_scopeSet
                && !ownMaps
                && !ownFdExe
                && (canonical == "/proc"
                        || canonical.rfind("/proc/", 0) == 0
                        || canonical == "/sys"
                        || canonical.rfind("/sys/", 0) == 0
                        || (canonical.size() > 5
                                && canonical.compare(
                                        canonical.size() - 5,
                                        5, ".prop") == 0))) {
            return dupString(g_blockedSink);
        }
        // No rule: an alias-rewritten absolute path stands;
        // a plain relative path that decided nothing keeps
        // its original spelling and cwd semantics.
        if (!relative && canonical != input) {
            return dupString(canonical);
        }
        return __path;
    }
    std::string result = canonicaliseLexical(
            best->relocatePath
            + canonical.substr(best->targetPath.size()));
    if (g_scopeSet) {
        std::string decided;
        if (scopeAliasDecision(result, decided)) {
            return dupString(decided);
        }
    }
    return dupString(result);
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
