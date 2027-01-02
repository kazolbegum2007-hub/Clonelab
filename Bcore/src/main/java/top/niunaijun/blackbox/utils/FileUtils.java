package top.niunaijun.blackbox.utils;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Parcel;
import android.system.Os;
import android.text.TextUtils;

import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.channels.ReadableByteChannel;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class FileUtils {

    public static int count(File file) {
        if (!file.exists()) {
            return -1;
        }
        if (file.isFile()) {
            return 1;
        }
        if (file.isDirectory()) {
            String[] fs = file.list();
            return fs == null ? 0 : fs.length;
        }
        return 0;
    }

    public static String getFilenameExt(String filename) {
        int dotPos = filename.lastIndexOf('.');
        if (dotPos == -1) {
            return "";
        }
        return filename.substring(dotPos + 1);
    }

    public static File changeExt(File f, String targetExt) {
        String outPath = f.getAbsolutePath();
        if (!getFilenameExt(outPath).equals(targetExt)) {
            int dotPos = outPath.lastIndexOf(".");
            if (dotPos > 0) {
                outPath = outPath.substring(0, dotPos + 1) + targetExt;
            } else {
                outPath = outPath + "." + targetExt;
            }
            return new File(outPath);
        }
        return f;
    }

    public static boolean renameTo(File origFile, File newFile) {
        return origFile.renameTo(newFile);
    }

    public static String readToString(String fileName) throws IOException {
        InputStream is = new FileInputStream(fileName);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        int i;
        while ((i = is.read()) != -1) {
            baos.write(i);
        }
        return baos.toString();
    }

    public static Parcel readToParcel(File file) throws IOException {
        Parcel in = Parcel.obtain();
        byte[] bytes = toByteArray(file);
        in.unmarshall(bytes, 0, bytes.length);
        in.setDataPosition(0);
        return in;
    }

    /**
     * @param path
     * @param mode {@link FileMode}
     */
    public static void chmod(String path, int mode) throws Exception {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            try {
                Os.chmod(path, mode);
                return;
            } catch (Exception e) {
                // ignore
            }
        }

        File file = new File(path);
        String cmd = "chmod ";
        if (file.isDirectory()) {
            cmd += " -R ";
        }
        String cmode = String.format("%o", mode);
        Runtime.getRuntime().exec(cmd + cmode + " " + path).waitFor();
    }

    public static void createSymlink(String oldPath, String newPath) throws Exception {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            try {
                Os.link(oldPath, newPath);
                return;
            } catch (Throwable e) {
                //ignore
            }
        }
        Runtime.getRuntime().exec("ln -s " + oldPath + " " + newPath).waitFor();
    }

    public static boolean isSymlink(File file) throws IOException {
        if (file == null)
            throw new NullPointerException("File must not be null");
        File canon;
        if (file.getParent() == null) {
            canon = file;
        } else {
            File canonDir = file.getParentFile().getCanonicalFile();
            canon = new File(canonDir, file.getName());
        }
        return !canon.getCanonicalFile().equals(canon.getAbsoluteFile());
    }

    public static void writeParcelToFile(Parcel p, File file) throws IOException {
        FileOutputStream fos = new FileOutputStream(file);
        fos.write(p.marshall());
        fos.close();
    }

    public static void writeParcelToOutput(Parcel p, FileOutputStream fos) throws IOException {
        fos.write(p.marshall());
    }

    public static byte[] toByteArray(File file) throws IOException {
        FileInputStream fileInputStream = new FileInputStream(file);
        try {
            return toByteArray(fileInputStream);
        } finally {
            closeQuietly(fileInputStream);
        }
    }

    public static byte[] toByteArray(InputStream inStream) throws IOException {
        ByteArrayOutputStream swapStream = new ByteArrayOutputStream();
        byte[] buff = new byte[100];
        int rc;
        while ((rc = inStream.read(buff, 0, 100)) > 0) {
            swapStream.write(buff, 0, rc);
        }
        return swapStream.toByteArray();
    }

    public static int deleteDir(File dir) {
        int count = 0;
        if (dir.isDirectory()) {
            boolean link = false;
            try {
                link = isSymlink(dir);
            } catch (Exception e) {
                // Patch231: unknown link state must not
                // descend into a possible symlink target.
                return 0;
            }
            if (!link) {
                String[] children = dir.list();
                if (children == null) {
                    // 部分应用（如微信的 Flutter 缓存目录）会创建去掉读权限的目录，
                    // list() 因 EACCES 返回 null；补回所有者 rwx 后重试一次，
                    // 仍失败则放弃该层内容，仅尝试删除目录本身
                    dir.setReadable(true, true);
                    dir.setWritable(true, true);
                    dir.setExecutable(true, true);
                    children = dir.list();
                }
                if (children != null) {
                    for (String file : children) {
                        count += deleteDir(new File(dir, file));
                    }
                }
            }
        }
        if (dir.delete()) {
            count++;
        }
        return count;
    }

    public static int deleteDir(String dir) {
        return deleteDir(new File(dir));
    }

    /**
     * Patch 162/223/224/225: legacy WebView folders in the
     * HOST data dir (app_webview_&lt;uid&gt;:&lt;pkg&gt;:* and
     * cache/webview_&lt;uid&gt;:&lt;pkg&gt;:*). Chromium can still
     * write there through a split path (an unhooked
     * relocation, or the /data/data/&lt;host&gt; spelling), while
     * the redirected path reads the virtual folder: login
     * storage then splits across both trees. Patch224 only
     * migrated Default/Cookies + Local Storage/leveldb and
     * only into a zero-size destination, but Chromium
     * pre-creates an empty-schema Cookies DB (schema + meta
     * row, zero cookie rows, size &gt; 0) and LevelDB
     * scaffolding in the virtual tree, so the guard skipped
     * the migration and the sweep then deleted the legacy
     * login on every start.
     *
     * Patch225 merge rules, per legacy root, whole tree:
     * absent/empty virtual file: copy. SQLite DB (Cookies,
     * Network/Cookies, QuotaManager, ...; main + -journal/
     * -wal/-shm as one set): replace only an empty-schema
     * virtual (zero rows outside meta) with a legacy DB
     * that has rows; both-with-rows or unreadable is a
     * conflict. LevelDB dir (Local/Session Storage,
     * IndexedDB/*.leveldb; CURRENT+MANIFEST unit): replace
     * only empty scaffolding (no .ldb/.sst, tiny .log) with
     * a legacy unit that has data; both-with-data is a
     * conflict. Regular file: identical content is merged;
     * otherwise last-writer-wins by mtime (the split write
     * is the newer truth); equal mtime is a conflict.
     * A legacy root is deleted ONLY when every entry was
     * copied, replaced, identical or superseded; any
     * conflict/failure keeps the whole legacy root for the
     * next start and is marked Patch225.LegacyKept with
     * names/sizes only (never values). Copies are staged
     * to a temp sibling and renamed, verified by size.
     * Strict prefix match on direct children only,
     * canonical-parent guard, symlinks never followed;
     * the host's own folders and other clones' suffixes
     * are never touched. Callers must guarantee no process
     * of this clone is running (BProcessManagerService
     * gates the start path; removal kills first).
     * Returns legacy roots removed. Never throws.
     */
    public static int deleteLegacyHostWebViewDirs(File hostDataDir,
            int userId, String packageName) {
        return legacyHostWebView225(hostDataDir, userId,
                packageName, true);
    }

    /**
     * Patch225: clear-data / uninstall variant. Deletes the
     * legacy roots WITHOUT merging: migrating here (the
     * Patch223 behaviour, via the shared entry point) put
     * the just-cleared login straight back into the fresh
     * virtual dir. Caller kills the clone first.
     */
    public static int deleteLegacyHostWebViewDirsForRemoval225(
            File hostDataDir, int userId, String packageName) {
        return legacyHostWebView225(hostDataDir, userId,
                packageName, false);
    }

    private static int legacyHostWebView225(File hostDataDir,
            int userId, String packageName, boolean merge225) {
        int removed = 0;
        try {
            if (hostDataDir == null || userId < 0
                    || packageName == null || packageName.isEmpty()
                    || packageName.contains("/")
                    || packageName.contains(":")
                    || packageName.contains("..")) {
                return 0;
            }
            String suffix = userId + ":" + packageName + ":";
            if (!merge225) {
                removed += deletePrefixedChildren(hostDataDir,
                        "app_webview_" + suffix);
                removed += deletePrefixedChildren(
                        new File(hostDataDir, "cache"),
                        "webview_" + suffix);
                mark225("Patch225.LegacyRemoved", "BY_DESIGN",
                        "roots=" + removed + " merge=0");
                return removed;
            }
            File virtualBase225 = new File(hostDataDir,
                    "blackbox/data/user/" + userId + "/"
                            + packageName);
            removed += mergeLegacyRoots225(hostDataDir,
                    virtualBase225, "app_webview_" + suffix);
            removed += mergeLegacyRoots225(
                    new File(hostDataDir, "cache"),
                    new File(virtualBase225, "cache"),
                    "webview_" + suffix);
        } catch (Throwable ignored) {
        }
        return removed;
    }

    /** Export-visible marker; detail is names/sizes only. */
    private static void mark225(String api225, String source225,
            String detail225) {
        try {
            android.util.Log.i(api225, detail225);
        } catch (Throwable ignored225) {
        }
        try {
            top.niunaijun.blackbox.app.HookAudit.recordPine(
                    api225, source225, detail225);
        } catch (Throwable ignored225) {
        }
    }

    private static int mergeLegacyRoots225(File parent225,
            File virtualParent225, String prefix225) {
        int removed225 = 0;
        try {
            if (parent225 == null || !parent225.isDirectory()
                    || isSymlink(parent225)) {
                return 0;
            }
            String parentCanonical225 =
                    parent225.getCanonicalPath();
            String[] children225 = parent225.list();
            if (children225 == null) {
                return 0;
            }
            java.util.Arrays.sort(children225);
            for (String name225 : children225) {
              try {
                if (name225 == null
                        || !name225.startsWith(prefix225)
                        || name225.contains("/")) {
                    continue;
                }
                File legacy225 = new File(parent225, name225);
                File childParent225 = legacy225.getCanonicalFile()
                        .getParentFile();
                if (childParent225 == null
                        || !parentCanonical225.equals(
                                childParent225
                                        .getCanonicalPath())) {
                    // Symlink out of the host dir: content was
                    // never merged, so never delete it here.
                    mark225("Patch225.LegacyKept", "BY_DESIGN",
                            name225 + " reason=symlink size="
                                    + dirSize223(legacy225));
                    continue;
                }
                if (!legacy225.isDirectory()
                        || isSymlink(legacy225)) {
                    mark225("Patch225.LegacyKept", "BY_DESIGN",
                            name225 + " reason=notDir");
                    continue;
                }
                File virtual225 =
                        new File(virtualParent225, name225);
                if (legacy225.getCanonicalPath().equals(
                        virtual225.getCanonicalPath())) {
                    mark225("Patch225.LegacyKept", "BY_DESIGN",
                            name225 + " reason=samePath");
                    continue;
                }
                long legacyBytes225 = dirSize223(legacy225);
                long virtualBytes225 = dirSize223(virtual225);
                MergeState225 state225 = new MergeState225();
                boolean merged225 = mergeTree225(legacy225,
                        virtual225, name225, state225);
                String detail225 = name225
                        + " legacy=" + legacyBytes225
                        + " virtual=" + virtualBytes225
                        + " copied=" + state225.copied
                        + " replaced=" + state225.replaced
                        + " identical=" + state225.identical
                        + " superseded=" + state225.superseded
                        + " conflicts=" + state225.conflicts
                        + (state225.conflictNames.length() > 0
                                ? " conflictNames="
                                        + state225.conflictNames
                                : "");
                if (merged225 && state225.conflicts == 0) {
                    deleteDir(legacy225);
                    if (!legacy225.exists()) {
                        removed225++;
                        mark225("Patch225.LegacyMerged",
                                "BY_DESIGN", detail225);
                    } else {
                        mark225("Patch225.LegacyKept",
                                "BY_DESIGN",
                                detail225 + " reason=deleteFailed");
                    }
                } else {
                    mark225("Patch225.LegacyKept", "BY_DESIGN",
                            detail225);
                }
              } catch (Throwable ignored231) {
                mark225("Patch225.LegacyKept", "BY_DESIGN",
                        name225 + " reason=error");
              }
            }
        } catch (Throwable ignored225) {
        }
        return removed225;
    }

    private static final class MergeState225 {
        int copied;
        int replaced;
        int identical;
        int superseded;
        int conflicts;
        final StringBuilder conflictNames = new StringBuilder();

        void conflict(String rel225, long srcSize225,
                long dstSize225) {
            conflicts++;
            if (conflictNames.length() < 220) {
                if (conflictNames.length() > 0) {
                    conflictNames.append(',');
                }
                conflictNames.append(rel225).append(':')
                        .append(srcSize225).append('/')
                        .append(dstSize225);
            }
        }
    }

    /** True when src is fully merged into dst. */
    private static boolean mergeTree225(File src225, File dst225,
            String rel225, MergeState225 state225) {
        try {
            if (isSymlink(src225) || isSymlink(dst225)) {
                // Patch226: never write through a virtual
                // symlink into host/other-clone storage.
                state225.conflict(rel225, dirSize223(src225),
                        dirSize223(dst225));
                return false;
            }
            if (src225.isDirectory()) {
                if (dst225.exists() && !dst225.isDirectory()) {
                    state225.conflict(rel225, dirSize223(src225),
                            dst225.length());
                    return false;
                }
                if (isLevelDbDir225(src225)) {
                    return mergeLevelDb225(src225, dst225,
                            rel225, state225);
                }
                if (!dst225.exists() && !dst225.mkdirs()
                        && !dst225.isDirectory()) {
                    state225.conflict(rel225, dirSize223(src225),
                            0);
                    return false;
                }
                File[] kids225 = src225.listFiles();
                if (kids225 == null) {
                    state225.conflict(rel225, dirSize223(src225),
                            dirSize223(dst225));
                    return false;
                }
                java.util.Arrays.sort(kids225,
                        new java.util.Comparator<File>() {
                            @Override
                            public int compare(File a225, File b225) {
                                return a225.getName().compareTo(
                                        b225.getName());
                            }
                        });
                boolean ok225 = true;
                for (File kid225 : kids225) {
                    String kidName225 = kid225.getName();
                    if (kidName225.startsWith(".tmp225-")
                            || kidName225.contains(
                                    ".tmp225-")) {
                        // Patch231: staged/probe leftover
                        // from a dead process, not profile
                        // data; never copy it into virtual.
                        state225.superseded++;
                        continue;
                    }
                    // SQLite companions travel with their main
                    // DB file (handled as one set below). An
                    // orphan companion (no legacy main file)
                    // is superseded, never copied beside the
                    // virtual DB where it could replay.
                    if (isSqliteCompanion225(kidName225)) {
                        // Patch229: companions travel with the
                        // main DB only when the main file really
                        // is SQLite. An empty/corrupt/non-DB main
                        // merges as a regular file (often
                        // superseded), so skipping its non-empty
                        // WAL/journal here would delete the only
                        // copy of those rows with the legacy root.
                        File main229 = new File(src225, kidName225
                                .substring(0, kidName225
                                        .lastIndexOf('-')));
                        if (main229.isFile()
                                && isSqliteDb225(main229)) {
                            if (kid225.exists()
                                    && (!kid225.isFile()
                                            || isSymlink(
                                                    kid225))) {
                                state225.conflict(rel225
                                        + "/" + kidName225,
                                        dirSize223(kid225),
                                        0);
                                ok225 = false;
                            }
                            continue;
                        }
                        if (kid225.isFile()
                                && !isSymlink(kid225)
                                && (kidName225.endsWith("-shm")
                                        || kid225.length() == 0)) {
                            // Patch227/228: -shm is volatile,
                            // empty orphan holds no rows;
                            // supersede, no conflict. A
                            // directory/symlink named like a
                            // companion is never superseded.
                            state225.superseded++;
                            continue;
                        }
                        // Patch226: orphan WAL/journal may
                        // hold newest rows; keep, never delete.
                        state225.conflict(rel225 + "/"
                                + kidName225, kid225.length(),
                                0);
                        ok225 = false;
                        continue;
                    }
                    if (!mergeTree225(kid225,
                            new File(dst225, kidName225),
                            rel225 + "/" + kidName225, state225)) {
                        ok225 = false;
                    }
                }
                return ok225;
            }
            if (!src225.isFile()) {
                // FIFO/socket/device: cannot merge, keep.
                state225.conflict(rel225, 0, dirSize223(dst225));
                return false;
            }
            if (dst225.exists() && dst225.isDirectory()) {
                state225.conflict(rel225, src225.length(),
                        dirSize223(dst225));
                return false;
            }
            if (isSqliteDb225(src225)) {
                return mergeSqliteSet225(src225, dst225,
                        rel225, state225);
            }
            // Patch231: never replace a DB main alone
            // while destination companions remain.
            if (isSqliteDb225(dst225)
                    || new File(dst225.getPath()
                            + "-wal").exists()
                    || new File(dst225.getPath()
                            + "-journal").exists()
                    || new File(dst225.getPath()
                            + "-shm").exists()) {
                state225.conflict(rel225, src225.length(),
                        dst225.length());
                return false;
            }
            return mergeRegularFile225(src225, dst225,
                    rel225, state225);
        } catch (Throwable ignored225) {
            state225.conflict(rel225, dirSize223(src225),
                    dirSize223(dst225));
            return false;
        }
    }

    private static boolean mergeRegularFile225(File src225,
            File dst225, String rel225, MergeState225 state225) {
        long srcSize225 = src225.length();
        if (!dst225.exists() || dst225.length() == 0) {
            if (srcSize225 == 0 && dst225.exists()) {
                state225.identical++;
                return true;
            }
            if (copyFileAtomic225(src225, dst225)) {
                state225.copied++;
                return true;
            }
            state225.conflict(rel225, srcSize225,
                    dst225.exists() ? dst225.length() : 0);
            return false;
        }
        if (srcSize225 == 0) {
            state225.superseded++;
            return true;
        }
        if (sameContent225(src225, dst225)) {
            state225.identical++;
            return true;
        }
        long srcTime225 = src225.lastModified();
        long dstTime225 = dst225.lastModified();
        if (srcTime225 > dstTime225) {
            // Split write is newer than the virtual copy.
            if (copyFileAtomic225(src225, dst225)) {
                state225.replaced++;
                return true;
            }
            state225.conflict(rel225, srcSize225,
                    dst225.length());
            return false;
        }
        if (dstTime225 > srcTime225) {
            state225.superseded++;
            return true;
        }
        state225.conflict(rel225, srcSize225, dst225.length());
        return false;
    }

    private static boolean isSqliteCompanion225(String name225) {
        return name225.endsWith("-journal")
                || name225.endsWith("-wal")
                || name225.endsWith("-shm");
    }

    private static boolean isSqliteDb225(File file225) {
        FileInputStream in225 = null;
        try {
            if (!file225.isFile() || file225.length() < 16
                    || isSqliteCompanion225(file225.getName())) {
                return false;
            }
            in225 = new FileInputStream(file225);
            byte[] head225 = new byte[16];
            int read225 = 0;
            while (read225 < 16) {
                int n231 = in225.read(head225, read225,
                        16 - read225);
                if (n231 <= 0) {
                    break;
                }
                read225 += n231;
            }
            return read225 == 16
                    && head225[15] == 0
                    && new String(head225, 0, 15, "UTF-8")
                            .equals("SQLite format 3");
        } catch (Throwable ignored225) {
            return false;
        } finally {
            closeQuietly(in225);
        }
    }

    /**
     * 1 = has rows outside meta, 0 = empty schema,
     * -1 = unreadable (never guessed). Counts only; no
     * row values are read into any log or marker.
     */
    private static int sqliteHasRows225(File db225) {
        int direct225 = sqliteHasRowsDirect225(db225, true);
        if (direct225 >= 0) {
            return direct225;
        }
        // Hot -journal/-wal from a crashed Chromium cannot
        // always be recovered read-only in place. Probe a
        // staged copy of the set instead; the originals are
        // never opened read-write.
        File probeDir225 = null;
        try {
            File parent225 = db225.getParentFile();
            if (parent225 == null) {
                return -1;
            }
            probeDir225 = new File(parent225,
                    ".tmp225-probe-" + System.nanoTime());
            if (!probeDir225.mkdirs()) {
                return -1;
            }
            File probeDb225 = new File(probeDir225,
                    db225.getName());
            if (!copyFileVerified225(db225, probeDb225)) {
                return -1;
            }
            String[] companions225 = {"-journal", "-wal",
                    "-shm"};
            for (String companion225 : companions225) {
                File comp225 = new File(parent225,
                        db225.getName() + companion225);
                if (comp225.isFile() && comp225.length() > 0
                        && !copyFileVerified225(comp225,
                                new File(probeDir225,
                                        db225.getName()
                                                + companion225))) {
                    return -1;
                }
            }
            return sqliteHasRowsDirect225(probeDb225, false);
        } catch (Throwable ignored225) {
            return -1;
        } finally {
            if (probeDir225 != null) {
                deleteDir(probeDir225);
            }
        }
    }

    private static int sqliteHasRowsDirect225(File db225,
            boolean readOnly225) {
        android.database.sqlite.SQLiteDatabase sql225 = null;
        Cursor cursor225 = null;
        try {
            sql225 = android.database.sqlite.SQLiteDatabase
                    .openDatabase(db225.getAbsolutePath(), null,
                            readOnly225
                                    ? android.database.sqlite
                                            .SQLiteDatabase
                                            .OPEN_READONLY
                                    : android.database.sqlite
                                            .SQLiteDatabase
                                            .OPEN_READWRITE);
            java.util.List<String> tables225 =
                    new java.util.ArrayList<String>();
            cursor225 = sql225.rawQuery(
                    "SELECT name FROM sqlite_master"
                            + " WHERE type='table'"
                            + " AND substr(name,1,7)"
                            + "<>'sqlite_'", null);
            while (cursor225.moveToNext()) {
                tables225.add(cursor225.getString(0));
            }
            cursor225.close();
            cursor225 = null;
            for (String table225 : tables225) {
                if (table225 == null) {
                    continue;
                }
                cursor225 = sql225.rawQuery(
                        "SELECT COUNT(*) FROM \""
                                + table225.replace("\"", "\"\"")
                                + "\"", null);
                long rows225 = cursor225.moveToFirst()
                        ? cursor225.getLong(0) : 0;
                if ("meta".equals(table225)
                        && rows225 <= 1) {
                    rows225 = 0;
                }
                cursor225.close();
                cursor225 = null;
                if (rows225 > 0) {
                    return 1;
                }
            }
            return 0;
        } catch (Throwable ignored225) {
            return -1;
        } finally {
            if (cursor225 != null) {
                try {
                    cursor225.close();
                } catch (Throwable ignored225) {
                }
            }
            if (sql225 != null) {
                try {
                    sql225.close();
                } catch (Throwable ignored225) {
                }
            }
        }
    }

    private static boolean mergeSqliteSet225(File src225,
            File dst225, String rel225, MergeState225 state225) {
        String[] companions225 = {"-journal", "-wal", "-shm"};
        try {
            for (String comp231 : companions225) {
                File sc231 = new File(src225.getPath()
                        + comp231);
                File dc231 = new File(dst225.getPath()
                        + comp231);
                if ((sc231.exists() && (!sc231.isFile()
                                || isSymlink(sc231)))
                        || (dc231.exists()
                                && (!dc231.isFile()
                                        || isSymlink(
                                                dc231)))) {
                    state225.conflict(rel225 + comp231,
                            dirSize223(sc231),
                            dirSize223(dc231));
                    return false;
                }
            }
        } catch (Throwable ignored231) {
            state225.conflict(rel225, src225.length(),
                    dst225.length());
            return false;
        }
        boolean dstUsable225 = dst225.exists()
                && dst225.length() > 0;
        if (dstUsable225 && sameContent225(src225, dst225)) {
            // Patch226: identical main alone is not enough;
            // WAL-only rows must not be deleted unmerged.
            for (String comp226 : companions225) {
                // Patch227: -shm is volatile shared memory,
                // never row data; differing -shm must not
                // block an otherwise identical set forever.
                if ("-shm".equals(comp226)) {
                    continue;
                }
                File sc226 = new File(src225.getPath()
                        + comp226);
                File dc226 = new File(dst225.getPath()
                        + comp226);
                if (sc226.isFile() && sc226.length() > 0
                        && (!dc226.isFile()
                        || !sameContent225(sc226, dc226))) {
                    state225.conflict(rel225 + comp226,
                            sc226.length(),
                            dc226.isFile() ? dc226.length()
                                    : 0);
                    return false;
                }
            }
            state225.identical++;
            return true;
        }
        boolean replace225 = !dstUsable225;
        if (dstUsable225) {
            int virtualRows225 = sqliteHasRows225(dst225);
            int legacyRows225 = sqliteHasRows225(src225);
            if (virtualRows225 == 0 && legacyRows225 > 0) {
                // Empty-schema virtual (the Patch224
                // dstSize==0 guard missed exactly this).
                replace225 = true;
            } else if (legacyRows225 == 0
                    && virtualRows225 >= 0) {
                state225.superseded++;
                return true;
            } else {
                // Both hold rows, or either is unreadable:
                // never overwrite, never delete legacy.
                state225.conflict(rel225, src225.length(),
                        dst225.length());
                return false;
            }
        }
        if (!replace225) {
            state225.conflict(rel225, src225.length(),
                    dst225.length());
            return false;
        }
        // Stage main + companions, then rename companions
        // first and the main DB last; a crash mid-set keeps
        // the legacy root (not yet deleted) for re-merge.
        java.util.List<File[]> staged225 =
                new java.util.ArrayList<File[]>();
        try {
            File parent225 = dst225.getParentFile();
            if (parent225 != null) {
                parent225.mkdirs();
            }
            String stamp225 = ".tmp225-" + System.nanoTime();
            File tmpMain225 = new File(parent225,
                    dst225.getName() + stamp225);
            if (!copyFileVerified225(src225, tmpMain225)) {
                deleteDir(tmpMain225);
                state225.conflict(rel225, src225.length(),
                        dst225.length());
                return false;
            }
            staged225.add(new File[]{tmpMain225, dst225});
            for (String companion225 : companions225) {
                File srcComp225 = new File(src225.getParentFile(),
                        src225.getName() + companion225);
                File dstComp225 = new File(parent225,
                        dst225.getName() + companion225);
                if (isSymlink(srcComp225)) {
                    throw new IOException(
                            "symlink companion");
                }
                if (srcComp225.isFile()
                        && srcComp225.length() > 0) {
                    // Patch229: renaming the staged legacy
                    // companion over an unprobed non-empty
                    // virtual WAL/journal (absent/empty main)
                    // would delete its rows unseen. Identical
                    // companions are safe to replace.
                    if (!dstUsable225
                            && dstComp225.isFile()
                            && dstComp225.length() > 0
                            && !"-shm".equals(companion225)
                            && !sameContent225(srcComp225,
                                    dstComp225)) {
                        throw new IOException(
                                "virtual companion rows");
                    }
                    File tmpComp225 = new File(parent225,
                            dst225.getName() + companion225
                                    + stamp225);
                    if (!copyFileVerified225(srcComp225,
                            tmpComp225)) {
                        throw new IOException("stage companion");
                    }
                    staged225.add(
                            new File[]{tmpComp225, dstComp225});
                } else if (dstComp225.exists()) {
                    // Patch229: a non-empty virtual WAL/journal
                    // beside an empty/absent main may hold the
                    // only virtual rows; never delete it to
                    // make room for the legacy set. Conflict
                    // keeps both trees untouched. Empty/-shm
                    // stale companions still must not replay
                    // over the merged main file.
                    if (!dstUsable225
                            && dstComp225.isFile()
                            && dstComp225.length() > 0
                            && !"-shm".equals(companion225)) {
                        throw new IOException(
                                "virtual companion rows");
                    }
                    if (dstComp225.exists()
                            && !dstComp225.delete()
                            && dstComp225.exists()) {
                        throw new IOException(
                                "stale companion delete");
                    }
                }
            }
            for (int i225 = staged225.size() - 1; i225 >= 0;
                    i225--) {
                File tmp225 = staged225.get(i225)[0];
                File target225 = staged225.get(i225)[1];
                if (!tmp225.renameTo(target225)) {
                    throw new IOException("rename db set");
                }
            }
            if (dstUsable225) {
                state225.replaced++;
            } else {
                state225.copied++;
            }
            return true;
        } catch (Throwable ignored225) {
            for (File[] pair225 : staged225) {
                deleteDir(pair225[0]);
            }
            state225.conflict(rel225, src225.length(),
                    dst225.length());
            return false;
        }
    }

    private static boolean isLevelDbDir225(File dir225) {
        try {
            if (!dir225.isDirectory()) {
                return false;
            }
            File current231 = new File(dir225, "CURRENT");
            if (!current231.isFile()
                    || isSymlink(current231)) {
                return false;
            }
            String[] names225 = dir225.list();
            if (names225 == null) {
                return false;
            }
            for (String name225 : names225) {
                if (name225 != null
                        && name225.matches(
                                "MANIFEST-[0-9]+")) {
                    File manifest231 =
                            new File(dir225, name225);
                    if (manifest231.isFile()
                            && !isSymlink(manifest231)) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored225) {
        }
        return false;
    }

    /** LevelDB scaffolding with no user data yet. */
    private static boolean isEmptyLevelDb225(File dir225) {
        try {
            File[] kids225 = dir225.listFiles();
            if (kids225 == null) {
                return false;
            }
            for (File kid225 : kids225) {
                String name225 = kid225.getName();
                // Patch229: only regular non-symlink files
                // can be empty scaffolding. A subdirectory,
                // symlink or FIFO inside the virtual unit
                // may hold data the size cap alone would
                // miss, and replace deletes the whole unit.
                if (!kid225.isFile() || isSymlink(kid225)) {
                    return false;
                }
                // Patch230: a small .log can still hold a
                // login put record, and an unknown file is
                // not scaffolding. Only known LevelDB names
                // with proven-empty content may be replaced;
                // .log must parse as zero WriteBatch entries.
                if ((name225.endsWith(".ldb")
                        || name225.endsWith(".sst")
                        || name225.endsWith(".dbtmp"))
                        && kid225.length() == 0) {
                    continue;
                }
                if (name225.endsWith(".log")
                        && levelDbLogEmpty230(kid225)) {
                    continue;
                }
                if (("CURRENT".equals(name225)
                                && kid225.length() <= 4096)
                        || ("LOCK".equals(name225)
                                && kid225.length() == 0)
                        || "LOG".equals(name225)
                        || "LOG.old".equals(name225)
                        || name225.matches("MANIFEST-[0-9]+")) {
                    continue;
                }
                return false;
            }
            return dirSize223(dir225) <= 32768;
        } catch (Throwable ignored225) {
            return false;
        }
    }

    // Patch230: true only when every record in a LevelDB
    // .log parses and carries zero WriteBatch entries.
    // Any uncertainty returns false (keep, never delete).
    private static boolean levelDbLogEmpty230(File log230) {
        try {
            if (log230.length() == 0) {
                return true;
            }
            if (log230.length() > 1048576) {
                return false;
            }
            byte[] data230 = toByteArray(log230);
            java.io.ByteArrayOutputStream frag230 =
                    new java.io.ByteArrayOutputStream();
            boolean inFrag230 = false;
            int pos230 = 0;
            while (pos230 < data230.length) {
                int blockLeft230 = 32768 - (pos230 % 32768);
                if (blockLeft230 < 7) {
                    for (int i230 = 0; i230 < blockLeft230
                            && pos230 < data230.length;
                            i230++, pos230++) {
                        if (data230[pos230] != 0) {
                            return false;
                        }
                    }
                    continue;
                }
                if (pos230 + 7 > data230.length) {
                    for (; pos230 < data230.length; pos230++) {
                        if (data230[pos230] != 0) {
                            return false;
                        }
                    }
                    break;
                }
                int len230 = (data230[pos230 + 4] & 0xff)
                        | ((data230[pos230 + 5] & 0xff) << 8);
                int type230 = data230[pos230 + 6] & 0xff;
                if (len230 == 0 && type230 == 0) {
                    // Zero padding to end of block.
                    int skip230 = Math.min(blockLeft230,
                            data230.length - pos230);
                    for (int i230 = 0; i230 < skip230; i230++) {
                        if (data230[pos230 + i230] != 0) {
                            return false;
                        }
                    }
                    pos230 += skip230;
                    continue;
                }
                if (type230 < 1 || type230 > 4
                        || len230 > blockLeft230 - 7
                        || pos230 + 7 + len230
                                > data230.length) {
                    return false;
                }
                // Patch231: verify masked CRC32C over
                // type+payload; torn/corrupt records are
                // uncertainty, never proven empty.
                long stored231 = 0;
                for (int i231 = 0; i231 < 4; i231++) {
                    stored231 |= (long) (data230[pos230
                            + i231] & 0xff) << (8 * i231);
                }
                long crc231 = crc32c231(data230,
                        pos230 + 6, 1 + len230);
                long masked231 = (((crc231 >>> 15)
                        | (crc231 << 17)) + 0xa282ead8L)
                        & 0xffffffffL;
                if (masked231 != stored231) {
                    return false;
                }
                if (type230 == 1 || type230 == 2) {
                    if (inFrag230) {
                        return false;
                    }
                    frag230.reset();
                    inFrag230 = type230 == 2;
                } else if (!inFrag230) {
                    return false;
                }
                frag230.write(data230, pos230 + 7, len230);
                pos230 += 7 + len230;
                if (type230 == 1 || type230 == 4) {
                    inFrag230 = false;
                    byte[] batch230 = frag230.toByteArray();
                    if (batch230.length < 12) {
                        return false;
                    }
                    long count230 = 0;
                    for (int i230 = 0; i230 < 4; i230++) {
                        count230 |= (long) (batch230[8 + i230]
                                & 0xff) << (8 * i230);
                    }
                    // Patch231: count==0 with trailing
                    // entry bytes is corrupt/lying, not
                    // empty; exact header only.
                    if (count230 > 0
                            || batch230.length != 12) {
                        return false;
                    }
                }
            }
            return !inFrag230;
        } catch (Throwable ignored230) {
            return false;
        }
    }

    private static long crc32c231(byte[] data231,
            int off231, int len231) {
        long crc231 = 0xffffffffL;
        for (int i231 = 0; i231 < len231; i231++) {
            crc231 ^= data231[off231 + i231] & 0xffL;
            for (int bit231 = 0; bit231 < 8; bit231++) {
                crc231 = (crc231 & 1) != 0
                        ? (crc231 >>> 1) ^ 0x82f63b78L
                        : crc231 >>> 1;
            }
        }
        return (crc231 ^ 0xffffffffL) & 0xffffffffL;
    }

    private static boolean levelDbHasData225(File dir225) {
        try {
            File[] kids225 = dir225.listFiles();
            if (kids225 == null) {
                return false;
            }
            for (File kid225 : kids225) {
                String name225 = kid225.getName();
                if (!kid225.isFile() || isSymlink(kid225)) {
                    continue;
                }
                if ((name225.endsWith(".ldb")
                        || name225.endsWith(".sst"))
                        && kid225.length() > 0) {
                    return true;
                }
                if (name225.endsWith(".log")
                        && !levelDbLogEmpty230(kid225)) {
                    return true;
                }
                // Patch231: .dbtmp/unknown non-empty files
                // are data; small .log login puts counted
                // above via the parser, not a size guess.
                if (kid225.length() > 0
                        && !"CURRENT".equals(name225)
                        && !"LOCK".equals(name225)
                        && !"LOG".equals(name225)
                        && !"LOG.old".equals(name225)
                        && !name225.matches(
                                "MANIFEST-[0-9]+")) {
                    return true;
                }
            }
        } catch (Throwable ignored225) {
        }
        return false;
    }

    // Patch227: CURRENT/MANIFEST/LOCK only, no .log data.
    private static boolean isScaffoldingOnly227(File dir227) {
        try {
            File[] kids227 = dir227.listFiles();
            if (kids227 == null) {
                return false;
            }
            for (File kid227 : kids227) {
                String name227 = kid227.getName();
                // Patch228: only regular non-symlink files
                // count as scaffolding; a directory named
                // MANIFEST*/LOCK could hide real data.
                if (!kid227.isFile() || isSymlink(kid227)) {
                    return false;
                }
                // Patch229: CURRENT holds one manifest name
                // and LOCK is empty in LevelDB; abnormal
                // sizes are not scaffolding to delete.
                if (("CURRENT".equals(name227)
                                && kid227.length() <= 4096)
                        || ("LOCK".equals(name227)
                                && kid227.length() == 0)
                        || "LOG".equals(name227)
                        || "LOG.old".equals(name227)
                        || name227.matches("MANIFEST-[0-9]+")) {
                    continue;
                }
                if (((name227.endsWith(".ldb")
                                || name227.endsWith(".sst")
                                || name227.endsWith(".dbtmp"))
                                && kid227.length() == 0)
                        || (name227.endsWith(".log")
                                && levelDbLogEmpty230(
                                        kid227))) {
                    continue;
                }
                return false;
            }
            return true;
        } catch (Throwable ignored227) {
            return false;
        }
    }

    private static boolean mergeLevelDb225(File src225,
            File dst225, String rel225, MergeState225 state225) {
        // Patch231: unreadable/zero-byte trees are not
        // empty; only absent or a listable zero-child
        // directory may be replaced without proof.
        String[] dstKids231 = dst225.isDirectory()
                ? dst225.list() : null;
        boolean dstEmpty225 = !dst225.exists()
                || (dstKids231 != null
                        && dstKids231.length == 0);
        boolean replace225 = dstEmpty225
                || (isLevelDbDir225(dst225)
                        && isEmptyLevelDb225(dst225)
                        && levelDbHasData225(src225));
        if (!replace225) {
            if (dst225.isDirectory()
                    && sameTree225(src225, dst225)) {
                state225.identical++;
                return true;
            }
            if (!levelDbHasData225(src225)
                    && isLevelDbDir225(dst225)
                    && isScaffoldingOnly227(src225)) {
                // Patch226: small .log may hold real data;
                // non-empty legacy is conflict, not delete.
                state225.superseded++;
                return true;
            }
            state225.conflict(rel225, dirSize223(src225),
                    dirSize223(dst225));
            return false;
        }
        // Stage the whole unit beside dst, swap by rename,
        // roll back to the virtual unit on any failure.
        File parent225 = dst225.getParentFile();
        if (parent225 != null) {
            parent225.mkdirs();
        }
        String stamp225 = ".tmp225-" + System.nanoTime();
        File tmp225 = new File(parent225,
                dst225.getName() + stamp225);
        File bak225 = new File(parent225,
                dst225.getName() + stamp225 + "-bak");
        try {
            deleteDir(tmp225);
            copyTree223(src225, tmp225);
            if (dirSize223(tmp225) != dirSize223(src225)
                    || !sameTree225(src225, tmp225)) {
                deleteDir(tmp225);
                state225.conflict(rel225, dirSize223(src225),
                        dirSize223(dst225));
                return false;
            }
            boolean hadDst225 = dst225.exists();
            if (hadDst225 && !dst225.renameTo(bak225)) {
                deleteDir(tmp225);
                state225.conflict(rel225, dirSize223(src225),
                        dirSize223(dst225));
                return false;
            }
            if (!tmp225.renameTo(dst225)) {
                if (hadDst225) {
                    bak225.renameTo(dst225);
                }
                deleteDir(tmp225);
                state225.conflict(rel225, dirSize223(src225),
                        dirSize223(dst225));
                return false;
            }
            deleteDir(bak225);
            if (dstEmpty225) {
                state225.copied++;
            } else {
                state225.replaced++;
            }
            return true;
        } catch (Throwable ignored225) {
            deleteDir(tmp225);
            if (!dst225.exists() && bak225.exists()) {
                bak225.renameTo(dst225);
            }
            state225.conflict(rel225, dirSize223(src225),
                    dirSize223(dst225));
            return false;
        }
    }

    private static boolean sameTree225(File a225, File b225) {
        try {
            // Patch230: identical content through a symlink
            // is not identical storage; keeping the legacy
            // root is safer than blessing a virtual link
            // that later writes escape through.
            if (isSymlink(a225) || isSymlink(b225)) {
                return false;
            }
            if (a225.isDirectory() != b225.isDirectory()) {
                return false;
            }
            if (a225.isFile()) {
                return sameContent225(a225, b225);
            }
            String[] aNames225 = a225.list();
            String[] bNames225 = b225.list();
            if (aNames225 == null || bNames225 == null
                    || aNames225.length != bNames225.length) {
                return false;
            }
            java.util.Arrays.sort(aNames225);
            java.util.Arrays.sort(bNames225);
            for (int i225 = 0; i225 < aNames225.length; i225++) {
                if (!aNames225[i225].equals(bNames225[i225])
                        || !sameTree225(
                                new File(a225, aNames225[i225]),
                                new File(b225, bNames225[i225]))) {
                    return false;
                }
            }
            return true;
        } catch (Throwable ignored225) {
            return false;
        }
    }

    private static boolean sameContent225(File a225, File b225) {
        try {
            if (!a225.isFile() || !b225.isFile()
                    || isSymlink(a225) || isSymlink(b225)
                    || a225.length() != b225.length()) {
                return false;
            }
            if (a225.length() == 0) {
                return true;
            }
            byte[] hashA225 = sha256225(a225);
            byte[] hashB225 = sha256225(b225);
            return hashA225 != null && hashB225 != null
                    && java.util.Arrays.equals(hashA225, hashB225);
        } catch (Throwable ignored225) {
            return false;
        }
    }

    private static byte[] sha256225(File file225) {
        FileInputStream in225 = null;
        try {
            java.security.MessageDigest digest225 =
                    java.security.MessageDigest
                            .getInstance("SHA-256");
            in225 = new FileInputStream(file225);
            byte[] buf225 = new byte[8192];
            int read225;
            while ((read225 = in225.read(buf225)) > 0) {
                digest225.update(buf225, 0, read225);
            }
            return digest225.digest();
        } catch (Throwable ignored225) {
            return null;
        } finally {
            closeQuietly(in225);
        }
    }

    private static boolean copyFileVerified225(File src225,
            File tmp225) {
        try {
            File parent225 = tmp225.getParentFile();
            if (parent225 != null) {
                parent225.mkdirs();
            }
            deleteDir(tmp225);
            copyTree223(src225, tmp225);
            // Patch229: size alone does not prove the staged
            // DB copy; hash-compare before it replaces dst.
            boolean verified231 = tmp225.isFile()
                    && tmp225.length() == src225.length()
                    && sameContent225(src225, tmp225);
            if (!verified231) {
                deleteDir(tmp225);
            }
            return verified231;
        } catch (Throwable ignored225) {
            deleteDir(tmp225);
            return false;
        }
    }

    private static boolean copyFileAtomic225(File src225,
            File dst225) {
        File parent225 = dst225.getParentFile();
        if (parent225 != null) {
            parent225.mkdirs();
        }
        File tmp225 = new File(parent225, dst225.getName()
                + ".tmp225-" + System.nanoTime());
        if (!copyFileVerified225(src225, tmp225)) {
            return false;
        }
        // Preserve the source mtime so the next start sees
        // this copy as merged, not as a newer virtual file
        // racing a kept legacy root.
        tmp225.setLastModified(src225.lastModified());
        if (tmp225.renameTo(dst225)) {
            return true;
        }
        deleteDir(tmp225);
        return false;
    }

    private static long dirSize223(File file223) {
        try {
            if (file223 == null || !file223.exists()) {
                return 0;
            }
            if (isSymlink(file223)) {
                return 0;
            }
            if (file223.isFile()) {
                return file223.length();
            }
            long total223 = 0;
            File[] kids223 = file223.listFiles();
            if (kids223 != null) {
                for (File kid223 : kids223) {
                    total223 += dirSize223(kid223);
                }
            }
            return total223;
        } catch (Throwable ignored223) {
            return 0;
        }
    }

    private static void copyTree223(File src223, File dst223)
            throws Exception {
        if (isSymlink(src223) || isSymlink(dst223)) {
            throw new IOException("symlink in webview tree");
        }
        if (!src223.isDirectory() && !src223.isFile()) {
            throw new IOException("special file in tree");
        }
        if (src223.isDirectory()) {
            dst223.mkdirs();
            File[] kids223 = src223.listFiles();
            if (kids223 == null) {
                throw new IOException("list webview tree");
            }
            for (File kid223 : kids223) {
                copyTree223(kid223,
                        new File(dst223, kid223.getName()));
            }
            return;
        }
        File parent223 = dst223.getParentFile();
        if (parent223 != null) {
            parent223.mkdirs();
        }
        try (FileInputStream in223 = new FileInputStream(src223);
                FileOutputStream out223 =
                        new FileOutputStream(dst223)) {
            byte[] buf223 = new byte[8192];
            int read223;
            while ((read223 = in223.read(buf223)) > 0) {
                out223.write(buf223, 0, read223);
            }
            out223.flush();
            out223.getFD().sync();
        }
        dst223.setLastModified(src223.lastModified());
    }

    private static int deletePrefixedChildren(File parent,
            String prefix) {
        int removed = 0;
        try {
            if (parent == null || prefix == null
                    || prefix.isEmpty()
                    || !parent.isDirectory()
                    || isSymlink(parent)) {
                return 0;
            }
            String parentCanonical = parent.getCanonicalPath();
            String[] children = parent.list();
            if (children == null) {
                return 0;
            }
            for (String name : children) {
              try {
                if (name == null || !name.startsWith(prefix)
                        || name.contains("/")) {
                    continue;
                }
                File child = new File(parent, name);
                // Canonical-parent guard: the child must sit
                // directly under the expected parent (a
                // symlink child is deleted as a link only by
                // deleteDir, never descended into).
                File childParent = child.getCanonicalFile()
                        .getParentFile();
                if (childParent == null
                        || !parentCanonical.equals(
                                childParent.getCanonicalPath())) {
                    // Symlink to elsewhere: delete the link
                    // itself, never its target.
                    if (isSymlink(child) && child.delete()) {
                        removed++;
                    }
                    continue;
                }
                if (deleteDir(child) > 0 && !child.exists()) {
                    removed++;
                }
              } catch (Throwable ignored231) {
                // One bad child must not strand the rest.
              }
            }
        } catch (Throwable ignored) {
        }
        return removed;
    }

    public static void writeToFile(InputStream dataIns, File target) throws IOException {
        final int BUFFER = 1024;
        BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(target));
        int count;
        byte data[] = new byte[BUFFER];
        while ((count = dataIns.read(data, 0, BUFFER)) != -1) {
            bos.write(data, 0, count);
        }
        bos.close();
    }

    public static void writeToFile(byte[] data, File target) throws IOException {
        FileOutputStream fo = null;
        ReadableByteChannel src = null;
        FileChannel out = null;
        try {
            src = Channels.newChannel(new ByteArrayInputStream(data));
            fo = new FileOutputStream(target);
            out = fo.getChannel();
            out.transferFrom(src, 0, data.length);
        } finally {
            if (fo != null) {
                fo.close();
            }
            if (src != null) {
                src.close();
            }
            if (out != null) {
                out.close();
            }
        }
    }

    public static void copyFile(InputStream inputStream, File target) {
        FileOutputStream outputStream = null;
        try {
            outputStream = new FileOutputStream(target);
            byte[] data = new byte[4096];
            int len;
            while ((len = inputStream.read(data)) != -1) {
                outputStream.write(data, 0, len);
            }
            outputStream.flush();
        } catch (Throwable e) {
            //ignore
        } finally {
            closeQuietly(inputStream);
            closeQuietly(outputStream);
        }
    }

    public static void copyFile(File source, File target) throws IOException {
        FileInputStream inputStream = null;
        FileOutputStream outputStream = null;
        try {
            inputStream = new FileInputStream(source);
            outputStream = new FileOutputStream(target);
            FileChannel iChannel = inputStream.getChannel();
            FileChannel oChannel = outputStream.getChannel();

            ByteBuffer buffer = ByteBuffer.allocate(1024);
            while (true) {
                buffer.clear();
                int r = iChannel.read(buffer);
                if (r == -1)
                    break;
                buffer.limit(buffer.position());
                buffer.position(0);
                oChannel.write(buffer);
            }
        } finally {
            closeQuietly(inputStream);
            closeQuietly(outputStream);
        }
    }

    public static void closeQuietly(Closeable closeable) {
        if (closeable != null) {
            try {
                closeable.close();
            } catch (Exception ignored) {
            }
        }
    }

    public static int peekInt(byte[] bytes, int value, ByteOrder endian) {
        int v2;
        int v0;
        if (endian == ByteOrder.BIG_ENDIAN) {
            v0 = value + 1;
            v2 = v0 + 1;
            v0 = (bytes[v0] & 255) << 16 | (bytes[value] & 255) << 24 | (bytes[v2] & 255) << 8 | bytes[v2 + 1] & 255;
        } else {
            v0 = value + 1;
            v2 = v0 + 1;
            v0 = (bytes[v0] & 255) << 8 | bytes[value] & 255 | (bytes[v2] & 255) << 16 | (bytes[v2 + 1] & 255) << 24;
        }

        return v0;
    }

    private static boolean isValidExtFilenameChar(char c) {
        switch (c) {
            case '\0':
            case '/':
                return false;
            default:
                return true;
        }
    }

    /**
     * Check if given filename is valid for an ext4 filesystem.
     */
    public static boolean isValidExtFilename(String name) {
        return (name != null) && name.equals(buildValidExtFilename(name));
    }

    /**
     * Mutate the given filename to make it valid for an ext4 filesystem,
     * replacing any invalid characters with "_".
     */
    public static String buildValidExtFilename(String name) {
        if (TextUtils.isEmpty(name) || ".".equals(name) || "..".equals(name)) {
            return "(invalid)";
        }
        final StringBuilder res = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            final char c = name.charAt(i);
            if (isValidExtFilenameChar(c)) {
                res.append(c);
            } else {
                res.append('_');
            }
        }
        return res.toString();
    }

    public static void mkdirs(File path) {
        // Patch 135: null guard. Callers pass roots that Android may
        // legitimately return as null (e.g. getExternalFilesDir when
        // external storage is unavailable); that must never NPE the
        // host at startup. Creating nothing is the safe outcome —
        // the caller that owns the root decides on a fallback.
        if (path == null) {
            return;
        }
        if (!path.exists())
            path.mkdirs();
    }

    public static void mkdirs(String path) {
        if (path == null || path.isEmpty()) {
            return;
        }
        mkdirs(new File(path));
    }

    public static boolean isExist(String path) {
        return new File(path).exists();
    }

    public static boolean canRead(String path) {
        return new File(path).canRead();
    }

    public interface FileMode {
        int MODE_ISUID = 04000;
        int MODE_ISGID = 02000;
        int MODE_ISVTX = 01000;
        int MODE_IRUSR = 00400;
        int MODE_IWUSR = 00200;
        int MODE_IXUSR = 00100;
        int MODE_IRGRP = 00040;
        int MODE_IWGRP = 00020;
        int MODE_IXGRP = 00010;
        int MODE_IROTH = 00004;
        int MODE_IWOTH = 00002;
        int MODE_IXOTH = 00001;

        int MODE_755 = MODE_IRUSR | MODE_IWUSR | MODE_IXUSR
                | MODE_IRGRP | MODE_IXGRP
                | MODE_IROTH | MODE_IXOTH;
    }

    /**
     * Lock the specified fle
     */
    public static class FileLock {
        private static FileLock singleton;
        private Map<String, FileLockCount> mRefCountMap = new ConcurrentHashMap<String, FileLockCount>();

        public static FileLock getInstance() {
            if (singleton == null) {
                singleton = new FileLock();
            }
            return singleton;
        }

        private int RefCntInc(String filePath, java.nio.channels.FileLock fileLock, RandomAccessFile randomAccessFile,
                              FileChannel fileChannel) {
            int refCount;
            if (this.mRefCountMap.containsKey(filePath)) {
                FileLockCount fileLockCount = this.mRefCountMap.get(filePath);
                int i = fileLockCount.mRefCount;
                fileLockCount.mRefCount = i + 1;
                refCount = i;
            } else {
                refCount = 1;
                this.mRefCountMap.put(filePath, new FileLockCount(fileLock, refCount, randomAccessFile, fileChannel));

            }
            return refCount;
        }

        private int RefCntDec(String filePath) {
            int refCount = 0;
            if (this.mRefCountMap.containsKey(filePath)) {
                FileLockCount fileLockCount = this.mRefCountMap.get(filePath);
                int i = fileLockCount.mRefCount - 1;
                fileLockCount.mRefCount = i;
                refCount = i;
                if (refCount <= 0) {
                    this.mRefCountMap.remove(filePath);
                }
            }
            return refCount;
        }

        public boolean LockExclusive(File targetFile) {

            if (targetFile == null) {
                return false;
            }
            try {
                File lockFile = new File(targetFile.getParentFile().getAbsolutePath().concat("/lock"));
                if (!lockFile.exists()) {
                    lockFile.createNewFile();
                }
                RandomAccessFile randomAccessFile = new RandomAccessFile(lockFile.getAbsolutePath(), "rw");
                FileChannel channel = randomAccessFile.getChannel();
                java.nio.channels.FileLock lock = channel.lock();
                if (!lock.isValid()) {
                    return false;
                }
                RefCntInc(lockFile.getAbsolutePath(), lock, randomAccessFile, channel);
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        /**
         * unlock odex file
         **/
        public void unLock(File targetFile) {

            File lockFile = new File(targetFile.getParentFile().getAbsolutePath().concat("/lock"));
            if (!lockFile.exists()) {
                return;
            }
            if (this.mRefCountMap.containsKey(lockFile.getAbsolutePath())) {
                FileLockCount fileLockCount = this.mRefCountMap.get(lockFile.getAbsolutePath());
                if (fileLockCount != null) {
                    java.nio.channels.FileLock fileLock = fileLockCount.mFileLock;
                    RandomAccessFile randomAccessFile = fileLockCount.fOs;
                    FileChannel fileChannel = fileLockCount.fChannel;
                    try {
                        if (RefCntDec(lockFile.getAbsolutePath()) <= 0) {
                            if (fileLock != null && fileLock.isValid()) {
                                fileLock.release();
                            }
                            if (randomAccessFile != null) {
                                randomAccessFile.close();
                            }
                            if (fileChannel != null) {
                                fileChannel.close();
                            }
                        }
                    } catch (IOException e) {
                        e.printStackTrace();
                    }
                }
            }
        }

        private class FileLockCount {
            FileChannel fChannel;
            RandomAccessFile fOs;
            java.nio.channels.FileLock mFileLock;
            int mRefCount;

            FileLockCount(java.nio.channels.FileLock fileLock, int mRefCount, RandomAccessFile fOs,
                          FileChannel fChannel) {
                this.mFileLock = fileLock;
                this.mRefCount = mRefCount;
                this.fOs = fOs;
                this.fChannel = fChannel;
            }
        }
    }

    private static String getDataColumn(Context context, Uri uri, String selection, String[] selectionArgs) {
        Cursor cursor = null;
        final String column = "_data";
        final String[] projection = {column};
        try {
            cursor = context.getContentResolver().query(uri, projection, selection, selectionArgs, null);
            if (cursor != null && cursor.moveToFirst()) {
                final int column_index = cursor.getColumnIndexOrThrow(column);
                return cursor.getString(column_index);
            }
        } finally {
            if (cursor != null)
                cursor.close();
        }
        return null;
    }

    private static boolean isExternalStorageDocument(Uri uri) {
        return "com.android.externalstorage.documents".equals(uri.getAuthority());
    }

    private static boolean isDownloadsDocument(Uri uri) {
        return "com.android.providers.downloads.documents".equals(uri.getAuthority());
    }

    private static boolean isMediaDocument(Uri uri) {
        return "com.android.providers.media.documents".equals(uri.getAuthority());
    }

    /**
     * Patch245: QuotaManager state + one-time quarantine.
     * Log __26 proved Chromium cannot open or reset its
     * quota database ("Could not open the quota database"
     * / "Failed to reset"), which breaks IndexedDB
     * (UnknownError) while localStorage still works.
     * Most likely split-tree conflict: legacy host root
     * vs virtual root disagree, merge never replaces on
     * conflict, and SweepSkippedRunning meant no merge.
     *
     * This runs server-side from BProcessManagerService
     * ONLY when no process of the clone is running (same
     * gate as the Patch225 sweep), after that sweep.
     * It reports QuotaManager/IndexedDB presence+size in
     * both trees (names/sizes only), then quarantines
     * the QuotaManager file set (main/-journal/-wal/-shm)
     * by RENAME -- never delete -- in both trees, once
     * only (flag file in the virtual root), so Chromium
     * recreates a fresh quota DB on next WebView use.
     * Cookies, Local Storage, IndexedDB data and login
     * storage are never touched; only the quota
     * accounting DB moves aside, recoverable by rename
     * back. Symlinks are never followed or renamed;
     * canonical-parent guard on every root; any failure
     * leaves files exactly as they were. Never throws.
     */
    public static void quotaStateAndQuarantine245(
            File hostDataDir, int userId,
            String packageName) {
        try {
            if (hostDataDir == null || userId < 0
                    || packageName == null
                    || packageName.isEmpty()
                    || packageName.contains("/")
                    || packageName.contains(":")
                    || packageName.contains("..")) {
                return;
            }
            String prefix245 = "app_webview_" + userId
                    + ":" + packageName + ":";
            File virtualBase245 = new File(hostDataDir,
                    "blackbox/data/user/" + userId + "/"
                            + packageName);
            // Flag lives in the virtual base (not inside a
            // webview root the sweep may replace).
            File flag245 = new File(virtualBase245,
                    ".cl246-quota-quarantined");
            boolean done245 = false;
            try {
                done245 = flag245.isFile()
                        && !isSymlink(flag245)
                        && !isSymlink(virtualBase245);
            } catch (Throwable ignored246) {
                done245 = false;
            }
            int[] counts246 = new int[2];
            quotaTree245(hostDataDir, prefix245,
                    "legacy", done245, counts246);
            quotaTree245(virtualBase245, prefix245,
                    "virtual", done245, counts246);
            int quarantined245 = counts246[0];
            boolean incomplete246 = counts246[1] > 0;
            // Flag is written after the first attempt
            // even when nothing was renamed (fresh install
            // with no quota file yet): otherwise the next
            // start would quarantine the healthy DB
            // Chromium just created.
            if (!done245 && !incomplete246) {
                try {
                    // Patch246 audit: never follow a planted
                    // symlink for the flag write.
                    if (isSymlink(virtualBase245)
                            || (flag245.exists()
                            && isSymlink(flag245))) {
                        throw new java.io.IOException(
                                "flag symlink");
                    }
                    virtualBase245.mkdirs();
                    java.io.FileOutputStream fos245 =
                            new java.io.FileOutputStream(
                                    flag245);
                    try {
                        fos245.write(("quarantined="
                                + quarantined245)
                                .getBytes("UTF-8"));
                    } finally {
                        fos245.close();
                    }
                } catch (Throwable ignored245) {
                }
            }
            mark225("Patch246.QuotaQuarantine", "BY_DESIGN",
                    "doneBefore=" + (done245 ? 1 : 0)
                            + " renamed=" + quarantined245
                    + " failed=" + counts246[1]
                    + " incomplete="
                    + (incomplete246 ? 1 : 0)
                    + " flag=" + (flag245.isFile()
                            ? 1 : 0));
        } catch (Throwable ignored245) {
        }
    }

    private static void quotaTree245(File parent245,
            String prefix245, String tree245,
            boolean done245, int[] counts246) {
        try {
            if (parent245 == null
                    || !parent245.isDirectory()
                    || isSymlink(parent245)) {
                mark225("Patch246.QuotaState", "BY_DESIGN",
                        "tree=" + tree245 + " root=absent");
                return;
            }
            String parentCanon245 =
                    parent245.getCanonicalPath();
            String[] children245 = parent245.list();
            if (children245 == null) {
                if (!done245) counts246[1]++;
                return;
            }
            java.util.Arrays.sort(children245);
            for (String name245 : children245) {
                try {
                    if (name245 == null
                            || !name245.startsWith(prefix245)
                            || name245.contains("/")) {
                        continue;
                    }
                    File root245 = new File(parent245,
                            name245);
                    File canonParent245 = root245
                            .getCanonicalFile()
                            .getParentFile();
                    if (!root245.isDirectory()
                            || isSymlink(root245)
                            || canonParent245 == null
                            || !parentCanon245.equals(
                                    canonParent245
                                            .getCanonicalPath())) {
                        mark225("Patch246.QuotaState",
                                "BY_DESIGN", "tree=" + tree245
                                        + " root=" + name245
                                        + " skipped=symlink"
                                        + "-or-notdir");
                        continue;
                    }
                    File def245 = new File(root245,
                            "Default");
                    // Patch246: modern quota DB lives in
                    // Default/WebStorage/QuotaManager
                    // (Chromium M103+); legacy profile-root
                    // Default/QuotaManager kept for old
                    // WebView providers. Patch245 checked
                    // only the legacy path.
                    File wsDir246 = new File(def245,
                            "WebStorage");
                    File quota245 = new File(wsDir246,
                            "QuotaManager");
                    File quotaLegacy246 = new File(def245,
                            "QuotaManager");
                    File idb245 = new File(def245,
                            "IndexedDB");
                    mark225("Patch246.QuotaState",
                            "BY_DESIGN", "tree=" + tree245
                                    + " root=" + name245
                                    + " wsQuota=" + (quota245
                                            .isFile()
                                            ? quota245.length()
                                            : -1)
                                    + " legacyQuota="
                                    + (quotaLegacy246.isFile()
                                            ? quotaLegacy246
                                            .length() : -1)
                                    + " wsDir=" + (wsDir246
                                            .isDirectory()
                                            ? 1 : 0)
                                    + " idbBytes="
                                    + dirSize223(idb245));
                    // Patch247: path equality + Default
                    // subdir list. Log __28: quota missing
                    // at correct path, profile may live
                    // elsewhere; canonical tail shows
                    // whether Java sees the tree Chromium
                    // should use. Names only, capped.
                    try {
                        String[] subs247 = def245.list();
                        java.util.Arrays.sort(
                                subs247 == null
                                        ? new String[0]
                                        : subs247);
                        StringBuilder sb247 =
                                new StringBuilder();
                        if (subs247 != null) {
                            for (String n247 : subs247) {
                                if (sb247.length() > 120) {
                                    break;
                                }
                                if (sb247.length() > 0) {
                                    sb247.append(',');
                                }
                                sb247.append(n247);
                            }
                        }
                        String canon247 = def245
                                .getCanonicalPath();
                        int cut247 = canon247.lastIndexOf(
                                '/', canon247.length() - 9);
                        mark225("Patch247.QuotaPath",
                                "BY_DESIGN", "tree=" + tree245
                                        + " root=" + name245
                                        + " defExists="
                                        + (def245.isDirectory()
                                                ? 1 : 0)
                                        + " canonTail="
                                        + (cut247 >= 0
                                                ? canon247
                                                        .substring(
                                                                cut247)
                                                : canon247)
                                        + " subs="
                                        + (sb247.length() == 0
                                                ? "none"
                                                : sb247
                                                        .toString()));
                    } catch (Throwable ignored247) {
                    }
                    if (done245 || !def245.isDirectory()
                            || isSymlink(def245)) {
                        continue;
                    }
                    String stamp245 = ".cl246-quarantine-"
                            + System.currentTimeMillis();
                    String[] suffixes245 = {"", "-journal",
                            "-wal", "-shm"};
                    // Patch246: quarantine BOTH the modern
                    // WebStorage set and any legacy
                    // profile-root set, rename only.
                    File[] quotaDirs246 = {wsDir246, def245};
                    for (File qDir246 : quotaDirs246) {
                        if (!qDir246.isDirectory()
                                || isSymlink(qDir246)) {
                            if (!done245 && new File(
                                    qDir246, "QuotaManager")
                                    .exists()) {
                                counts246[1]++;
                            }
                            continue;
                        }
                        // Patch246 audit: stamp evidence
                        // only skips a HEALTHY recreated
                        // DB (main newer than stamp); older
                        // leftovers from a partial rename
                        // are retried.
                        String[] names246 = qDir246.list();
                        long stampMs246 = 0L;
                        if (names246 != null) {
                            for (String n246 : names246) {
                                if (n246 == null) continue;
                                int at246 = n246.indexOf(
                                        ".cl246-quarantine-");
                                if (at246 >= 0) {
                                    try {
                                        stampMs246 = Math.max(
                                                stampMs246,
                                                Long.parseLong(
                                                n246.substring(
                                                at246 + 18)));
                                    } catch (Throwable ig246) {
                                    }
                                }
                            }
                        }
                        File main246 = new File(qDir246,
                                "QuotaManager");
                        boolean healthy246 = stampMs246 > 0
                                && main246.isFile() && main246
                                .lastModified() > stampMs246;
                        for (String suf245 : suffixes245) {
                            File f245 = new File(qDir246,
                                    "QuotaManager" + suf245);
                            if (healthy246 && (suf245
                                    .isEmpty() || (f245
                                    .isFile() && f245
                                    .lastModified()
                                    > stampMs246))) {
                                continue;
                            }
                            if (!f245.isFile()
                                    || isSymlink(f245)) {
                                if (f245.exists()) {
                                    counts246[1]++;
                                }
                                continue;
                            }
                            File dst245 = new File(qDir246,
                                    "QuotaManager" + suf245
                                            + stamp245);
                            if (dst245.exists()) {
                                counts246[1]++;
                                continue;
                            }
                            if (f245.renameTo(dst245)) {
                                counts246[0]++;
                            } else {
                                counts246[1]++;
                            }
                        }
                    }
                } catch (Throwable ignored245) {
                    if (!done245) counts246[1]++;
                }
            }
        } catch (Throwable ignored245) {
            if (!done245) counts246[1]++;
        }
    }

}
