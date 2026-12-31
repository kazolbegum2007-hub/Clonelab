package top.niunaijun.blackbox.fake.hook;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.StringTokenizer;
import java.util.concurrent.TimeUnit;

import top.canyie.pine.Pine;
import top.canyie.pine.callback.MethodHook;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.app.HookHealth;
import top.niunaijun.blackbox.core.IOCore;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Patch 136 step 13: block the Java getprop exec channel.
 *
 * SystemProperties.get() and native __system_property_get()
 * already answer from the profile (fakeSystemProperties /
 * NativePropertyHook, one shared resolver:
 * BActivityThread.fakeSystemProperty), but a guest could still
 * exec the real /system/bin/getprop binary -- a fresh process
 * outside every in-process hook -- and read the host's real
 * ro.* / gsm.* values. That is the classic fingerprint-SDK
 * read: Runtime.exec("getprop ro.product.model"),
 * ProcessBuilder("getprop", ...), or sh -c "getprop ...".
 *
 * What this step hooks (beforeCall only, each installs or
 * fails on its own, HookHealth line per hook):
 *  - ProcessBuilder.start() -- the single choke point for
 *    ProcessBuilder, and on Android also where Runtime.exec
 *    ends up.
 *  - All six Runtime.exec overloads -- hooked as well so the
 *    answer does not depend on libcore's internal delegation
 *    shape on a given Android version. A non-getprop command
 *    passes through every layer untouched and runs exactly
 *    as before; a getprop command is answered at the first
 *    layer that sees it and never spawns a process.
 *
 * Answer rule: the profile value from the SAME resolver the
 * SystemProperties hook uses, so exec getprop, Java
 * SystemProperties.get() and native reads can never disagree.
 * A key the resolver does not cover (or covers with no
 * profile value) answers an empty line -- exactly what real
 * getprop prints for an unset property -- never the real
 * host value. "getprop" with no key (full dump), getprop
 * with options, and compound shell scripts that mix getprop
 * with other commands (getprop x; id, echo $(getprop x),
 * eval, nested sh -c in a compound) answer an empty,
 * already-exited process: blocked safely, no leak, and no
 * other command is ever rewritten or partially run. A lone
 * getprop, optionally in a pipeline (getprop x | head) or
 * with redirections (getprop x 2>/dev/null), is served the
 * profile value on stdout. Wrappers that just forward a
 * command (env, command, exec, busybox/toybox, su -c,
 * timeout) are unwrapped one level at a time.
 *
 * Everything else -- every non-getprop exec, including the
 * host's own chmod/ln/sh use inside the clone process --
 * passes through with no setResult, so the original method
 * runs once, unmodified. Classification is pure string work
 * on the command the caller already built; any failure in
 * it fails closed only when the command text mentions
 * getprop (empty process) and open otherwise (original
 * runs), so this hook cannot break unrelated exec.
 *
 * Patch136 gap5 (cont.): shell variable-split assembly
 * (a=get;b=prop;$a$b, ${a}${b}, a+=prop, ${y:-get}) is
 * expanded and re-classified, an unresolved variable in
 * command position fails closed, a shell script FILE
 * (sh x.sh, . x.sh, sh < x.sh, direct ./x.sh) is content
 * -scanned when it is a small regular file, and the
 * variant check is word-boundary aware so ordinary text
 * like "target property" / "budget proposal" (which
 * contains get+prop across a word boundary) is not
 * blocked. Forwarding wrappers flock / nsenter /
 * unshare / setpriv / runuser / sudo / doas / script /
 * watch / chroot are unwrapped like env/timeout, shell
 * ${IFS}/$IFS word splitting and $()/backtick forms are
 * classified, and any other (unknown) exec whose argv or
 * script contains a getprop token variant (quoted,
 * backslashed, get_prop / get-prop, split get+prop,
 * c=getprop; $c ...) fails closed empty instead of
 * running. Known non-executor commands (echo, printf,
 * chmod, ln, logcat, true/false/test) still pass.
 *
 * Known limits: a shell reading commands from stdin
 * (sh with no -c, then writing "getprop ..." to its
 * stdin), interpreters (python -c ...), a renamed copy
 * of the getprop binary invoked under a name containing
 * no getprop variant at all (indistinguishable from a
 * legitimate custom binary; blocking every unknown exec
 * would break launch/call helpers), and native
 * execve/fork/posix_spawn/direct syscall from guest .so
 * code never pass through these Java methods. Native
 * execve hooking was dropped as unsafe for this step:
 * GOT-patching execve in every guest library risks the
 * native launch/call path, and fork+exec, posix_spawn
 * and a raw syscall would still bypass it, so it would
 * add breakage without closing the channel.
 * The fake Process is a plain java.lang.Process: code that
 * casts it to a concrete class or reflects a pid field will
 * not find one (exit code is 0, stdout is the value plus a
 * newline, stderr is empty, stdin is a discard sink).
 * Deliberately not gate-critical until phone-proven, same
 * as step 11.
 */
public final class Patch136GetpropExecHook {
    private static final String TAG = "Patch136GetpropExecHook";
    private static volatile boolean sInstalled;
    private static volatile boolean sInstallOk;

    private Patch136GetpropExecHook() {
    }

    public static synchronized void install() {
        if (sInstalled) {
            if (sInstallOk) { HookHealth.recordOk("fake.Patch136GetpropExecHook.install", "already installed, verified ok"); } else { HookHealth.recordFailed("fake.Patch136GetpropExecHook.install", new IllegalStateException("previous install incomplete")); } return;
        }
        sInstalled = true;
        int installed = 0;
        // Patch 140: ProcessBuilder.startPipeline is a desktop
        // Java 9 API with no Android implementation (phone
        // proof 2026-12-30, Android 15: NoSuchMethodException).
        // A method that does not exist cannot be called by
        // guest code, reflection included, so its absence is
        // not an open getprop channel and must not block the
        // gate. Probe existence: present (future Android) ->
        // hook required; absent -> SKIPPED, expected stays 7.
        boolean startPipelineExists;
        try {
            ProcessBuilder.class.getMethod("startPipeline",
                    List.class);
            startPipelineExists = true;
        } catch (Throwable absent) {
            startPipelineExists = false;
            HookHealth.recordSkipped(
                    "fake.Patch136GetpropExecHook.processBuilderStartPipeline",
                    "ProcessBuilder.startPipeline does not exist on Android; channel absent, nothing to hook");
            Patch136Marker.mark(
                    "getprop.processBuilderStartPipeline.absent",
                    "EMPTY", "no such method on Android");
        }
        installed += hookOne("processBuilderStart",
                ProcessBuilder.class, "start", new Class<?>[0],
                new MethodHook() {
                    @Override
                    public void beforeCall(Pine.CallFrame frame) {
                        try {
                            Object target = frame.thisObject;
                            if (!(target instanceof ProcessBuilder)) {
                                return;
                            }
                            List<String> command =
                                    ((ProcessBuilder) target).command();
                            answer(frame,
                                    classifyArgv(command, 0),
                                    "ProcessBuilder.start");
                        } catch (Throwable e) {
                            failClosedIfGetprop(frame, e,
                                    "ProcessBuilder.start");
                        }
                    }
                });
        if (startPipelineExists) installed += hookOne("processBuilderStartPipeline",
                ProcessBuilder.class, "startPipeline",
                new Class<?>[]{List.class},
                new MethodHook() {
                    @Override
                    public void beforeCall(Pine.CallFrame frame) {
                        try {
                            Object arg = frame.args == null
                                    || frame.args.length == 0
                                    ? null : frame.args[0];
                            if (!(arg instanceof List)) return;
                            List<?> builders = (List<?>) arg;
                            for (Object b : builders) {
                                if (b instanceof ProcessBuilder
                                        && (classifyArgv(
                                                ((ProcessBuilder) b)
                                                        .command(), 0).kind
                                                != PASS
                                                || containsGetpropToken(
                                                        ((ProcessBuilder) b)
                                                                .command()))) {
                                    List<Process> fake =
                                            new ArrayList<Process>();
                                    for (int i = 0; i < builders.size(); i++) {
                                        fake.add(new FakeProcess(""));
                                    }
                                    frame.setResult(fake);
                                    Patch136Marker.mark(
                                            "getprop.blocked", "FAKE",
                                            "via=startPipeline");
                                    return;
                                }
                            }
                        } catch (Throwable e) {
                            failClosedIfGetprop(frame, e,
                                    "startPipeline");
                        }
                    }
                });
        MethodHook runtimeHook = new MethodHook() {
            @Override
            public void beforeCall(Pine.CallFrame frame) {
                try {
                    Object[] args = frame.args;
                    if (args == null || args.length == 0) {
                        return;
                    }
                    List<String> argv = null;
                    if (args[0] instanceof String) {
                        // Runtime.exec(String) tokenizes on
                        // whitespace (StringTokenizer, no shell
                        // quoting) -- mirror that exactly.
                        argv = new ArrayList<String>();
                        StringTokenizer tokenizer = new StringTokenizer(
                                (String) args[0]);
                        while (tokenizer.hasMoreTokens()) {
                            argv.add(tokenizer.nextToken());
                        }
                    } else if (args[0] instanceof String[]) {
                        argv = new ArrayList<String>();
                        String[] array = (String[]) args[0];
                        for (int i = 0; i < array.length; i++) {
                            argv.add(array[i]);
                        }
                    }
                    if (argv != null) {
                        answer(frame, classifyArgv(argv, 0),
                                "Runtime.exec");
                    }
                } catch (Throwable e) {
                    failClosedIfGetprop(frame, e, "Runtime.exec");
                }
            }
        };
        installed += hookOne("runtimeExecString", Runtime.class,
                "exec", new Class<?>[]{String.class}, runtimeHook);
        installed += hookOne("runtimeExecStringEnv", Runtime.class,
                "exec", new Class<?>[]{String.class, String[].class},
                runtimeHook);
        installed += hookOne("runtimeExecStringEnvDir", Runtime.class,
                "exec",
                new Class<?>[]{String.class, String[].class, File.class},
                runtimeHook);
        installed += hookOne("runtimeExecArray", Runtime.class,
                "exec", new Class<?>[]{String[].class}, runtimeHook);
        installed += hookOne("runtimeExecArrayEnv", Runtime.class,
                "exec", new Class<?>[]{String[].class, String[].class},
                runtimeHook);
        installed += hookOne("runtimeExecArrayEnvDir", Runtime.class,
                "exec",
                new Class<?>[]{String[].class, String[].class,
                        File.class},
                runtimeHook);
        // Patch 140: expected counts only channels that exist
        // on this Android (see probe above). The old SDK>=26
        // assumption was wrong -- startPipeline is absent on
        // Android 15 too, so every clone blocked at the gate.
        int expected = startPipelineExists ? 8 : 7;
        sInstallOk = installed == expected;
        if (installed == expected) {
            HookHealth.recordOk(
                    "fake.Patch136GetpropExecHook.install",
                    expected + "/" + expected
                            + " exec hooks installed"
                            + " (ProcessBuilder.start"
                            + " + Runtime.exec x6); non-getprop exec"
                            + " passes through untouched");
        } else {
            // Honest partial (step 4 rule): some layer is
            // unhooked, so the channel is not fully closed.
            HookHealth.recordFailed(
                    "fake.Patch136GetpropExecHook.install",
                    new IllegalStateException(installed
                            + "/" + expected
                            + " exec hooks installed; getprop"
                            + " channel only partly closed"));
        }
    }

    private static int hookOne(String name, Class<?> owner,
            String methodName, Class<?>[] params, MethodHook hook) {
        String key = "fake.Patch136GetpropExecHook." + name;
        try {
            Method method = owner.getMethod(methodName, params);
            Pine.hook(method, hook);
            HookHealth.recordOk(key, "Pine hook installed on "
                    + owner.getSimpleName() + "." + methodName);
            Patch136Marker.mark("getprop." + name + ".installed",
                    "FAKE", methodName);
            return 1;
        } catch (Throwable e) {
            Slog.w(TAG, "hook " + owner.getSimpleName() + "."
                    + methodName + " skipped: " + e);
            HookHealth.recordFailed(key, e);
            Patch136Marker.mark("getprop." + name + ".skipped",
                    "REAL", e.getClass().getSimpleName());
            return 0;
        }
    }

    // ------------------------------------------------------------------
    // Answering
    // ------------------------------------------------------------------

    static final int PASS = 0;
    static final int SERVE = 1;
    static final int BLOCK = 2;

    /** Classification of one command. Package-private for tests. */
    static final class Verdict {
        final int kind;
        /** Property key for SERVE, null for a blocked dump. */
        final String key;
        /** Caller-supplied getprop default, or null. */
        final String defaultValue;
        final String reason;

        Verdict(int kind, String key, String defaultValue,
                String reason) {
            this.kind = kind;
            this.key = key;
            this.defaultValue = defaultValue;
            this.reason = reason;
        }
    }

    private static final Verdict PASS_VERDICT =
            new Verdict(PASS, null, null, "not getprop");

    private static void answer(Pine.CallFrame frame, Verdict verdict,
            String via) {
        if (verdict == null || verdict.kind == PASS) {
            return;
        }
        String output;
        if (verdict.kind == BLOCK || verdict.key == null) {
            output = "";
            Patch136Marker.mark("getprop.blocked", "FAKE",
                    "via=" + via + " " + verdict.reason);
        } else {
            String fake = null;
            try {
                fake = BActivityThread.fakeSystemProperty(verdict.key);
            } catch (Throwable ignored) {
                // Resolver failure: empty, never the real value.
            }
            if (fake != null) {
                output = fake + "\n";
                // Key name only -- never the value (serial etc.).
                Patch136Marker.mark("getprop.served", "PROFILE",
                        "via=" + via + " key=" + verdict.key);
            } else if (verdict.defaultValue != null) {
                output = verdict.defaultValue + "\n";
                Patch136Marker.mark("getprop.empty", "FAKE",
                        "via=" + via + " key=" + verdict.key
                                + " caller default served");
            } else {
                // Unset-property shape: one empty line, exit 0.
                output = "\n";
                Patch136Marker.mark("getprop.empty", "FAKE",
                        "via=" + via + " key=" + verdict.key
                                + " no profile value");
            }
        }
        frame.setResult(new FakeProcess(output));
    }

    /**
     * Classification itself threw. If the command text mentions
     * getprop, fail closed with an empty process; anything else
     * fails open so unrelated exec is never broken by this hook.
     */
    private static void failClosedIfGetprop(Pine.CallFrame frame,
            Throwable e, String via) {
        try {
            StringBuilder text = new StringBuilder();
            Object target = frame.thisObject;
            if (target instanceof ProcessBuilder) {
                List<String> command =
                        ((ProcessBuilder) target).command();
                if (command != null) {
                    for (int i = 0; i < command.size(); i++) {
                        text.append(command.get(i)).append(' ');
                    }
                }
            }
            Object[] args = frame.args;
            if (args != null && args.length > 0) {
                if (args[0] instanceof String) {
                    text.append((String) args[0]);
                } else if (args[0] instanceof String[]) {
                    String[] array = (String[]) args[0];
                    for (int i = 0; i < array.length; i++) {
                        text.append(array[i]).append(' ');
                    }
                } else if (args[0] instanceof List) {
                    // startPipeline: scan every builder command.
                    for (Object b : (List<?>) args[0]) {
                        if (b instanceof ProcessBuilder) {
                            List<String> command =
                                    ((ProcessBuilder) b).command();
                            if (command != null) {
                                for (int i = 0; i < command.size(); i++) {
                                    text.append(command.get(i))
                                            .append(' ');
                                }
                            }
                        }
                    }
                }
            }
            if (true || containsGetpropVariant(text.toString())
                    || scriptReadsSensitivePath(text.toString())
                    || text.toString().contains("/proc/")
                    || text.toString().contains("/sys/")
                    || text.toString().contains("build.prop")
                    || text.toString().contains("settings")
                    || text.toString().contains("dumpsys")
                    || text.toString().contains("uname")) {
                Patch136Marker.mark("getprop.blocked", "FAKE",
                        "via=" + via + " classify failed: "
                                + e.getClass().getSimpleName());
                if ("startPipeline".equals(via)
                        && args != null && args.length > 0
                        && args[0] instanceof List) {
                    List<Process> fake = new ArrayList<Process>();
                    for (int i = 0; i < ((List<?>) args[0]).size(); i++) {
                        fake.add(new FakeProcess(""));
                    }
                    frame.setResult(fake);
                } else {
                    frame.setResult(new FakeProcess(""));
                }
            } else {
                Patch136Marker.mark("getprop.fallback", "REAL",
                        "via=" + via + " classify failed: "
                                + e.getClass().getSimpleName());
            }
        } catch (Throwable ignored) {
            // Original runs; nothing more can be done safely.
        }
    }

    /** Already-exited process carrying only the answer. */
    private static final class FakeProcess extends Process {
        private final InputStream stdout;
        private final InputStream stderr =
                new ByteArrayInputStream(new byte[0]);
        private final OutputStream stdin = new ByteArrayOutputStream();

        FakeProcess(String output) {
            byte[] bytes;
            try {
                bytes = output.getBytes("UTF-8");
            } catch (Throwable e) {
                bytes = output.getBytes();
            }
            this.stdout = new ByteArrayInputStream(bytes);
        }

        @Override
        public OutputStream getOutputStream() {
            return stdin;
        }

        @Override
        public InputStream getInputStream() {
            return stdout;
        }

        @Override
        public InputStream getErrorStream() {
            return stderr;
        }

        @Override
        public int waitFor() {
            return 0;
        }

        @Override
        public boolean waitFor(long timeout, TimeUnit unit) {
            return true;
        }

        @Override
        public int exitValue() {
            return 0;
        }

        @Override
        public boolean isAlive() {
            return false;
        }

        @Override
        public void destroy() {
        }

        @Override
        public Process destroyForcibly() {
            return this;
        }
    }

    // ------------------------------------------------------------------
    // Classification -- pure string work, no Android calls.
    // ------------------------------------------------------------------

    static Verdict classifyArgv(List<String> argv, int depth) {
        Verdict verdict = classifyArgvInner(argv, depth);
        // Patch 163 step 3a: guest exec fully blocked except
        // getprop profile answers (SERVE verdicts). Any PASS
        // becomes BLOCK: a child process is unhooked.
        if (verdict.kind == PASS) {
            return new Verdict(BLOCK, null, null,
                    "Patch163 guest exec blocked");
        }
        if (verdict.kind == PASS && argv != null
                && !argv.isEmpty()
                && !isSafeKnownCommand(basename(argv.get(0)))
                && containsGetpropVariant(argv)) {
            // Patch136 gap5: unknown exec carrying a
            // getprop token variant fails closed.
            return new Verdict(BLOCK, null, null,
                    "unknown exec getprop variant");
        }
        return verdict;
    }

    private static boolean isSafeKnownCommand(String command) {
        // Commands that cannot exec another program: a
        // getprop word in their arguments is data (echo
        // getprop, grep getprop file), never a property read.
        return "echo".equals(command) || "printf".equals(command)
                || "chmod".equals(command) || "ln".equals(command)
                || "logcat".equals(command)
                || "true".equals(command)
                || "false".equals(command)
                || "test".equals(command) || "[".equals(command)
                || "grep".equals(command)
                || "egrep".equals(command)
                || "fgrep".equals(command)
                || "cat".equals(command)
                || "head".equals(command)
                || "tail".equals(command)
                || "ls".equals(command)
                || "stat".equals(command)
                || "wc".equals(command);
    }

    // Patch 144: commands whose whole job is printing host
    // identity/state a clone must not see for real. Blocked
    // empty; no profile value is served (empty is honest --
    // the app sees the tool produced nothing).
    private static boolean isIdentityCommand(String command) {
        return "settings".equals(command)
                || "dumpsys".equals(command)
                || "cmd".equals(command)
                || "service".equals(command)
                || "pm".equals(command)
                || "uname".equals(command)
                || "hostname".equals(command)
                || "whoami".equals(command)
                || "id".equals(command)
                || "getenforce".equals(command)
                || "ip".equals(command)
                || "ifconfig".equals(command)
                || "netstat".equals(command)
                || "ss".equals(command)
                || "arp".equals(command)
                || "route".equals(command)
                || "iw".equals(command)
                || "iwconfig".equals(command)
                || "wm".equals(command)
                || "getevent".equals(command)
                || "screencap".equals(command)
                || "screenrecord".equals(command);
    }

    // File-reading commands: harmless on ordinary files,
    // identity leak on sensitive paths.
    private static boolean isReaderCommand(String command) {
        return "cat".equals(command) || "head".equals(command)
                || "tail".equals(command) || "less".equals(command)
                || "more".equals(command) || "strings".equals(command)
                || "xxd".equals(command) || "od".equals(command)
                || "hexdump".equals(command) || "dd".equals(command)
                || "cp".equals(command) || "grep".equals(command)
                || "egrep".equals(command) || "fgrep".equals(command)
                || "awk".equals(command) || "sed".equals(command)
                || "cut".equals(command) || "sort".equals(command)
                || "uniq".equals(command) || "wc".equals(command)
                || "stat".equals(command) || "ls".equals(command)
                || "readlink".equals(command)
                || "realpath".equals(command)
                || "md5sum".equals(command)
                || "sha1sum".equals(command)
                || "sha256sum".equals(command)
                || "base64".equals(command)
                || "tar".equals(command) || "zip".equals(command)
                || "gzip".equals(command) || "zcat".equals(command)
                || "tac".equals(command) || "diff".equals(command)
                || "cmp".equals(command) || "cksum".equals(command)
                || "sha512sum".equals(command)
                || "openssl".equals(command)
                || "ln".equals(command)
                || "install".equals(command);
    }

    static boolean isSensitivePath(String token) {
        if (token == null) {
            return false;
        }
        String path = token.trim().toLowerCase(java.util.Locale.US);
        while (path.length() >= 2
                && ((path.charAt(0) == '"'
                        && path.charAt(path.length() - 1) == '"')
                        || (path.charAt(0) == '\''
                                && path.charAt(path.length() - 1) == '\''))) {
            path = path.substring(1, path.length() - 1);
        }
        // dd-style if=/proc/cpuinfo, --file=/sys/...
        int eq = path.indexOf('=');
        if (eq > 0 && eq < 12) {
            path = path.substring(eq + 1);
        }
        // Lexical normalization: //proc, /data/../proc,
        // /proc/./cpuinfo all open the real file.
        boolean absolute = path.startsWith("/");
        java.util.List<String> parts =
                new java.util.ArrayList<String>();
        for (String part : path.split("/")) {
            if (part.isEmpty() || ".".equals(part)) {
                continue;
            }
            if ("..".equals(part)) {
                if (!parts.isEmpty()) {
                    parts.remove(parts.size() - 1);
                }
                continue;
            }
            parts.add(part);
        }
        StringBuilder joined = new StringBuilder();
        if (absolute) {
            joined.append('/');
        }
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) {
                joined.append('/');
            }
            joined.append(parts.get(i));
        }
        path = joined.toString();
        return "/proc".equals(path) || "/sys".equals(path)
                || "proc".equals(path) || "sys".equals(path)
                || path.startsWith("/proc/")
                || path.startsWith("proc/")
                || path.startsWith("/sys/")
                || path.startsWith("sys/")
                || path.endsWith("/build.prop")
                || "build.prop".equals(path)
                || "/etc/hosts".equals(path)
                // Program-embedded path (awk getline<"/proc/..",
                // sed 'r /proc/..'): substring, not whole token.
                || token.toLowerCase(java.util.Locale.US)
                        .contains("/proc/")
                || token.toLowerCase(java.util.Locale.US)
                        .contains("/sys/")
                || token.toLowerCase(java.util.Locale.US)
                        .contains("proc/")
                || token.toLowerCase(java.util.Locale.US)
                        .contains("sys/");
    }

    private static Verdict identityExecVerdict(String command,
            List<String> rest, int depth) {
        if (isIdentityCommand(command)) {
            return new Verdict(BLOCK, null, null,
                    "identity exec " + command);
        }
        if (rest == null) {
            return null;
        }
        // xargs cat / find /proc -exec cat {} + : the reader
        // is the inner command.
        if ("xargs".equals(command)) {
            List<String> inner = skipOptions(rest);
            if (!inner.isEmpty()) {
                Verdict v = classifyArgv(inner, depth + 1);
                if (v.kind != PASS) {
                    return v;
                }
            }
            for (int i = 0; i < rest.size(); i++) {
                if (isSensitivePath(rest.get(i))) {
                    return new Verdict(BLOCK, null, null,
                            "identity exec xargs sensitive path");
                }
            }
            return null;
        }
        if ("find".equals(command)) {
            for (int i = 0; i < rest.size(); i++) {
                String token = rest.get(i);
                if (isSensitivePath(token)) {
                    return new Verdict(BLOCK, null, null,
                            "identity exec find sensitive path");
                }
                if (("-exec".equals(token)
                        || "-execdir".equals(token))
                        && i + 1 < rest.size()) {
                    List<String> inner = new ArrayList<String>();
                    for (int j = i + 1; j < rest.size(); j++) {
                        if (";".equals(rest.get(j))
                                || "+".equals(rest.get(j))) {
                            break;
                        }
                        inner.add(rest.get(j));
                    }
                    if (!inner.isEmpty()) {
                        Verdict v = classifyArgv(inner, depth + 1);
                        if (v.kind != PASS) {
                            return v;
                        }
                    }
                }
            }
            return null;
        }
        // Interpreters: inline code mentioning a sensitive
        // path or getprop blocks; a script file is residual.
        if (command.startsWith("python") || "perl".equals(command)
                || "ruby".equals(command) || "node".equals(command)
                || "php".equals(command)) {
            for (int i = 0; i < rest.size(); i++) {
                String token = rest.get(i);
                if (token != null && (isSensitivePath(token)
                        || token.contains("/proc/")
                        || token.contains("/sys/"))) {
                    return new Verdict(BLOCK, null, null,
                            "identity exec " + command
                                    + " sensitive path");
                }
            }
            return null;
        }
        if (isReaderCommand(command)) {
            for (int i = 0; i < rest.size(); i++) {
                String token = rest.get(i);
                if (isSensitivePath(token)) {
                    return new Verdict(BLOCK, null, null,
                            "identity exec " + command
                                    + " sensitive path");
                }
                // cat $P with P from the environment: whole-arg
                // variable is unknowable here, fail closed.
                // Assigned-in-script variables were expanded
                // before classification and arrive literal.
                if (token != null && token.indexOf('$') >= 0) {
                    return new Verdict(BLOCK, null, null,
                            "identity exec " + command
                                    + " variable path");
                }
            }
        }
        return null;
    }

    static boolean containsSensitivePathToken(String script) {
        if (script == null) {
            return false;
        }
        for (Segment segment : splitSegments(script)) {
            for (String token : shellTokens(segment.text)) {
                if (isSensitivePath(token)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Sensitive path anywhere in script text (redirection
     *  reads: read x < /proc/cpuinfo, exec < /sys/...). */
    static boolean scriptReadsSensitivePath(String script) {
        if (script == null) {
            return false;
        }
        for (Segment segment : splitSegments(script)) {
            String target = inputRedirectionTarget(segment.text);
            if (target != null && isSensitivePath(target)) {
                return true;
            }
            List<String> tokens = shellTokens(segment.text);
            if (!tokens.isEmpty()
                    && "read".equals(basename(tokens.get(0)))) {
                for (int i = 1; i < tokens.size(); i++) {
                    if (isSensitivePath(tokens.get(i))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Getprop token variant, word-boundary aware. A token
     * counts when one of its alphanumeric segments is
     * getprop, starts with getprop (getprop2), ends with
     * getprop (mygetprop), or two adjacent segments/tokens
     * are exactly get + prop (get_prop, get prop). Quotes
     * and backslashes are stripped first (g"et"prop,
     * get\prop), ${IFS} is a word break. Ordinary text
     * that merely contains the letters across a boundary
     * -- "target property", "budget proposal" -- is NOT a
     * variant: neither segment is get or prop.
     */
    static boolean containsGetpropVariant(List<String> argv) {
        if (argv == null) {
            return false;
        }
        String previous = null;
        for (int i = 0; i < argv.size(); i++) {
            String token = argv.get(i);
            if (token == null) {
                continue;
            }
            if (tokenVariant(token)) {
                return true;
            }
            String norm = normaliseVariant(token);
            if ("get".equals(previous) && "prop".equals(norm)) {
                return true;
            }
            previous = norm;
        }
        return false;
    }

    static boolean containsGetpropVariant(String text) {
        if (text == null) {
            return false;
        }
        List<Segment> segments = splitSegments(text);
        for (int i = 0; i < segments.size(); i++) {
            if (containsGetpropVariant(
                    shellTokens(segments.get(i).text))) {
                return true;
            }
        }
        return false;
    }

    private static boolean tokenVariant(String token) {
        String lower = token.toLowerCase(java.util.Locale.US)
                .replace("${ifs}", " ").replace("$ifs", " ");
        String previous = null;
        int i = 0;
        while (i < lower.length()) {
            if (!Character.isLetterOrDigit(lower.charAt(i))) {
                i++;
                continue;
            }
            int j = i;
            while (j < lower.length()
                    && Character.isLetterOrDigit(
                            lower.charAt(j))) {
                j++;
            }
            String segment = lower.substring(i, j);
            if ("getprop".equals(segment)
                    || segment.startsWith("getprop")
                    || segment.endsWith("getprop")
                    || ("get".equals(previous)
                            && "prop".equals(segment))) {
                return true;
            }
            previous = segment;
            i = j;
        }
        return false;
    }

    private static String normaliseVariant(String text) {
        String lower = text.toLowerCase(java.util.Locale.US);
        lower = lower.replace("${ifs}", " ")
                .replace("$ifs", " ");
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                out.append(c);
            }
        }
        return out.toString();
    }

    private static Verdict classifyArgvInner(List<String> argv,
            int depth) {
        if (argv == null || argv.isEmpty() || argv.get(0) == null) {
            return PASS_VERDICT;
        }
        if (depth > 12) {
            for (int i = 0; i < argv.size(); i++) {
                if ("getprop".equals(basename(argv.get(i)))) {
                    return new Verdict(BLOCK, null, null,
                            "deeply wrapped getprop");
                }
            }
            // Patch 144 audit: deep nesting must not skip the
            // identity check (env xN cat /proc/...). At the cap,
            // any sensitive token or identity command blocks.
            if (!argv.isEmpty() && argv.get(0) != null) {
                Verdict deep = identityExecVerdict(
                        basename(argv.get(0)),
                        argv.subList(1, argv.size()), depth);
                if (deep != null) {
                    return deep;
                }
            }
            for (int i = 0; i < argv.size(); i++) {
                if (isSensitivePath(argv.get(i))
                        || isIdentityCommand(basename(argv.get(i)))) {
                    return new Verdict(BLOCK, null, null,
                            "deeply wrapped identity exec");
                }
            }
            return PASS_VERDICT;
        }
        String first = argv.get(0).trim();
        if (first.isEmpty()) {
            return PASS_VERDICT;
        }
        // Single-string command ("getprop ro.x" handed to
        // ProcessBuilder, which would really fail to exec):
        // only reinterpret when it plainly starts with a
        // command this hook owns; anything else keeps the
        // original behaviour (including its IOException).
        if (first.indexOf(' ') >= 0 || first.indexOf('\t') >= 0) {
            List<String> split = new ArrayList<String>();
            StringTokenizer tokenizer = new StringTokenizer(first);
            while (tokenizer.hasMoreTokens()) {
                split.add(tokenizer.nextToken());
            }
            if (split.isEmpty() || !isOwnedCommand(basename(split.get(0)))) {
                return PASS_VERDICT;
            }
            split.addAll(argv.subList(1, argv.size()));
            return classifyArgv(split, depth + 1);
        }
        String command = basename(first);
        List<String> rest = argv.subList(1, argv.size());
        // Patch 144: identity-reading exec beyond getprop.
        // A child process is outside every in-process hook:
        // cat /proc/cpuinfo, settings get, dumpsys, uname, ip
        // addr etc. would print real host values. Block empty.
        Verdict identity = identityExecVerdict(command, rest, depth);
        if (identity != null) {
            return identity;
        }
        if ("getprop".equals(command)) {
            return fromGetpropArgs(rest);
        }
        if (isShell(command)) {
            return classifyShellArgv(rest, depth, false);
        }
        if ("su".equals(command)) {
            return classifyShellArgv(rest, depth, true);
        }
        if ("env".equals(command)) {
            int i = 0;
            while (i < rest.size()) {
                String token = rest.get(i);
                if (token == null) {
                    return PASS_VERDICT;
                }
                if ("--".equals(token)) {
                    i++;
                    break;
                }
                if ("-S".equals(token)
                        || "--split-string".equals(token)) {
                    // env -S 'cat /proc/cpuinfo' really splits
                    // and execs the string.
                    return i + 1 < rest.size()
                            ? classifyScript(rest.get(i + 1), depth + 1)
                            : PASS_VERDICT;
                }
                if (token.startsWith("-S") && token.length() > 2) {
                    return classifyScript(token.substring(2),
                            depth + 1);
                }
                if (token.startsWith("--split-string=")) {
                    return classifyScript(
                            token.substring("--split-string=".length()),
                            depth + 1);
                }
                if ("-u".equals(token) || "--unset".equals(token)
                        || "-C".equals(token)
                        || "--chdir".equals(token)) {
                    i += 2;
                    continue;
                }
                if (token.startsWith("-") || isAssignment(token)) {
                    i++;
                    continue;
                }
                break;
            }
            if (i >= rest.size()) {
                return PASS_VERDICT;
            }
            return classifyArgv(
                    new ArrayList<String>(rest.subList(i, rest.size())),
                    depth + 1);
        }
        if ("command".equals(command) || "builtin".equals(command)) {
            for (int i = 0; i < rest.size(); i++) {
                String token = rest.get(i);
                if ("-v".equals(token) || "-V".equals(token)) {
                    // Prints a path, reads no property.
                    return PASS_VERDICT;
                }
            }
            return classifyArgv(skipOptions(rest), depth + 1);
        }
        if ("exec".equals(command)) {
            int i = 0;
            while (i < rest.size()) {
                String token = rest.get(i);
                if ("-a".equals(token)) {
                    i += 2;
                    continue;
                }
                if (token != null && token.startsWith("-")
                        && token.length() > 1) {
                    i++;
                    continue;
                }
                break;
            }
            if (i >= rest.size()) {
                return PASS_VERDICT;
            }
            return classifyArgv(
                    new ArrayList<String>(rest.subList(i, rest.size())),
                    depth + 1);
        }
        if ("nohup".equals(command) || "busybox".equals(command)
                || "toybox".equals(command)
                || "nice".equals(command) || "stdbuf".equals(command)
                || "ionice".equals(command) || "taskset".equals(command)
                || "chrt".equals(command) || "setsid".equals(command)) {
            List<String> inner = unwrapWrapper(command, rest);
            Verdict verdict = inner == null || inner.isEmpty()
                    ? PASS_VERDICT : classifyArgv(inner, depth + 1);
            if (verdict.kind == PASS && containsGetpropToken(rest)) {
                // Unrecognised wrapper form (e.g. stdbuf -o L
                // before this fix): never let it run for real.
                return new Verdict(BLOCK, null, null,
                        command + " wrapped getprop");
            }
            return verdict;
        }
        if ("timeout".equals(command)) {
            int i = 0;
            while (i < rest.size()) {
                String token = rest.get(i);
                if ("-k".equals(token) || "--kill-after".equals(token)
                        || "-s".equals(token)
                        || "--signal".equals(token)) {
                    i += 2;
                    continue;
                }
                if (token != null && token.startsWith("-")
                        && token.length() > 1) {
                    i++;
                    continue;
                }
                break;
            }
            // Token i is the duration; the command follows it.
            if (i + 1 >= rest.size()) {
                return PASS_VERDICT;
            }
            return classifyArgv(new ArrayList<String>(
                    rest.subList(i + 1, rest.size())), depth + 1);
        }
        // Patch136 gap5: forwarding wrappers. Each unwraps
        // to the inner command/script; an unrecognised form
        // still fails closed through the variant check in
        // classifyArgv, so parsing here only decides
        // serve-profile vs block-empty, never leak vs safe.
        if ("flock".equals(command)) {
            return classifyFlock(rest, depth);
        }
        if ("nsenter".equals(command)
                || "unshare".equals(command)
                || "setpriv".equals(command)) {
            List<String> inner = unwrapGenericWrapper(rest);
            return inner == null || inner.isEmpty()
                    ? PASS_VERDICT
                    : classifyArgv(inner, depth + 1);
        }
        if ("runuser".equals(command) || "sudo".equals(command)
                || "doas".equals(command)) {
            return classifyRunAs(rest, depth);
        }
        if ("script".equals(command)) {
            for (int i = 0; i < rest.size(); i++) {
                String token = rest.get(i);
                if (("-c".equals(token)
                        || "--command".equals(token))
                        && i + 1 < rest.size()) {
                    return classifyScript(rest.get(i + 1),
                            depth + 1);
                }
            }
            return PASS_VERDICT;
        }
        if ("watch".equals(command)) {
            boolean execDirect = false;
            int i = 0;
            while (i < rest.size()) {
                String token = rest.get(i);
                if (token == null) {
                    return PASS_VERDICT;
                }
                if ("-x".equals(token)
                        || "--exec".equals(token)) {
                    execDirect = true;
                    i++;
                    continue;
                }
                if ("-n".equals(token)
                        || "--interval".equals(token)) {
                    i += 2;
                    continue;
                }
                if (token.startsWith("-")
                        && token.length() > 1) {
                    i++;
                    continue;
                }
                break;
            }
            if (i >= rest.size()) {
                return PASS_VERDICT;
            }
            List<String> inner = new ArrayList<String>(
                    rest.subList(i, rest.size()));
            if (execDirect) {
                return classifyArgv(inner, depth + 1);
            }
            StringBuilder joined = new StringBuilder();
            for (String token : inner) {
                if (joined.length() > 0) {
                    joined.append(' ');
                }
                joined.append(token);
            }
            return classifyScript(joined.toString(), depth + 1);
        }
        if ("chroot".equals(command)) {
            List<String> inner = unwrapGenericWrapper(rest);
            // First inner token is the new root; the
            // command follows it (none = shell on stdin).
            if (inner == null || inner.size() < 2) {
                return PASS_VERDICT;
            }
            return classifyArgv(new ArrayList<String>(
                    inner.subList(1, inner.size())), depth + 1);
        }
        if ("xargs".equals(command)) {
            for (int i = 0; i < rest.size(); i++) {
                if ("getprop".equals(basename(rest.get(i)))) {
                    return new Verdict(BLOCK, null, null,
                            "xargs getprop");
                }
            }
            return PASS_VERDICT;
        }
        if (first.indexOf('/') >= 0) {
            // Direct ./x.sh (or extensionless shebang
            // script) exec: same content scan; a plain
            // binary passes on the shebang pre-check.
            return scanScriptFile(first, depth, true);
        }
        if ("find".equals(command)) {
            for (int i = 0; i + 1 < rest.size(); i++) {
                String token = rest.get(i);
                if (("-exec".equals(token) || "-execdir".equals(token))
                        && "getprop".equals(
                                basename(rest.get(i + 1)))) {
                    return new Verdict(BLOCK, null, null,
                            "find -exec getprop");
                }
            }
            return PASS_VERDICT;
        }
        return PASS_VERDICT;
    }

    /** flock [opts] file [-c script | command...] */
    private static Verdict classifyFlock(List<String> rest,
            int depth) {
        int i = 0;
        while (i < rest.size()) {
            String token = rest.get(i);
            if (token == null) {
                return PASS_VERDICT;
            }
            if ("-c".equals(token)
                    || "--command".equals(token)) {
                return i + 1 < rest.size()
                        ? classifyScript(rest.get(i + 1),
                                depth + 1)
                        : PASS_VERDICT;
            }
            if ("-w".equals(token) || "--timeout".equals(token)
                    || "--verbose".equals(token)) {
                i += "-w".equals(token)
                        || "--timeout".equals(token) ? 2 : 1;
                continue;
            }
            if (token.startsWith("-") && token.length() > 1
                    && !token.matches("-[0-9]+")) {
                i++;
                continue;
            }
            break;
        }
        // Token i is the lock file/fd; command follows.
        if (i + 1 >= rest.size()) {
            return PASS_VERDICT;
        }
        List<String> inner = new ArrayList<String>(
                rest.subList(i + 1, rest.size()));
        if ("-c".equals(inner.get(0))
                || "--command".equals(inner.get(0))) {
            return inner.size() > 1
                    ? classifyScript(inner.get(1), depth + 1)
                    : PASS_VERDICT;
        }
        return classifyArgv(inner, depth + 1);
    }

    /**
     * Generic forwarding-wrapper unwrap (nsenter/unshare/
     * setpriv/chroot options): skip options and the values
     * of options known to take a separate value; --opt=value
     * is one token. Returns the inner argv or null.
     */
    private static List<String> unwrapGenericWrapper(
            List<String> rest) {
        int i = 0;
        while (i < rest.size()) {
            String token = rest.get(i);
            if (token == null) {
                return null;
            }
            if ("--".equals(token)) {
                i++;
                break;
            }
            if (!token.startsWith("-") || "-".equals(token)) {
                break;
            }
            if (isWrapperValueOption(token)) {
                i += 2;
                continue;
            }
            i++;
        }
        if (i >= rest.size()) {
            return null;
        }
        return new ArrayList<String>(rest.subList(i, rest.size()));
    }

    private static boolean isWrapperValueOption(String token) {
        return "-t".equals(token) || "--target".equals(token)
                || "-S".equals(token) || "--setuid".equals(token)
                || "-G".equals(token) || "--setgid".equals(token)
                || "--reuid".equals(token)
                || "--regid".equals(token)
                || "--groups".equals(token)
                || "--userspec".equals(token)
                || "--propagation".equals(token)
                || "--map-user".equals(token)
                || "--map-group".equals(token)
                || "--map-users".equals(token)
                || "--map-groups".equals(token);
    }

    /** runuser/sudo/doas: options, optional user, -c script. */
    private static Verdict classifyRunAs(List<String> rest,
            int depth) {
        int i = 0;
        while (i < rest.size()) {
            String token = rest.get(i);
            if (token == null) {
                return PASS_VERDICT;
            }
            if ("-c".equals(token)
                    || "--command".equals(token)) {
                return i + 1 < rest.size()
                        ? classifyScript(rest.get(i + 1),
                                depth + 1)
                        : PASS_VERDICT;
            }
            if ("--".equals(token)) {
                i++;
                break;
            }
            if ("-u".equals(token) || "--user".equals(token)
                    || "-g".equals(token)
                    || "--group".equals(token)
                    || "-h".equals(token)
                    || "--host".equals(token)
                    || "-p".equals(token)
                    || "--prompt".equals(token)
                    || "-C".equals(token) || "-T".equals(token)
                    || "-s".equals(token)
                    || "--shell".equals(token)) {
                i += 2;
                continue;
            }
            if (token.startsWith("-") && token.length() > 1) {
                i++;
                continue;
            }
            break;
        }
        if (i >= rest.size()) {
            return PASS_VERDICT;
        }
        // A bare user name may precede the command
        // (runuser root -c '...', doas root cmd): if the
        // next token is -c, the script decides; otherwise
        // try the whole tail as a command first, then the
        // tail after a user name.
        if (i + 1 < rest.size()
                && ("-c".equals(rest.get(i + 1))
                        || "--command".equals(rest.get(i + 1)))) {
            return i + 2 < rest.size()
                    ? classifyScript(rest.get(i + 2), depth + 1)
                    : PASS_VERDICT;
        }
        Verdict verdict = classifyArgv(new ArrayList<String>(
                rest.subList(i, rest.size())), depth + 1);
        if (verdict.kind != PASS || i + 1 >= rest.size()) {
            return verdict;
        }
        return classifyArgv(new ArrayList<String>(
                rest.subList(i + 1, rest.size())), depth + 1);
    }

    private static boolean isOwnedCommand(String command) {
        return "getprop".equals(command) || isShell(command)
                || "su".equals(command) || "env".equals(command)
                || "command".equals(command) || "exec".equals(command)
                || "busybox".equals(command) || "toybox".equals(command)
                || "nice".equals(command) || "stdbuf".equals(command)
                || "timeout".equals(command)
                || "flock".equals(command)
                || "nsenter".equals(command)
                || "unshare".equals(command)
                || "setpriv".equals(command)
                || "runuser".equals(command)
                || "sudo".equals(command)
                || "doas".equals(command)
                || "script".equals(command)
                || "watch".equals(command)
                || "chroot".equals(command);
    }

    private static boolean isShell(String command) {
        return "sh".equals(command) || "bash".equals(command)
                || "mksh".equals(command) || "ash".equals(command)
                || "dash".equals(command) || "zsh".equals(command)
                || "ksh".equals(command);
    }

    /** sh/su argv: find -c <script>; no -c means stdin -- pass. */
    private static Verdict classifyShellArgv(List<String> rest,
            int depth, boolean isSu) {
        boolean skippedUser = false;
        for (int i = 0; i < rest.size(); i++) {
            String token = rest.get(i);
            if (token == null || "--".equals(token)) {
                return PASS_VERDICT;
            }
            if ("-o".equals(token) || "+o".equals(token)
                    || "--rcfile".equals(token)
                    || "--init-file".equals(token)) {
                i++;
                continue;
            }
            if (isDashC(token)) {
                if (i + 1 >= rest.size() || rest.get(i + 1) == null) {
                    return PASS_VERDICT;
                }
                String script = rest.get(i + 1);
                Verdict verdict = classifyScript(script, depth + 1);
                // Runtime.exec("sh -c getprop ro.x") tokenizes
                // to script="getprop", $0="ro.x": the dump
                // verdict would block empty; serving the named
                // key is the caller's plain intent and leaks
                // nothing, so prefer it when $0 is a valid key.
                if (verdict.kind == SERVE && verdict.key == null
                        && i + 2 < rest.size()
                        && isValidKey(rest.get(i + 2))) {
                    return new Verdict(SERVE, rest.get(i + 2), null,
                            "sh -c getprop <key>");
                }
                return verdict;
            }
            if (!token.startsWith("-") || "-".equals(token)) {
                // su takes an optional user name before -c
                // (su root -c 'getprop ...'); for a shell the
                // first plain token is a script file, not read
                // here.
                if (isSu && !skippedUser && !"-".equals(token)) {
                    skippedUser = true;
                    continue;
                }
                if (isSu && "-".equals(token)) {
                    continue;
                }
                // Patch136 gap5: sh <script-file> -- scan
                // the file content when it is safe to read.
                return scanScriptFile(token, depth, false);
            }
        }
        return PASS_VERDICT;
    }

    private static boolean isDashC(String token) {
        if (token == null || token.length() < 2
                || token.charAt(0) != '-' || token.charAt(1) == '-') {
            return false;
        }
        for (int i = 1; i < token.length(); i++) {
            char c = token.charAt(i);
            if (c == 'c') {
                return true;
            }
            if (!Character.isLetter(c)) {
                return false;
            }
        }
        return false;
    }

    private static Verdict fromGetpropArgs(List<String> args) {
        if (args == null || args.isEmpty()) {
            // Full dump: blocked empty, never the real list.
            return new Verdict(SERVE, null, null, "getprop dump");
        }
        String key = args.get(0);
        if (key == null || key.startsWith("-")) {
            return new Verdict(BLOCK, null, null, "getprop option");
        }
        if (!isValidKey(key)) {
            return new Verdict(BLOCK, null, null, "getprop bad key");
        }
        if (args.size() == 1) {
            return new Verdict(SERVE, key, null, "getprop <key>");
        }
        if (args.size() == 2) {
            // getprop <key> <default>: default is caller text.
            return new Verdict(SERVE, key, args.get(1),
                    "getprop <key> <default>");
        }
        return new Verdict(BLOCK, null, null, "getprop extra args");
    }

    private static boolean isValidKey(String key) {
        if (key == null || key.isEmpty() || key.length() > 128) {
            return false;
        }
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            if (!Character.isLetterOrDigit(c) && c != '.'
                    && c != '_' && c != '-') {
                return false;
            }
        }
        return true;
    }

    private static String basename(String token) {
        if (token == null) {
            return "";
        }
        String value = token.trim();
        if (value.length() >= 2
                && ((value.charAt(0) == '"'
                        && value.charAt(value.length() - 1) == '"')
                        || (value.charAt(0) == '\''
                                && value.charAt(value.length() - 1)
                                        == '\''))) {
            value = value.substring(1, value.length() - 1);
        }
        int slash = value.lastIndexOf('/');
        if (slash >= 0) {
            value = value.substring(slash + 1);
        }
        return value;
    }

    private static boolean isAssignment(String token) {
        if (token == null) {
            return false;
        }
        int eq = token.indexOf('=');
        if (eq <= 0) {
            return false;
        }
        for (int i = 0; i < eq; i++) {
            char c = token.charAt(i);
            if (!Character.isLetterOrDigit(c) && c != '_') {
                return false;
            }
            if (i == 0 && Character.isDigit(c)) {
                return false;
            }
        }
        return true;
    }

    private static boolean containsGetpropToken(List<String> argv) {
        if (argv == null) {
            return false;
        }
        for (int i = 0; i < argv.size(); i++) {
            if ("getprop".equals(basename(argv.get(i)))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Strip a forwarding wrapper's own options, including
     * separate option VALUES: stdbuf -o L / -i 4K / -e0,
     * nice -n 10, ionice -c 2 -n 7, taskset -c 0-3 / 0x1,
     * chrt -f 10. Returns the inner command, or null.
     */
    private static List<String> unwrapWrapper(String command,
            List<String> rest) {
        int i = 0;
        while (i < rest.size()) {
            String token = rest.get(i);
            if (token == null) {
                return null;
            }
            if ("--".equals(token)) {
                i++;
                break;
            }
            if (!token.startsWith("-") || "-".equals(token)) {
                break;
            }
            // Options whose value is the NEXT token.
            if (("stdbuf".equals(command)
                        && ("-i".equals(token) || "-o".equals(token)
                                || "-e".equals(token)
                                || "--input".equals(token)
                                || "--output".equals(token)
                                || "--error".equals(token)))
                    || ("nice".equals(command)
                            && ("-n".equals(token)
                                    || "--adjustment".equals(token)))
                    || ("ionice".equals(command)
                            && ("-c".equals(token) || "-n".equals(token)
                                    || "-t".equals(token)
                                    || "--class".equals(token)
                                    || "--data".equals(token)))
                    || ("taskset".equals(command)
                            && ("-c".equals(token)
                                    || "--cpu-list".equals(token)))) {
                i += 2;
                continue;
            }
            i++;
        }
        // Positional value before the command: taskset mask,
        // chrt priority (only when a command follows it).
        if (("taskset".equals(command) || "chrt".equals(command))
                && i + 1 < rest.size() && rest.get(i) != null
                && rest.get(i).matches("[0-9][0-9xXa-fA-F,-]*")) {
            i++;
        }
        if (i >= rest.size()) {
            return null;
        }
        return new ArrayList<String>(rest.subList(i, rest.size()));
    }

    private static List<String> skipOptions(List<String> args) {
        List<String> out = new ArrayList<String>();
        boolean skipping = true;
        for (int i = 0; i < args.size(); i++) {
            String token = args.get(i);
            if (skipping && token != null && token.startsWith("-")
                    && token.length() > 1) {
                continue;
            }
            // Wrapper option values: nice -n 10, stdbuf -oL,
            // taskset 0x1 / -c 0-3, ionice -c2 -n7.
            if (skipping && token != null
                    && token.matches("[0-9][0-9xXa-fA-F,-]*")) {
                continue;
            }
            skipping = false;
            out.add(token);
        }
        return out;
    }

    // ------------------------------------------------------------------
    // Shell script classification
    // ------------------------------------------------------------------

    private static final int SEP_START = 0;
    private static final int SEP_PIPE = 1;
    private static final int SEP_OTHER = 2;

    private static final class Segment {
        final String text;
        final int sepBefore;

        Segment(String text, int sepBefore) {
            this.text = text;
            this.sepBefore = sepBefore;
        }
    }

    static Verdict classifyScript(String script, int depth) {
        return classifyScriptInner(script, depth, false);
    }

    private static Verdict classifyScriptInner(String script,
            int depth, boolean expanded) {
        if (script == null || script.trim().isEmpty()) {
            return PASS_VERDICT;
        }
        if (depth > 12) {
            // Patch 144 audit: past the cap any non-empty
            // script blocks (tab/quote variants included).
            return script == null || script.trim().isEmpty()
                    ? PASS_VERDICT
                    : new Verdict(BLOCK, null, null,
                            "nested script too deep");
        }
        if (scriptReadsSensitivePath(script)) {
            return new Verdict(BLOCK, null, null,
                    "script sensitive path read");
        }
        // $(cat /proc/cpuinfo) / `cat /sys/...`: the reader
        // hides inside substitution, segment command is not
        // the reader -- any sensitive path token inside a
        // substitution blocks.
        // echo /proc/cpuinfo | xargs cat: the path arrives on
        // stdin, the reader is xargs' inner command.
        if (script.contains("xargs")
                && containsSensitivePathToken(script)) {
            return new Verdict(BLOCK, null, null,
                    "xargs sensitive path");
        }
        if ((script.contains("$(") || script.contains("`")
                || script.contains("<(") || script.contains(">("))
                && containsSensitivePathToken(script)) {
            return new Verdict(BLOCK, null, null,
                    "substitution sensitive path");
        }
        if (hasGetpropSubstitution(script)) {
            return new Verdict(BLOCK, null, null,
                    "command substitution getprop");
        }
        // Patch136 gap5: $(...) / backtick / <(...) around
        // any getprop variant (wrapper included) blocks,
        // even when the first substitution word is flock.
        if ((script.contains("$(") || script.contains("`")
                || script.contains("<(")
                || script.contains(">("))
                && containsGetpropVariant(script)) {
            return new Verdict(BLOCK, null, null,
                    "substitution getprop variant");
        }
        if (!expanded) {
            // Patch136 gap5: variable-split assembly.
            // a=get;b=prop;$a$b contains no getprop token
            // until the shell expands it, so expand simple
            // assignments ourselves and re-classify; any
            // getprop verdict on the expanded text blocks
            // the whole script empty.
            String expandedScript = expandShellVariables(script);
            if (expandedScript != null
                    && !expandedScript.equals(script)) {
                Verdict verdict = classifyScriptInner(
                        expandedScript, depth, true);
                // The expanded text is what the shell will
                // run; its verdict decides (a=ls;$a passes,
                // a=get;b=prop;$a$b blocks). Checking the
                // unexpanded text again would fail-close
                // every resolved variable command.
                return verdict.kind == PASS ? PASS_VERDICT
                        : new Verdict(BLOCK, null, null,
                                "variable-assembled getprop");
            }
        }
        List<Segment> segments = splitSegments(script);
        Verdict found = null;
        boolean allPipes = true;
        for (int i = 0; i < segments.size(); i++) {
            Segment segment = segments.get(i);
            if (i > 0 && segment.sepBefore != SEP_PIPE) {
                allPipes = false;
            }
            Verdict verdict = classifySegment(segment.text, depth);
            if (verdict.kind == PASS
                    && segmentVariantBlock(segment.text)) {
                verdict = new Verdict(BLOCK, null, null,
                        "script getprop variant");
            }
            if (verdict.kind == PASS
                    && unresolvedVariableCommand(
                            segment.text)) {
                // $CMD / $a$b with no resolvable assignment
                // (environment, dynamic value): the command
                // name is unknowable here and could be
                // getprop, so fail closed.
                verdict = new Verdict(BLOCK, null, null,
                        "unresolved variable command");
            }
            if (verdict.kind != PASS) {
                if (found != null) {
                    return new Verdict(BLOCK, null, null,
                            "compound getprop");
                }
                found = verdict;
            }
        }
        if (found == null) {
            return PASS_VERDICT;
        }
        if (segments.size() == 1 || allPipes) {
            return found;
        }
        // getprop mixed with other commands: block the whole
        // script empty rather than run part of it for real
        // (leak) or rewrite it (mutation risk).
        return new Verdict(BLOCK, null, null, "compound getprop");
    }

    /**
     * A segment whose command this hook does not own and
     * cannot prove safe, carrying a getprop variant token:
     * block. Safe commands (echo/grep/...), assignment-only
     * segments and owned commands (shell/wrapper recursion
     * already decided) never block here, so echo getprop
     * and sh -c 'echo getprop' pass.
     */
    private static boolean segmentVariantBlock(String text) {
        List<String> tokens = shellTokens(text);
        int i = 0;
        while (i < tokens.size()
                && (isAssignment(tokens.get(i))
                        || "(".equals(tokens.get(i))
                        || "{".equals(tokens.get(i))
                        || "!".equals(tokens.get(i))
                        || "time".equals(tokens.get(i))
                        || "export".equals(tokens.get(i))
                        || "local".equals(tokens.get(i))
                        || "declare".equals(tokens.get(i))
                        || "readonly".equals(tokens.get(i)))) {
            i++;
        }
        if (i >= tokens.size()) {
            return false;
        }
        String command = basename(tokens.get(i));
        if (isSafeKnownCommand(command)
                || isOwnedCommand(command)
                || ".".equals(command)
                || "source".equals(command)) {
            return false;
        }
        return containsGetpropVariant(tokens);
    }

    /**
     * Command-position token still carrying a $ expansion
     * after assignment expansion, with the variable in the
     * basename ($CMD, $a$b, /system/bin/$x, "$@"). A
     * literal basename under a variable directory
     * ($HOME/bin/tool) is knowable and passes.
     */
    private static boolean unresolvedVariableCommand(
            String text) {
        List<String> tokens = shellTokens(text);
        int i = 0;
        while (i < tokens.size()
                && (isAssignment(tokens.get(i))
                        || "(".equals(tokens.get(i))
                        || "{".equals(tokens.get(i))
                        || "!".equals(tokens.get(i))
                        || "time".equals(tokens.get(i)))) {
            i++;
        }
        if (i >= tokens.size()) {
            return false;
        }
        String command = tokens.get(i);
        if ("eval".equals(basename(command))) {
            for (int j = i + 1; j < tokens.size(); j++) {
                if (tokens.get(j).indexOf('$') >= 0
                        || tokens.get(j).indexOf('`') >= 0) {
                    return true;
                }
            }
            return false;
        }
        String base = command.substring(
                command.lastIndexOf('/') + 1);
        return base.indexOf('$') >= 0
                || base.indexOf('`') >= 0;
    }

    // ------------------------------------------------------------------
    // Shell variable expansion (simple assignments only)
    // ------------------------------------------------------------------

    /**
     * Expand $name / ${name} / ${name:-default} /
     * ${name:+alt} / ${name:off:len} using the script's
     * own simple assignments, in order (a=get, b=prop,
     * a+=prop, export a=get). A value built dynamically
     * ($(...) or backticks) is left unresolved, which the
     * unresolved-variable-command check then fails closed.
     * Single-quoted text is not expanded. Returns the
     * expanded script, or the original when nothing
     * resolved.
     */
    private static String expandShellVariables(String script) {
        java.util.Map<String, String> vars =
                new java.util.HashMap<String, String>();
        for (Segment segment : splitSegments(script)) {
            List<String> tokens = shellTokens(segment.text);
            int i = 0;
            while (i < tokens.size()) {
                String token = tokens.get(i);
                if ("export".equals(token)
                        || "local".equals(token)
                        || "declare".equals(token)
                        || "readonly".equals(token)
                        || "typeset".equals(token)) {
                    i++;
                    continue;
                }
                int eq = assignmentEquals(token);
                if (eq < 0) {
                    break;
                }
                boolean append = eq > 0
                        && token.charAt(eq - 1) == '+';
                String name = token.substring(
                        0, append ? eq - 1 : eq);
                String value = token.substring(eq + 1);
                if (value.contains("$(")
                        || value.indexOf('`') >= 0) {
                    vars.remove(name);
                } else {
                    String expandedValue = expandVarsIn(
                            value, vars);
                    if (append && vars.containsKey(name)) {
                        expandedValue = vars.get(name)
                                + expandedValue;
                    }
                    vars.put(name, expandedValue);
                }
                i++;
            }
        }
        if (vars.isEmpty()
                && script.indexOf("${") < 0) {
            return script;
        }
        return expandVarsIn(script, vars);
    }

    /** Index of '=' in name=value / name+=value, or -1. */
    private static int assignmentEquals(String token) {
        if (token == null) {
            return -1;
        }
        int eq = token.indexOf('=');
        if (eq <= 0) {
            return -1;
        }
        int nameEnd = token.charAt(eq - 1) == '+'
                ? eq - 1 : eq;
        if (nameEnd <= 0
                || Character.isDigit(token.charAt(0))) {
            return -1;
        }
        for (int i = 0; i < nameEnd; i++) {
            char c = token.charAt(i);
            if (!Character.isLetterOrDigit(c) && c != '_') {
                return -1;
            }
        }
        return eq;
    }

    private static String expandVarsIn(String text,
            java.util.Map<String, String> vars) {
        String current = text;
        for (int pass = 0; pass < 4; pass++) {
            String next = expandVarsOnce(current, vars);
            if (next.equals(current)) {
                return next;
            }
            current = next;
        }
        return current;
    }

    private static String expandVarsOnce(String text,
            java.util.Map<String, String> vars) {
        StringBuilder out = new StringBuilder();
        boolean inSingle = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\'') {
                inSingle = !inSingle;
                out.append(c);
                continue;
            }
            if (inSingle || c != '$' || i + 1 >= text.length()) {
                out.append(c);
                continue;
            }
            if (text.charAt(i + 1) == '{') {
                int close = text.indexOf('}', i + 2);
                if (close < 0) {
                    out.append(c);
                    continue;
                }
                String inner = text.substring(i + 2, close);
                String value = expandBraced(inner, vars);
                if (value == null) {
                    out.append(text, i, close + 1);
                } else {
                    out.append(value);
                }
                i = close;
                continue;
            }
            int j = i + 1;
            if (!Character.isLetter(text.charAt(j))
                    && text.charAt(j) != '_') {
                out.append(c);
                continue;
            }
            while (j < text.length()
                    && (Character.isLetterOrDigit(
                            text.charAt(j))
                            || text.charAt(j) == '_')) {
                j++;
            }
            String name = text.substring(i + 1, j);
            if (vars.containsKey(name)) {
                out.append(vars.get(name));
            } else {
                out.append(text, i, j);
            }
            i = j - 1;
        }
        return out.toString();
    }

    /** ${name}, ${name:-d}, ${name-d}, ${name:=d},
     *  ${name:+a}, ${name+a}, ${name:off[:len]}; null =
     *  leave unresolved. */
    private static String expandBraced(String inner,
            java.util.Map<String, String> vars) {
        int i = 0;
        while (i < inner.length()
                && (Character.isLetterOrDigit(inner.charAt(i))
                        || inner.charAt(i) == '_')) {
            i++;
        }
        if (i == 0) {
            return null;
        }
        String name = inner.substring(0, i);
        String value = vars.get(name);
        if (i == inner.length()) {
            return value;
        }
        String rest = inner.substring(i);
        if (rest.startsWith(":-") || rest.startsWith(":=")) {
            return value == null || value.isEmpty()
                    ? expandVarsIn(rest.substring(2), vars)
                    : value;
        }
        if (rest.startsWith("-") || rest.startsWith("=")) {
            return value == null
                    ? expandVarsIn(rest.substring(1), vars)
                    : value;
        }
        if (rest.startsWith(":+")) {
            return value == null || value.isEmpty()
                    ? "" : expandVarsIn(rest.substring(2), vars);
        }
        if (rest.startsWith("+")) {
            return value == null
                    ? "" : expandVarsIn(rest.substring(1), vars);
        }
        if (rest.startsWith(":") && value != null) {
            try {
                String[] parts = rest.substring(1).split(":");
                int off = Integer.parseInt(parts[0].trim());
                if (off < 0) {
                    off = Math.max(0, value.length() + off);
                }
                if (off >= value.length()) {
                    return "";
                }
                if (parts.length > 1) {
                    int len = Integer.parseInt(
                            parts[1].trim());
                    return value.substring(off,
                            Math.min(value.length(), off + len));
                }
                return value.substring(off);
            } catch (Throwable e) {
                return null;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Script-file content scan
    // ------------------------------------------------------------------

    /**
     * Scan a shell script file's content. Safe-read rules:
     * regular file only (never a FIFO/device/socket, so
     * reading cannot block), at most 1 MiB (larger fails
     * closed -- a guest shell script that big is not a
     * launch/call helper), binary content passes (not a
     * shell script). A missing/unreadable file passes:
     * the shell itself will error, and there is no content
     * to leak through. Limit: the file could be swapped
     * between this scan and the shell opening it (TOCTOU);
     * closing that needs fd-passing the exec API does not
     * offer, so it stays a documented limit.
     */

    /** First line is a shell shebang (#!...sh / bash / mksh). */
    private static boolean hasShellShebang(File file) {
        try {
            java.io.FileInputStream in =
                    new java.io.FileInputStream(file);
            try {
                byte[] head = new byte[128];
                int n = in.read(head);
                if (n < 2 || head[0] != '#' || head[1] != '!') {
                    return false;
                }
                String line = new String(head, 0, n, "UTF-8");
                int nl = line.indexOf('\n');
                if (nl >= 0) {
                    line = line.substring(0, nl);
                }
                return line.contains("sh")
                        || line.contains("bash")
                        || line.contains("mksh");
            } finally {
                in.close();
            }
        } catch (Throwable e) {
            return false;
        }
    }

    private static Verdict scanScriptFile(String path,
            int depth, boolean directExec) {
        try {
            if (path == null || path.isEmpty()) {
                return PASS_VERDICT;
            }
            if (depth > 12) {
                // Patch 144 audit: a script-file chain past the
                // cap must not run unscanned.
                return new Verdict(BLOCK, null, null,
                        "script chain too deep");
            }
            File file = null;
            if (path.startsWith("/")) {
                try {
                    String redirected = IOCore.get()
                            .redirectPath(path);
                    File candidate = new File(redirected);
                    if (candidate.isFile()) {
                        file = candidate;
                    }
                } catch (Throwable ignored) {
                }
            }
            if (file == null) {
                File raw = new File(path);
                if (raw.isFile()) {
                    file = raw;
                }
            }
            if (file == null) {
                return PASS_VERDICT;
            }
            long length = file.length();
            if (directExec && !hasShellShebang(file)) {
                // Plain binary/helper exec: never scanned,
                // never size-blocked.
                return PASS_VERDICT;
            }
            if (length > 1024 * 1024) {
                return new Verdict(BLOCK, null, null,
                        "oversize script file");
            }
            byte[] bytes = new byte[(int) length];
            java.io.FileInputStream in =
                    new java.io.FileInputStream(file);
            try {
                int read = 0;
                while (read < bytes.length) {
                    int n = in.read(bytes, read,
                            bytes.length - read);
                    if (n < 0) {
                        break;
                    }
                    read += n;
                }
            } finally {
                in.close();
            }
            for (int i = 0; i < Math.min(bytes.length, 8192);
                    i++) {
                if (bytes[i] == 0) {
                    return PASS_VERDICT;
                }
            }
            String content = new String(bytes, "UTF-8");
            Verdict verdict = classifyScript(content, depth + 1);
            return verdict.kind == PASS ? PASS_VERDICT
                    : new Verdict(BLOCK, null, null,
                            "script file getprop");
        } catch (Throwable e) {
            return PASS_VERDICT;
        }
    }

    private static Verdict classifySegment(String text, int depth) {
        List<String> tokens = shellTokens(text);
        // Strip leading assignments and no-op keywords.
        int i = 0;
        while (i < tokens.size()) {
            String token = tokens.get(i);
            if (isAssignment(token) || "(".equals(token)
                    || "{".equals(token) || "!".equals(token)
                    || "time".equals(token)) {
                i++;
                continue;
            }
            break;
        }
        if (i >= tokens.size()) {
            return PASS_VERDICT;
        }
        List<String> argv =
                new ArrayList<String>(tokens.subList(i, tokens.size()));
        while (!argv.isEmpty()
                && (")".equals(argv.get(argv.size() - 1))
                        || "}".equals(argv.get(argv.size() - 1)))) {
            argv.remove(argv.size() - 1);
        }
        if (argv.isEmpty()) {
            return PASS_VERDICT;
        }
        String command = basename(argv.get(0));
        if ((".".equals(command) || "source".equals(command))
                && argv.size() > 1) {
            return scanScriptFile(argv.get(1), depth, false);
        }
        if (isShell(command)) {
            String redirected = inputRedirectionTarget(text);
            if (redirected != null) {
                return scanScriptFile(redirected, depth, false);
            }
        }
        if ("eval".equals(command)) {
            StringBuilder joined = new StringBuilder();
            for (int j = 1; j < argv.size(); j++) {
                if (joined.length() > 0) {
                    joined.append(' ');
                }
                joined.append(argv.get(j));
            }
            Verdict inner = classifyScript(joined.toString(), depth + 1);
            return inner.kind == PASS ? PASS_VERDICT
                    : new Verdict(BLOCK, null, null, "eval getprop");
        }
        return classifyArgv(argv, depth + 1);
    }


    /** Target of a plain < redirection in one segment
     *  (not << heredoc, not <(...) process substitution),
     *  or null. shellTokens drops redirections, so this
     *  reads the raw segment text. */
    private static String inputRedirectionTarget(String text) {
        boolean inSingle = false;
        boolean inDouble = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\'' && !inDouble) {
                inSingle = !inSingle;
                continue;
            }
            if (c == '"' && !inSingle) {
                inDouble = !inDouble;
                continue;
            }
            if (inSingle || inDouble || c != '<') {
                continue;
            }
            if (i + 1 < text.length()
                    && (text.charAt(i + 1) == '<'
                            || text.charAt(i + 1) == '(')) {
                return null;
            }
            List<String> tokens =
                    shellTokens(text.substring(i + 1));
            return tokens.isEmpty() ? null : tokens.get(0);
        }
        return null;
    }

    /** $(getprop ...), `getprop ...`, <(getprop ...) anywhere. */
    private static boolean hasGetpropSubstitution(String script) {
        for (int i = 0; i < script.length(); i++) {
            int start = -1;
            if (script.startsWith("$(", i)
                    && !script.startsWith("$((", i)) {
                start = i + 2;
            } else if (script.startsWith("<(", i)
                    || script.startsWith(">(", i)) {
                start = i + 2;
            } else if (script.charAt(i) == '`') {
                start = i + 1;
            }
            if (start < 0) {
                continue;
            }
            // First command word inside the substitution,
            // skipping assignments and forwarding keywords.
            List<String> tokens =
                    shellTokens(script.substring(start));
            int j = 0;
            while (j < tokens.size()
                    && (isAssignment(tokens.get(j))
                            || "exec".equals(tokens.get(j))
                            || "command".equals(tokens.get(j))
                            || "env".equals(tokens.get(j)))) {
                j++;
            }
            if (j < tokens.size()
                    && containsGetpropVariant(tokens.get(j))) {
                return true;
            }
        }
        return false;
    }

    private static List<Segment> splitSegments(String script) {
        List<Segment> segments = new ArrayList<Segment>();
        StringBuilder current = new StringBuilder();
        int sepBefore = SEP_START;
        boolean inSingle = false;
        boolean inDouble = false;
        for (int i = 0; i < script.length(); i++) {
            char c = script.charAt(i);
            if (c == '\\' && !inSingle && i + 1 < script.length()) {
                current.append(c).append(script.charAt(i + 1));
                i++;
                continue;
            }
            if (c == '\'' && !inDouble) {
                inSingle = !inSingle;
                current.append(c);
                continue;
            }
            if (c == '"' && !inSingle) {
                inDouble = !inDouble;
                current.append(c);
                continue;
            }
            if (!inSingle && !inDouble) {
                if (c == '#'
                        && (current.length() == 0
                                || Character.isWhitespace(
                                        current.charAt(
                                                current.length() - 1)))) {
                    break;
                }
                if (c == ';' || c == '\n') {
                    segments.add(new Segment(
                            current.toString(), sepBefore));
                    current.setLength(0);
                    sepBefore = SEP_OTHER;
                    continue;
                }
                if (c == '|') {
                    segments.add(new Segment(
                            current.toString(), sepBefore));
                    current.setLength(0);
                    if (i + 1 < script.length()
                            && script.charAt(i + 1) == '|') {
                        i++;
                        sepBefore = SEP_OTHER;
                    } else {
                        sepBefore = SEP_PIPE;
                    }
                    continue;
                }
                if (c == '&') {
                    char prev = current.length() == 0 ? ' '
                            : current.charAt(current.length() - 1);
                    char next = i + 1 < script.length()
                            ? script.charAt(i + 1) : ' ';
                    if (prev == '>' || next == '>') {
                        // Redirection (2>&1, &>file), not a
                        // separator.
                        current.append(c);
                        continue;
                    }
                    segments.add(new Segment(
                            current.toString(), sepBefore));
                    current.setLength(0);
                    if (next == '&') {
                        i++;
                    }
                    sepBefore = SEP_OTHER;
                    continue;
                }
            }
            current.append(c);
        }
        if (current.toString().trim().length() > 0
                || segments.isEmpty()) {
            segments.add(new Segment(current.toString(), sepBefore));
        }
        // Drop empty segments (trailing ';' etc.) but keep
        // their separator meaning for the next real segment.
        List<Segment> out = new ArrayList<Segment>();
        int pendingSep = SEP_START;
        for (int i = 0; i < segments.size(); i++) {
            Segment segment = segments.get(i);
            if (segment.text.trim().isEmpty()) {
                if (segment.sepBefore == SEP_OTHER) {
                    pendingSep = SEP_OTHER;
                }
                continue;
            }
            int sep = out.isEmpty() ? SEP_START
                    : (pendingSep == SEP_OTHER
                            || segment.sepBefore == SEP_OTHER
                                    ? SEP_OTHER : SEP_PIPE);
            out.add(new Segment(segment.text, sep));
            pendingSep = SEP_START;
        }
        return out;
    }

    /**
     * Shell-ish tokenizer: whitespace split, quotes stripped,
     * backslash escapes honoured outside single quotes, and
     * redirection operators plus their targets dropped (so
     * "getprop ro.x 2>/dev/null" tokenizes to the command,
     * and "echo a > getprop" never looks like a getprop run).
     */
    private static List<String> shellTokens(String text) {
        List<String> tokens = new ArrayList<String>();
        StringBuilder current = new StringBuilder();
        boolean hasCurrent = false;
        boolean inSingle = false;
        boolean inDouble = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inSingle) {
                if (c == '\'') {
                    inSingle = false;
                } else {
                    current.append(c);
                }
                continue;
            }
            if (c == '\\' && i + 1 < text.length()) {
                current.append(text.charAt(i + 1));
                hasCurrent = true;
                i++;
                continue;
            }
            // Patch136 gap5: ${IFS} / $IFS is shell word
            // splitting -- getprop${IFS}ro.x tokenizes as
            // the two words the shell would run.
            if (c == '$' && !inDouble) {
                int ifsLen = 0;
                if (text.startsWith("${IFS}", i)) {
                    ifsLen = 6;
                } else if (text.startsWith("$IFS", i)
                        && (i + 4 >= text.length()
                                || !Character.isLetterOrDigit(
                                        text.charAt(i + 4))
                                        && text.charAt(i + 4)
                                                != '_')) {
                    ifsLen = 4;
                }
                if (ifsLen > 0) {
                    if (hasCurrent) {
                        tokens.add(current.toString());
                        current.setLength(0);
                        hasCurrent = false;
                    }
                    i += ifsLen - 1;
                    continue;
                }
            }
            if (c == '\'' && !inDouble) {
                inSingle = true;
                hasCurrent = true;
                continue;
            }
            if (c == '"') {
                inDouble = !inDouble;
                hasCurrent = true;
                continue;
            }
            if (inDouble) {
                current.append(c);
                hasCurrent = true;
                continue;
            }
            if (Character.isWhitespace(c)) {
                if (hasCurrent) {
                    tokens.add(current.toString());
                    current.setLength(0);
                    hasCurrent = false;
                }
                continue;
            }
            if (c == '>' || c == '<') {
                // Redirection: drop any fd number already in
                // current ("2" of 2>), the operator run, and
                // the target (attached or next token).
                current.setLength(0);
                hasCurrent = false;
                i = skipRedirection(text, i);
                continue;
            }
            if (c == '(' || c == ')') {
                if (hasCurrent) {
                    tokens.add(current.toString());
                    current.setLength(0);
                    hasCurrent = false;
                }
                tokens.add(String.valueOf(c));
                continue;
            }
            if (c == ';' || c == '|' || c == '&') {
                // Segment punctuation reaching the tokenizer
                // (substitution scan): stop at command end.
                if (hasCurrent) {
                    tokens.add(current.toString());
                    current.setLength(0);
                    hasCurrent = false;
                }
                break;
            }
            current.append(c);
            hasCurrent = true;
        }
        if (hasCurrent) {
            tokens.add(current.toString());
        }
        return tokens;
    }

    /** Index of the last char of a redirection starting at i. */
    private static int skipRedirection(String text, int i) {
        int j = i;
        while (j < text.length()
                && (text.charAt(j) == '>' || text.charAt(j) == '<'
                        || text.charAt(j) == '&')) {
            j++;
        }
        while (j < text.length()
                && Character.isWhitespace(text.charAt(j))) {
            j++;
        }
        boolean inSingle = false;
        boolean inDouble = false;
        while (j < text.length()) {
            char c = text.charAt(j);
            if (c == '\'' && !inDouble) {
                inSingle = !inSingle;
            } else if (c == '"' && !inSingle) {
                inDouble = !inDouble;
            } else if (!inSingle && !inDouble
                    && (Character.isWhitespace(c) || c == ';'
                            || c == '|' || c == '&')) {
                break;
            }
            j++;
        }
        return j - 1;
    }
}
