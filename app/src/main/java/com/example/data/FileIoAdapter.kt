package com.example.data

import android.os.Build
import android.os.StatFs
import android.system.Os
import android.system.OsConstants
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.security.MessageDigest

enum class MoveNoReplaceResult {
    SUCCESS,
    ALREADY_EXISTS,
    FAILED,
}

/**
 * Abstraction over filesystem primitives so the operations engine can be unit-tested
 * with deterministic fault injection (read/write/sync/verify/space/delete/symlink/cross-fs failures).
 */
interface FileIoAdapter {
    fun exists(file: File): Boolean
    fun isDirectory(file: File): Boolean
    fun isFile(file: File): Boolean
    fun canRead(file: File): Boolean
    fun canWrite(file: File): Boolean
    fun isSymbolicLink(file: File): Boolean
    fun length(file: File): Long
    fun lastModified(file: File): Long
    fun setLastModified(file: File, timeMillis: Long): Boolean
    fun listFilesStrict(dir: File): List<File>?
    fun mkdirs(dir: File): Boolean
    fun createNewFileExclusive(file: File): Boolean
    fun isSameFilesystem(a: File, b: File): Boolean
    fun renameTo(src: File, dest: File): Boolean
    fun moveNoReplace(src: File, dest: File): MoveNoReplaceResult
    fun delete(file: File): Boolean
    fun canonicalPath(file: File): String
    fun canonicalPathStrict(file: File): String?
    fun usableSpaceBytes(dir: File): Long?
    fun openInputStream(file: File): InputStream
    fun openOutputStream(file: File, syncOnClose: Boolean = true): OutputStream
    fun computeSha256(file: File, isCancelled: () -> Boolean = { false }): String?
}

class LocalFileIoAdapter : FileIoAdapter {

    override fun exists(file: File): Boolean = file.exists()

    override fun isDirectory(file: File): Boolean = file.isDirectory

    override fun isFile(file: File): Boolean = file.isFile

    override fun canRead(file: File): Boolean = file.canRead()

    override fun canWrite(file: File): Boolean = file.canWrite()

    override fun isSymbolicLink(file: File): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O || Build.VERSION.SDK_INT == 0) {
            runCatching { Files.isSymbolicLink(file.toPath()) }.getOrDefault(false)
        } else {
            runCatching {
                val canonParent = file.parentFile?.canonicalFile ?: return@runCatching false
                val fileInCanonDir = File(canonParent, file.name)
                fileInCanonDir.canonicalFile != fileInCanonDir.absoluteFile
            }.getOrDefault(false)
        }
    }

    override fun length(file: File): Long = file.length()

    override fun lastModified(file: File): Long = file.lastModified()

    override fun setLastModified(file: File, timeMillis: Long): Boolean {
        return if (timeMillis > 0L) file.setLastModified(timeMillis) else true
    }

    override fun listFilesStrict(dir: File): List<File>? {
        return dir.listFiles()?.toList()
    }

    override fun mkdirs(dir: File): Boolean = dir.mkdirs()

    override fun createNewFileExclusive(file: File): Boolean {
        return try {
            file.createNewFile()
        } catch (_: IOException) {
            false
        }
    }

    /**
     * Checks whether [a] and [b] reside on the same underlying filesystem/mount so native
     * rename optimizations never silently fall back to provider-level cross-FS copy+delete.
     */
    override fun isSameFilesystem(a: File, b: File): Boolean {
        return try {
            val targetA = existingAncestor(a) ?: return false
            val targetB = existingAncestor(b) ?: return false
            if (Build.VERSION.SDK_INT != 0) {
                // Android may restrict the mount-table reads behind Files.getFileStore().
                val statA = Os.stat(targetA.absolutePath)
                val statB = Os.stat(targetB.absolutePath)
                statA.st_dev == statB.st_dev
            } else {
                Files.getFileStore(targetA.toPath()) == Files.getFileStore(targetB.toPath())
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun existingAncestor(file: File): File? {
        val canon = canonicalPathStrict(file) ?: return null
        return generateSequence(File(canon)) { it.parentFile }.firstOrNull { it.exists() }
    }

    override fun renameTo(src: File, dest: File): Boolean = src.renameTo(dest)

    /**
     * Publishes [src] to [dest] without replacing an existing destination and strictly within
     * the same filesystem:
     * 1. Rejects cross-filesystem or uncertain filesystem moves conservatively (`FAILED`).
     * 2. For regular files, attempts kernel-atomic `link()` (`EEXIST` prevents overwriting an
     *    externally created destination on API 24-36), then unlinks [src].
     * 3. On filesystems that forbid hardlinks (e.g., FUSE/FAT32 on Android shared storage) or for
     *    directories, re-checks destination absence and executes same-filesystem `Files.move()`
     *    (API 26+) or `File.renameTo()` (API 24-25). Note: on filesystems without `link()` or
     *    `RENAME_NOREPLACE`, an external-process creation in the check-to-rename window remains an
     *    unavoidable OS-level limitation.
     */
    override fun moveNoReplace(src: File, dest: File): MoveNoReplaceResult {
        if (dest.exists() || isSymbolicLink(dest)) {
            return MoveNoReplaceResult.ALREADY_EXISTS
        }
        val srcParent = src.parentFile ?: return MoveNoReplaceResult.FAILED
        val destParent = dest.parentFile ?: return MoveNoReplaceResult.FAILED
        if (!isSameFilesystem(srcParent, destParent)) {
            return MoveNoReplaceResult.FAILED
        }

        if (!isSymbolicLink(src) && isFile(src)) {
            val linkOutcome = tryAtomicHardLinkMove(src, dest)
            if (linkOutcome != null) {
                return linkOutcome
            }
        }

        if (dest.exists() || isSymbolicLink(dest)) {
            return MoveNoReplaceResult.ALREADY_EXISTS
        }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O || Build.VERSION.SDK_INT == 0) {
            try {
                Files.move(src.toPath(), dest.toPath())
                MoveNoReplaceResult.SUCCESS
            } catch (_: FileAlreadyExistsException) {
                MoveNoReplaceResult.ALREADY_EXISTS
            } catch (_: Exception) {
                MoveNoReplaceResult.FAILED
            }
        } else {
            if (src.renameTo(dest)) {
                MoveNoReplaceResult.SUCCESS
            } else if (dest.exists() || isSymbolicLink(dest)) {
                MoveNoReplaceResult.ALREADY_EXISTS
            } else {
                MoveNoReplaceResult.FAILED
            }
        }
    }

    private fun tryAtomicHardLinkMove(src: File, dest: File): MoveNoReplaceResult? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O || Build.VERSION.SDK_INT == 0) {
            try {
                Files.createLink(dest.toPath(), src.toPath())
                if (src.delete()) {
                    MoveNoReplaceResult.SUCCESS
                } else {
                    dest.delete()
                    MoveNoReplaceResult.FAILED
                }
            } catch (_: FileAlreadyExistsException) {
                MoveNoReplaceResult.ALREADY_EXISTS
            } catch (_: UnsupportedOperationException) {
                null
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                null
            }
        } else {
            try {
                Os.link(src.absolutePath, dest.absolutePath)
                if (src.delete()) {
                    MoveNoReplaceResult.SUCCESS
                } else {
                    dest.delete()
                    MoveNoReplaceResult.FAILED
                }
            } catch (e: android.system.ErrnoException) {
                if (e.errno == OsConstants.EEXIST) {
                    MoveNoReplaceResult.ALREADY_EXISTS
                } else {
                    null
                }
            } catch (_: Throwable) {
                null
            }
        }
    }

    override fun delete(file: File): Boolean = file.delete()

    override fun canonicalPath(file: File): String {
        return canonicalPathStrict(file) ?: file.absolutePath
    }

    override fun canonicalPathStrict(file: File): String? {
        return try {
            file.canonicalPath
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    override fun usableSpaceBytes(dir: File): Long? {
        return try {
            val target = generateSequence(dir) { it.parentFile }.firstOrNull { it.exists() } ?: dir
            val stat = StatFs(target.absolutePath)
            val total = stat.totalBytes
            if (total <= 0L) null else stat.availableBytes
        } catch (_: Exception) {
            val usable = dir.usableSpace
            if (usable > 0L) usable else null
        }
    }

    override fun openInputStream(file: File): InputStream {
        return BufferedInputStream(FileInputStream(file), BUFFER_SIZE)
    }

    override fun openOutputStream(file: File, syncOnClose: Boolean): OutputStream {
        val fos = FileOutputStream(file)
        val bos = BufferedOutputStream(fos, BUFFER_SIZE)
        return object : OutputStream() {
            override fun write(b: Int) = bos.write(b)
            override fun write(b: ByteArray, off: Int, len: Int) = bos.write(b, off, len)
            override fun flush() = bos.flush()
            override fun close() {
                var primaryError: Throwable? = null
                try {
                    bos.flush()
                    if (syncOnClose) {
                        fos.fd.sync()
                    }
                } catch (t: Throwable) {
                    primaryError = t
                } finally {
                    try {
                        bos.close()
                    } catch (closeErr: Throwable) {
                        if (primaryError == null) {
                            primaryError = closeErr
                        } else {
                            primaryError.addSuppressed(closeErr)
                        }
                    }
                }
                if (primaryError != null) {
                    throw primaryError
                }
            }
        }
    }

    override fun computeSha256(file: File, isCancelled: () -> Boolean): String? {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_SIZE)
        openInputStream(file).use { input ->
            var read: Int
            while (input.read(buffer).also { read = it } != -1) {
                if (isCancelled()) return null
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val BUFFER_SIZE = 64 * 1024
    }
}
