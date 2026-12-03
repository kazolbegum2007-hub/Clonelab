package com.clonelab.app.data.profile

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Patch 30: the CloneLab side of the C Lab (xCam fork) settings
 * transport.
 *
 * Why this exists: the fork's settings adapter reads its settings
 * from VirtualUserSettings inside the clone process (primary path)
 * and falls back to the LibXposed remote-preferences file (see
 * XposedInterfaceImpl.getRemotePreferences — host SharedPreferences
 * "xposed_remote_<modulePkg>_<group>"). Neither path can open a SAF
 * content:// URI — the clone process holds no SAF grant for it — so
 * a picked media file is COPIED into the host's xposed_remote dir
 * (same UID, so the clone process can read it) and only the host
 * file path is stored.
 *
 * File layout (host dataDir):
 *   xposed_remote/com.hazbu.xcam/user_<id>_camera_media.<ext>
 *   xposed_remote/com.hazbu.xcam/user_<id>_mic_audio.<ext>
 * Flat names only — openRemoteFile rejects "/" in a file name.
 * The extension is kept (xCam decides video-vs-image by the path
 * ending in ".mp4"), taken from the picked file's name or, failing
 * that, from its MIME type.
 *
 * Remote prefs: the same file the fork's fallback reads —
 * "xposed_remote_com.hazbu.xcam_user_<id>" — with xCam's own keys
 * (Constants: media_path / is_enabled / is_mirrored /
 * rotation_angle). The profile screen writes it on every save, so
 * the settings are in place BEFORE the clone launches (the fork
 * reads them at first Context attach — a later write would leave
 * mediaPath null and the hooks inert).
 *
 * Best effort throughout: a failed copy or prefs write never throws
 * into the profile screen — the caller gets null / false and shows
 * a toast. Never throws, never blocks the save.
 */
object CLabSettingsWriter {

    /** The C Lab module package — must match XposedConfig.CLAB_PACKAGE. */
    const val CLAB_PACKAGE = "com.hazbu.xcam"

    /** Remote-preferences file the fork's fallback reads for one user. */
    fun remotePrefsName(userId: Int): String = "xposed_remote_${CLAB_PACKAGE}_user_$userId"

    /**
     * Copies a picked media file into the host xposed_remote dir and
     * returns the host file's absolute path, or null on failure.
     * [kind] is "camera" or "mic" (part of the flat file name).
     * A plain file path is returned unchanged — only content://
     * URIs (and file:// URIs outside the host dir) are copied.
     */
    fun ensureHostCopy(context: Context, userId: Int, path: String?, kind: String): String? {
        if (path.isNullOrBlank()) return null
        if (!path.startsWith("content://") && !path.startsWith("file://")) {
            return path
        }
        return try {
            copyUriToHostDir(context, userId, Uri.parse(path), kind)
        } catch (e: Throwable) {
            null
        }
    }

    fun copyUriToHostDir(context: Context, userId: Int, uri: Uri, kind: String): String? {
        return try {
            val dir = File(context.applicationInfo.dataDir, "xposed_remote/$CLAB_PACKAGE")
            if (!dir.exists() && !dir.mkdirs()) return null
            val ext = extensionFor(context, uri, kind)
            val target = File(dir, "user_${userId}_${kind}_media.$ext")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(target).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var read: Int
                    while (input.read(buffer).also { read = it } >= 0) {
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            } ?: return null
            target.absolutePath
        } catch (e: Throwable) {
            null
        }
    }

    /**
     * Writes the fork's fallback settings into the remote prefs
     * file for one user, using xCam's own keys. [mediaPath] must
     * already be a host-side path (see ensureHostCopy). Returns
     * false when the write fails — the VirtualUserSettings path
     * still carries the same values into the clone process.
     */
    fun writeRemotePrefs(
        context: Context,
        userId: Int,
        cameraEnabled: Boolean,
        mediaPath: String?,
        cameraMirror: Boolean,
        cameraRotation: Int
    ): Boolean {
        return try {
            val prefs = context.getSharedPreferences(remotePrefsName(userId), Context.MODE_PRIVATE)
            prefs.edit()
                .putString("media_path", mediaPath ?: "")
                .putString("is_enabled", if (cameraEnabled) "1" else "0")
                .putString("is_mirrored", if (cameraMirror) "1" else "0")
                .putString("rotation_angle", cameraRotation.toString())
                .commit()
        } catch (e: Throwable) {
            false
        }
    }

    /**
     * Copies a plain host file (a hand-typed path the user picked
     * outside the picker) into the host xposed_remote dir, so the
     * clone process reads the copy, not the original. Returns the
     * copy's path, or the original path when no copy is needed or
     * the copy fails (the fork then reads the original path
     * best-effort).
     */
    fun copyFileToHostDir(context: Context, userId: Int, sourcePath: String, kind: String): String {
        return try {
            val source = File(sourcePath)
            if (!source.isFile) return sourcePath
            val dir = File(context.applicationInfo.dataDir, "xposed_remote/$CLAB_PACKAGE")
            if (!dir.exists() && !dir.mkdirs()) return sourcePath
            val ext = source.name.substringAfterLast('.', "")
                .takeIf { it.isNotEmpty() && it.length <= 8 }
                ?: if (kind == "mic") "mp3" else "mp4"
            val target = File(dir, "user_${userId}_${kind}_media.$ext")
            if (source.absolutePath == target.absolutePath) return target.absolutePath
            FileInputStream(source).use { input ->
                FileOutputStream(target).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var read: Int
                    while (input.read(buffer).also { read = it } >= 0) {
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }
            target.absolutePath
        } catch (e: Throwable) {
            sourcePath
        }
    }

    private fun extensionFor(context: Context, uri: Uri, kind: String): String {
        val fromName = uri.lastPathSegment
            ?.substringAfterLast('.', "")
            ?.takeIf { it.isNotEmpty() && it.length <= 8 && !it.contains('/') }
        if (fromName != null) return fromName.toLowerCase()
        val mime = try {
            context.contentResolver.getType(uri)
        } catch (e: Throwable) {
            null
        } ?: ""
        return when {
            mime.startsWith("video/") -> "mp4"
            mime.startsWith("image/") -> "jpg"
            mime.startsWith("audio/") -> "mp3"
            kind == "mic" -> "mp3"
            else -> "mp4"
        }
    }
}
