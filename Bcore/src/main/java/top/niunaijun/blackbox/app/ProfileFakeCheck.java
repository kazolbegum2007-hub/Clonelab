package top.niunaijun.blackbox.app;

import android.content.Context;
import android.content.pm.PackageInfo;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.InputStreamReader;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.IOCore;
import top.niunaijun.blackbox.core.env.AppSystemEnv;

/**
 * Patch 54 — the "generate+modify shows in the profile" check.
 *
 * Problem (Diagnostics #29): Patch 53's fakes were REGISTERED
 * (IOCore.addRedirect PROFILE lines, "cpus=8 files=40 skipped=0")
 * but the export never SHOWED the generated values — Machat
 * never read those files and never queried webview/vending/gms
 * in that startup-only window, so the fakes were unproven. The
 * core_siblings defect was worse: the install summary claimed
 * success while the file was absent (16x ENOENT).
 *
 * This check runs in the CLONE process at clone start, right
 * after fakeProcIdentityFiles, and proves the fakes by USE:
 * it resolves each redirected path through IOCore.redirectPath
 * (the same rule table the native GOT hook reads) and reads
 * the fake file, and it queries getPackageInfo through the
 * same decision chain the IPackageManagerProxy hook uses
 * (virtual PM, then known fakes, then host-visible, then the
 * Patch 54 generic fake). The GENERATED values — not the
 * install summaries — are written to the per-user file
 * filesDir/diagnostics/profile-fake-check-&lt;userId&gt;.txt,
 * which LogsActivity exports as the "PROFILE FAKE CHECK"
 * section.
 *
 * Why resolve-then-read instead of opening the original path:
 * Patch 60: Java IO does NOT bypass the native GOT hooks — OsStub
 * rewrites libcore Os path args through IOCore.redirectPath(), so a
 * plain Java open of /proc/meminfo goes through the same rule table
 * as native. Resolving through IOCore.redirectPath and reading the
 * fake file shows exactly the content a native open returns through
 * the redirect — and LiveTrace's NATIVE-REDIRECTED lines prove
 * native opens hit the same rules. A missing redirect reads SKIPPED
 * (never conjured). Patch 59: an unreadable fake reads FAIL only when
 * an EXACT redirect exists for the path (IOCore.hasRedirect) —
 * a prefix-resolved path with no exact redirect means the loop
 * legitimately skipped the file, which reads SKIPPED.
 *
 * Read-only and fail-open: every check is try/caught on its
 * own, runAndWrite never throws, and a failed check is a
 * SKIPPED/FAIL line in the file — never a broken clone start.
 */
public final class ProfileFakeCheck {
    /** File name is "profile-fake-check-" + userId + ".txt", next to hook-health-<userId>.txt. */
    public static final String FILE_PREFIX = "profile-fake-check-";
    public static final String FILE_SUFFIX = ".txt";

    /** Redirected files to read back (one CPU's files stand for the group). */
    private static final String[] FILE_CHECKS = {
        "/proc/cpuinfo",
        "/proc/meminfo",
        "/proc/version",
        "/proc/net/tcp",
        "/system/build.prop",
        "/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq",
        "/sys/devices/system/cpu/cpu0/topology/core_siblings",
        // Patch 58: the app opens core_siblings_list, not the mask
        // (#33) — the list file was never created, so it must be
        // proven here too (expected content: "0" for cpu0).
        "/sys/devices/system/cpu/cpu0/topology/core_siblings_list",
        "/sys/devices/system/cpu/cpu0/topology/physical_package_id",
        // Patch 112: global topology files read REAL in audit #14.
        "/sys/devices/system/cpu/present",
        "/sys/devices/system/cpu/possible",
        "/sys/devices/system/cpu/kernel_max",
    };

    /** Packages to query (own package is checked separately, flags 0 and 64). */
    private static final String[] PACKAGE_CHECKS = {
        FakeSystemPackages.WEBVIEW_PACKAGE,
        FakeSystemPackages.VENDING_PACKAGE,
        FakeSystemPackages.GMS_PACKAGE,
        // Patch 73: two representative common-packages entries, so
        // the self-check proves the list-gated generic fake works
        // (not just the P53 fakes above).
        "com.android.chrome",
        "com.whatsapp",
    };

    /** GET_SIGNATURES — the flag whose miss made #29's own package flip PROFILE/EMPTY/REAL. */
    private static final int FLAG_GET_SIGNATURES = 64;

    private ProfileFakeCheck() {
    }

    /** File Diagnostics reads: filesDir/diagnostics/profile-fake-check-&lt;userId&gt;.txt. */
    public static File checkFile(Context ctx, int userId) {
        try {
            if (ctx == null) {
                return null;
            }
            return new File(new File(ctx.getFilesDir(), "diagnostics"),
                    FILE_PREFIX + userId + FILE_SUFFIX);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Same, from the BlackBox context (clone processes). */
    public static File checkFile(int userId) {
        try {
            return checkFile(BlackBoxCore.getContext(), userId);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Runs every check and overwrites the per-user file with the
     * results. Called from BActivityThread.handleBindApplication
     * right after fakeProcIdentityFiles. Never throws.
     */
    public static void runAndWrite(int userId, String ownPackage) {
        try {
            StringBuilder out = new StringBuilder();
            out.append("=== PROFILE FAKE CHECK — User ").append(userId).append(" ===\n");
            out.append("Patch 54 self-check, run in the clone process at clone start. ")
                    .append("Each line shows the GENERATED fake value that a reader of that path/package gets — ")
                    .append("not the install summary. PROFILE = profile fake, REAL = no redirect installed so the real file is served, SKIPPED = absent file / no record, ")
                    .append("FAIL = an installed fake file could not be read, REAL = host fall-through (would leak). ")
                    .append("Patch 60: Java IO does NOT bypass the native GOT hook — OsStub sends it through the ")
                    .append("same rule table as native, so file values are read by resolving the ")
                    .append("redirect (IOCore.redirectPath — the same rule table the native hook uses) and ")
                    .append("reading the fake file; native opens hitting the same rules log NATIVE-REDIRECTED ")
                    .append("in LiveTrace.\n");
            for (String path : FILE_CHECKS) {
                checkFilePath(out, path);
            }
            for (String pkg : PACKAGE_CHECKS) {
                checkPackage(out, pkg, userId, 0);
            }
            if (ownPackage != null && !ownPackage.isEmpty()) {
                checkPackage(out, ownPackage, userId, 0);
                checkPackage(out, ownPackage, userId, FLAG_GET_SIGNATURES);
            } else {
                out.append("SKIPPED | getPackageInfo (own package) | no package name at clone start\n");
            }
            File file = checkFile(userId);
            if (file == null) {
                return;
            }
            File parent = file.getParentFile();
            if (parent != null) {
                parent.mkdirs();
            }
            FileWriter writer = new FileWriter(file, false);
            try {
                writer.write(out.toString());
            } finally {
                writer.close();
            }
        } catch (Throwable ignored) {
            // Never throw out of the self-check path.
        }
    }

    /** One redirected file: resolve, read the fake, log its value line. */
    private static void checkFilePath(StringBuilder out, String path) {
        try {
            String resolved;
            try {
                resolved = IOCore.get().redirectPath(path);
            } catch (Throwable ignored) {
                resolved = null;
            }
            if (resolved == null || resolved.equals(path)) {
                // Patch 125: no redirect means a reader gets the
                // real file, so the honest label is REAL. The
                // prefix matched absent file case below stays
                // SKIPPED because nothing real is served there.
                out.append("REAL | ").append(path).append(" | no redirect installed, real file served\n");
                return;
            }
            // Patch 59: a prefix rule can resolve a path the loop
            // legitimately skipped (real file absent on this phone)
            // — the sibling's rule prefix-matches, so redirectPath
            // returns a fake path for a file that was never created.
            // That is a SKIP, not a FAIL: only an EXACT redirect
            // means the loop installed THIS file, so only then is
            // an unreadable fake a real defect. (#34/#35's _list
            // FAIL was this shape — the two-pass fix in
            // redirectCpuFreqFiles now installs the file, but a
            // genuinely absent file must still read SKIPPED.)
            boolean exact;
            try {
                exact = IOCore.get().hasRedirect(path);
            } catch (Throwable ignored) {
                exact = false;
            }
            if (!exact) {
                out.append("SKIPPED | ").append(path)
                        .append(" | no redirect installed for this file (real file absent or install skipped)\n");
                return;
            }
            String content = readSmallFile(new File(resolved));
            if (content == null || content.isEmpty()) {
                out.append("FAIL | ").append(path).append(" | fake file unreadable: ")
                        .append(resolved).append("\n");
                return;
            }
            out.append("PROFILE | ").append(path).append(" | ")
                    .append(valueLine(path, content)).append("\n");
        } catch (Throwable e) {
            out.append("SKIPPED | ").append(path).append(" | check failed: ").append(e).append("\n");
        }
    }

    /** The most informative line of a fake file's content. */
    private static String valueLine(String path, String content) {
        try {
            String[] lines = content.split("\n", -1);
            if ("/proc/cpuinfo".equals(path)) {
                for (String line : lines) {
                    if (line.startsWith("Hardware")) {
                        return trim(line);
                    }
                }
            }
            if ("/proc/meminfo".equals(path)) {
                for (String line : lines) {
                    if (line.startsWith("MemTotal:")) {
                        return trim(line);
                    }
                }
            }
            if ("/system/build.prop".equals(path)) {
                for (String line : lines) {
                    if (line.startsWith("ro.build.fingerprint=")) {
                        return trim(line);
                    }
                }
            }
            if ("/proc/net/tcp".equals(path)) {
                // Line 0 is the header ("sl local_address ...") —
                // the first data line is the generated entry.
                if (lines.length > 1 && !lines[1].trim().isEmpty()) {
                    return trim(lines[1]);
                }
            }
            for (String line : lines) {
                if (!line.trim().isEmpty()) {
                    return trim(line);
                }
            }
            return "(empty)";
        } catch (Throwable ignored) {
            return "(unreadable)";
        }
    }

    private static String trim(String line) {
        if (line == null) {
            return "(empty)";
        }
        String t = line.trim();
        if (t.length() > 160) {
            t = t.substring(0, 160);
        }
        return t;
    }

    /** One package: the hook's decision chain, logged with its source.
     * Patch 90: mirrors the hook's WebView exemption FIRST — the hook
     * returns the REAL host record for WebView before consulting the
     * virtual PM, so this check must report REAL for WebView before
     * the virtual-record / fake branches below (a virtual record
     * exists for WebView once Patch 90's per-user pre-install runs,
     * but the hook does not return it). */
    private static void checkPackage(StringBuilder out, String packageName, int userId, int flag) {
        String label = "getPackageInfo " + packageName + " flags=" + flag;
        if (AppSystemEnv.isWebViewPackage(packageName)) {
            out.append("REAL | ").append(label)
                    .append(" | host fall-through (Patch 90: WebView is never faked)\n");
            return;
        }
        try {
            PackageInfo virtual = null;
            try {
                virtual = BlackBoxCore.getBPackageManager().getPackageInfo(packageName, flag, userId);
            } catch (Throwable ignored) {
                virtual = null;
            }
            if (virtual == null && flag != 0) {
                // Same flag-0 retry as the hook (Patch 54).
                try {
                    virtual = BlackBoxCore.getBPackageManager().getPackageInfo(packageName, 0, userId);
                } catch (Throwable ignored) {
                    virtual = null;
                }
                if (virtual != null) {
                    appendPackage(out, label, virtual, "virtual record (flag-0 retry)");
                    return;
                }
            }
            if (virtual != null) {
                appendPackage(out, label, virtual, "virtual record");
                return;
            }
            PackageInfo fake = FakeSystemPackages.getFakePackageInfo(packageName);
            if (fake != null) {
                appendPackage(out, label, fake, "profile fake");
                return;
            }
            boolean hostVisible = false;
            try {
                hostVisible = AppSystemEnv.isHostVisiblePackage(packageName);
            } catch (Throwable ignored) {
                hostVisible = false;
            }
            if (hostVisible) {
                out.append("REAL | ").append(label)
                        .append(" | host fall-through (not invoked by this check)\n");
                return;
            }
            PackageInfo generic = null;
            // Patch 73: same list gate as the hook — the generic
            // fake is only an expected value for a listed common
            // package. An unlisted package answers null here too,
            // exactly as the hook does; the self-check must mirror
            // the hook, not the old P54 catch-all.
            if (FakeSystemPackages.isCommonPackage(packageName)) {
                generic = FakeSystemPackages.getGenericFakePackageInfo(packageName);
            }
            if (generic != null) {
                appendPackage(out, label, generic, "generic fake (common-packages list)");
                return;
            }
            out.append("EMPTY | ").append(label).append(" | null (not in the common-packages list — expected after Patch 73)\n");
        } catch (Throwable e) {
            out.append("SKIPPED | ").append(label).append(" | check failed: ").append(e).append("\n");
        }
    }

    private static void appendPackage(StringBuilder out, String label,
            PackageInfo info, String kind) {
        out.append("PROFILE | ").append(label)
                .append(" | versionName=").append(info.versionName)
                .append(" versionCode=").append(info.versionCode)
                .append(" (").append(kind).append(")\n");
    }

    /** Reads a small file as text, or null when it cannot be read. Bounded at 64 KB. */
    private static String readSmallFile(File file) {
        BufferedReader reader = null;
        try {
            StringBuilder sb = new StringBuilder();
            reader = new BufferedReader(new InputStreamReader(
                    new FileInputStream(file), "UTF-8"));
            char[] buf = new char[4096];
            int n;
            while ((n = reader.read(buf)) != -1) {
                sb.append(buf, 0, n);
                if (sb.length() > 65536) {
                    return null;
                }
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }
}
