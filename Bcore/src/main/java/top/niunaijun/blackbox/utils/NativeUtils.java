package top.niunaijun.blackbox.utils;

import android.os.Build;
import android.util.Log;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Enumeration;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import top.niunaijun.blackbox.app.HookAudit;


/**
 * Created by Milk on 2/24/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 *
 * Patch 42 (MMKV torn-.so fix): the old copy wrote DIRECTLY to the
 * final lib path with no fsync and no verification, while a second
 * process could copy the same file at the same time (the extract
 * scheduler dedups only per-process). A loadLibrary during the copy
 * read a truncated prefix and the linker reported "invalid shdr
 * offset/size". Every .so is now written to a UNIQUE temp file in
 * the SAME directory (File.createTempFile, so two processes never
 * share a temp name), fsynced, CRC/size-verified, and only then
 * renamed onto the final path — a copy in flight is NEVER visible
 * at the final path. A failed copy deletes its temp file and throws;
 * it never leaves a torn final file behind.
 */
public class NativeUtils {
    public static final String TAG = "VirtualM";

    public static void copyNativeLib(File apk, File nativeLibDir) throws Exception {
        long startTime = System.currentTimeMillis();
        if (!nativeLibDir.exists()) {
            nativeLibDir.mkdirs();
        }
        try (ZipFile zipfile = new ZipFile(apk.getAbsolutePath())) {
            if (findAndCopyNativeLib(zipfile, Build.CPU_ABI, nativeLibDir)) {
                return;
            }

            findAndCopyNativeLib(zipfile, "armeabi", nativeLibDir);
        } finally {
            Log.d(TAG, "Done! +" + (System.currentTimeMillis() - startTime) + "ms");
        }
    }


    private static boolean findAndCopyNativeLib(ZipFile zipfile, String cpuArch, File nativeLibDir) throws Exception {
        Log.d(TAG, "Try to copy plugin's cup arch: " + cpuArch);
        boolean findLib = false;
        boolean findSo = false;
        byte buffer[] = null;
        String libPrefix = "lib/" + cpuArch + "/";
        ZipEntry entry;
        Enumeration e = zipfile.entries();

        while (e.hasMoreElements()) {
            entry = (ZipEntry) e.nextElement();
            String entryName = entry.getName();
            if (!findLib && !entryName.startsWith("lib/")) {
                continue;
            }
            findLib = true;
            if (!entryName.endsWith(".so") || !entryName.startsWith(libPrefix)) {
                continue;
            }

            if (buffer == null) {
                findSo = true;
                Log.d(TAG, "Found plugin's cup arch dir: " + cpuArch);
                buffer = new byte[8192];
            }

            String libName = entryName.substring(entryName.lastIndexOf('/') + 1);
            Log.d(TAG, "verify so " + libName);

            File libFile = new File(nativeLibDir, libName);
            // Skip only when the file on disk is COMPLETE: same size
            // AND same CRC as the APK entry. The old check (size only)
            // kept a torn file whose length happened to match.
            if (libFile.isFile() && matchesEntry(libFile, entry)) {
                Log.d(TAG, libName + " skip copy");
                HookAudit.recordPine("NativeLib.extract." + libName, "PROFILE",
                        "verified skip size=" + entry.getSize() + " crc=" + entry.getCrc());
                continue;
            }
            // Patch 42: atomic write. A UNIQUE temp file in the same
            // directory (never the final path, never a fixed name two
            // processes could share), fsync, verify, then rename.
            File tmpFile = File.createTempFile(".tmp-", "-" + libName, nativeLibDir);
            FileOutputStream fos = null;
            try {
                fos = new FileOutputStream(tmpFile);
                Log.d(TAG, "copy so " + entry.getName() + " of " + cpuArch);
                copySo(buffer, zipfile.getInputStream(entry), fos);
                fos.getFD().sync();
                fos.close();
                fos = null;
                verifyFile(tmpFile, entry, libName);
                if (!tmpFile.renameTo(libFile)) {
                    throw new IOException("rename " + tmpFile.getAbsolutePath()
                            + " -> " + libFile.getAbsolutePath() + " failed");
                }
                HookAudit.recordPine("NativeLib.extract." + libName, "PROFILE",
                        "copied+verified size=" + entry.getSize() + " crc=" + entry.getCrc());
            } catch (Throwable t) {
                // Never leave a torn TEMP file, and never touch the
                // final file here: the rename only ever happens after
                // verify, so the final file is either the old complete
                // copy or a torn file from the pre-P42 bug. A torn
                // final file is NOT deleted here — the marker is not
                // written on failure, so the next launch re-schedules
                // extraction and the CRC skip-check replaces it.
                if (fos != null) {
                    try {
                        fos.close();
                    } catch (Throwable ignored) {
                    }
                }
                if (tmpFile.exists()) {
                    tmpFile.delete();
                }
                HookAudit.recordPine("NativeLib.extract." + libName, "ERROR",
                        "failed: " + t.getMessage()
                                + " expected size=" + entry.getSize() + " crc=" + entry.getCrc());
                throw t;
            }
        }

        if (!findLib) {
            Log.d(TAG, "Fast skip all!");
            return true;
        }

        return findSo;
    }

    /** True iff the file on disk matches the APK entry (size + CRC, when known). */
    private static boolean matchesEntry(File file, ZipEntry entry) {
        try {
            if (entry.getSize() >= 0 && file.length() != entry.getSize()) {
                return false;
            }
            if (entry.getCrc() >= 0 && crc32(file) != entry.getCrc()) {
                return false;
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Throws unless the copied file matches the APK entry (size + CRC, when known). */
    private static void verifyFile(File file, ZipEntry entry, String libName) throws IOException {
        long expectedSize = entry.getSize();
        long expectedCrc = entry.getCrc();
        long actualSize = file.length();
        if (expectedSize >= 0 && actualSize != expectedSize) {
            throw new IOException("verify failed " + libName
                    + ": size actual=" + actualSize + " expected=" + expectedSize);
        }
        if (expectedCrc >= 0) {
            long actualCrc = crc32(file);
            if (actualCrc != expectedCrc) {
                throw new IOException("verify failed " + libName
                        + ": crc actual=" + actualCrc + " expected=" + expectedCrc
                        + " size actual=" + actualSize + " expected=" + expectedSize);
            }
        }
    }

    private static long crc32(File file) throws IOException {
        CRC32 crc = new CRC32();
        FileInputStream in = new FileInputStream(file);
        try {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = in.read(buffer)) != -1) {
                crc.update(buffer, 0, count);
            }
        } finally {
            try {
                in.close();
            } catch (IOException ignored) {
            }
        }
        return crc.getValue();
    }

    /**
     * Verify every .so of the device ABI in {@code apk} against the
     * files in {@code nativeLibDir}. Returns null when everything
     * verifies (or the APK has no .so for this ABI), otherwise a
     * one-line detail naming the first bad file with actual vs
     * expected size/CRC plus its ELF header fields. Never throws.
     */
    public static String verifyNativeLibs(File apk, File nativeLibDir) {
        try {
            ZipFile zipfile = new ZipFile(apk.getAbsolutePath());
            try {
                String detail = verifyNativeLibs(zipfile, Build.CPU_ABI, nativeLibDir);
                if (detail != null) {
                    return detail;
                }
                return verifyNativeLibs(zipfile, "armeabi", nativeLibDir);
            } finally {
                try {
                    zipfile.close();
                } catch (IOException ignored) {
                }
            }
        } catch (Throwable t) {
            return "verify error: " + t.getMessage();
        }
    }

    private static String verifyNativeLibs(ZipFile zipfile, String cpuArch, File nativeLibDir) {
        String libPrefix = "lib/" + cpuArch + "/";
        Enumeration e = zipfile.entries();
        while (e.hasMoreElements()) {
            ZipEntry entry = (ZipEntry) e.nextElement();
            String entryName = entry.getName();
            if (!entryName.endsWith(".so") || !entryName.startsWith(libPrefix)) {
                continue;
            }
            String libName = entryName.substring(entryName.lastIndexOf('/') + 1);
            File libFile = new File(nativeLibDir, libName);
            if (!libFile.isFile()) {
                return libName + ": missing in lib dir, expected size=" + entry.getSize()
                        + " crc=" + entry.getCrc();
            }
            if (!matchesEntry(libFile, entry)) {
                return libName + ": size actual=" + libFile.length()
                        + " expected=" + entry.getSize()
                        + " crc actual=" + safeCrc(libFile) + " expected=" + entry.getCrc()
                        + " elf=[" + describeSoFile(libFile) + "]";
            }
        }
        // No .so for this ABI: not a failure (the other ABI may have them).
        return null;
    }

    private static String safeCrc(File file) {
        try {
            return String.valueOf(crc32(file));
        } catch (Throwable ignored) {
            return "?";
        }
    }

    /**
     * One-line ELF header diagnosis for a .so file: actual size plus
     * e_shoff / e_shentsize / e_shnum read from the first 64 bytes
     * (little-endian, ELF32 and ELF64). When the section-header table
     * lies past the end of the file the line ends with TRUNCATED —
     * exactly what the linker reports as "invalid shdr offset/size".
     * Never throws; returns "missing" / "unreadable: ..." instead.
     */
    public static String describeSoFile(File libFile) {
        if (libFile == null || !libFile.isFile()) {
            return "missing";
        }
        long size = libFile.length();
        FileInputStream in = null;
        try {
            in = new FileInputStream(libFile);
            byte[] header = new byte[64];
            int read = 0;
            while (read < header.length) {
                int n = in.read(header, read, header.length - read);
                if (n == -1) {
                    break;
                }
                read += n;
            }
            if (read < 16 || header[0] != 0x7F || header[1] != 'E'
                    || header[2] != 'L' || header[3] != 'F') {
                return "size=" + size + " not-elf (first bytes unreadable)";
            }
            int elfClass = header[4] & 0xFF;
            long shoff;
            int shentsize;
            int shnum;
            if (elfClass == 2) {
                // ELF64: e_shoff @ 0x20 (8 bytes), e_shentsize @ 0x3A, e_shnum @ 0x3C.
                if (read < 64) {
                    return "size=" + size + " class=64 header-truncated read=" + read;
                }
                shoff = readLe64(header, 0x20);
                shentsize = readLe16(header, 0x3A);
                shnum = readLe16(header, 0x3C);
            } else if (elfClass == 1) {
                // ELF32: e_shoff @ 0x20 (4 bytes), e_shentsize @ 0x2E, e_shnum @ 0x30.
                if (read < 52) {
                    return "size=" + size + " class=32 header-truncated read=" + read;
                }
                shoff = readLe32(header, 0x20);
                shentsize = readLe16(header, 0x2E);
                shnum = readLe16(header, 0x30);
            } else {
                return "size=" + size + " unknown-elf-class=" + elfClass;
            }
            String result = "size=" + size + " class=" + (elfClass == 2 ? 64 : 32)
                    + " e_shoff=" + shoff + " e_shentsize=" + shentsize + " e_shnum=" + shnum;
            long shdrEnd = shoff + (long) shentsize * shnum;
            if (shnum > 0 && shdrEnd > size) {
                result += " TRUNCATED shdr-end=" + shdrEnd + " > size=" + size;
            }
            return result;
        } catch (Throwable t) {
            return "size=" + size + " unreadable: " + t.getMessage();
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static int readLe16(byte[] buf, int off) {
        return (buf[off] & 0xFF) | ((buf[off + 1] & 0xFF) << 8);
    }

    private static long readLe32(byte[] buf, int off) {
        return (buf[off] & 0xFFL) | ((buf[off + 1] & 0xFFL) << 8)
                | ((buf[off + 2] & 0xFFL) << 16) | ((buf[off + 3] & 0xFFL) << 24);
    }

    private static long readLe64(byte[] buf, int off) {
        return readLe32(buf, off) | (readLe32(buf, off + 4) << 32);
    }

    /**
     * Expected size/CRC of one .so entry inside an APK, for the
     * UnsatisfiedLinkError diagnostic ("libmmkv.so: expected
     * size=... crc=..."). Returns null when the APK cannot be read
     * or has no such entry. Never throws.
     */
    public static String expectedSoInfo(File apk, String libName) {
        if (apk == null || libName == null) {
            return null;
        }
        try {
            ZipFile zipfile = new ZipFile(apk.getAbsolutePath());
            try {
                Enumeration e = zipfile.entries();
                while (e.hasMoreElements()) {
                    ZipEntry entry = (ZipEntry) e.nextElement();
                    String name = entry.getName();
                    if (name.endsWith("/" + libName) && name.endsWith(".so")) {
                        return "expected size=" + entry.getSize() + " crc=" + entry.getCrc();
                    }
                }
            } finally {
                try {
                    zipfile.close();
                } catch (IOException ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * Pull the first ".../*.so" path out of an exception message
     * (e.g. the dlopen path in an UnsatisfiedLinkError). Returns null
     * when the message names no .so file. Never throws.
     */
    public static String extractSoPath(String message) {
        if (message == null) {
            return null;
        }
        try {
            int end = message.indexOf(".so");
            if (end < 0) {
                return null;
            }
            end += 3;
            int start = end;
            while (start > 0) {
                char c = message.charAt(start - 1);
                if (c == ' ' || c == '"' || c == '\'' || c == '(' || c == '[') {
                    break;
                }
                start--;
            }
            String path = message.substring(start, end);
            if (path.indexOf('/') < 0) {
                return null;
            }
            return path;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Patch 42: {@code read() > 0} silently ended the copy when
     * read() returned 0; {@code != -1} is the correct EOF test.
     * The caller owns {@code output} (it must fsync before closing),
     * so this method flushes it but does NOT close it; the input
     * is always closed (try/finally — the old code leaked an
     * unflushed truncated prefix when read() threw).
     */
    private static void copySo(byte[] buffer, InputStream input, OutputStream output) throws IOException {
        BufferedInputStream bufferedInput = new BufferedInputStream(input);
        BufferedOutputStream bufferedOutput = new BufferedOutputStream(output);
        try {
            int count;
            while ((count = bufferedInput.read(buffer)) != -1) {
                bufferedOutput.write(buffer, 0, count);
            }
            bufferedOutput.flush();
        } finally {
            try {
                bufferedInput.close();
            } catch (IOException ignored) {
            }
            try {
                input.close();
            } catch (IOException ignored) {
            }
        }
    }
}
