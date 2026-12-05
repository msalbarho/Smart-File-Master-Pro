package com.smartfilemaster.pro.network

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.security.bc.BCSecurityProvider
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.FTPSClient
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Duration
import java.util.EnumSet
import java.util.concurrent.TimeUnit

/** Why a remote operation failed, mapped to a user-facing message by the UI. */
enum class RemoteErrorKind { CONNECT, AUTH, SHARE, NOT_FOUND, PERMISSION, IO }

class RemoteException(val kind: RemoteErrorKind, message: String?, cause: Throwable? = null) : IOException(message, cause)

/** Blocking remote file operations. Call from a background dispatcher only. */
interface RemoteFileClient : Closeable {
    val isConnected: Boolean
    fun initialPath(): String
    fun list(path: String): List<RemoteEntry>
    fun download(path: String, output: OutputStream, onBytes: (Int) -> Unit)
    fun upload(input: InputStream, path: String, onBytes: (Int) -> Unit)
    fun mkdir(path: String)
    fun rename(from: String, to: String)
    fun delete(entry: RemoteEntry)

    companion object {
        fun open(connection: NetworkConnection): RemoteFileClient = when (connection.protocol) {
            NetworkProtocol.SMB -> SmbRemoteClient(connection)
            NetworkProtocol.FTP, NetworkProtocol.FTPS -> FtpRemoteClient(connection)
        }
    }
}

internal fun copyStream(input: InputStream, output: OutputStream, onBytes: (Int) -> Unit) {
    val buffer = ByteArray(128 * 1024)
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        output.write(buffer, 0, read)
        onBytes(read)
    }
    output.flush()
}

class SmbRemoteClient(private val connection: NetworkConnection) : RemoteFileClient {
    private val client: SMBClient
    private val smbConnection: Connection
    private val session: Session
    private val share: DiskShare

    init {
        if (connection.share.isBlank()) throw RemoteException(RemoteErrorKind.SHARE, "No share name")
        val config = SmbConfig.builder()
            .withSecurityProvider(BCSecurityProvider())
            .withTimeout(30, TimeUnit.SECONDS)
            .withSoTimeout(60, TimeUnit.SECONDS)
            .build()
        client = SMBClient(config)
        smbConnection = try {
            client.connect(connection.host, connection.port)
        } catch (e: Exception) {
            client.close()
            throw RemoteException(RemoteErrorKind.CONNECT, e.message, e)
        }
        session = try {
            if (connection.anonymous) {
                runCatching { smbConnection.authenticate(AuthenticationContext.anonymous()) }
                    .getOrElse { smbConnection.authenticate(AuthenticationContext.guest()) }
            } else {
                val (domain, user) = splitDomainUser(connection.username)
                smbConnection.authenticate(AuthenticationContext(user, connection.password.toCharArray(), domain))
            }
        } catch (e: Exception) {
            runCatching { smbConnection.close() }
            client.close()
            throw RemoteException(RemoteErrorKind.AUTH, e.message, e)
        }
        share = try {
            session.connectShare(connection.share.trim('/', '\\')) as? DiskShare
                ?: throw RemoteException(RemoteErrorKind.SHARE, "Not a disk share")
        } catch (e: RemoteException) {
            close(); throw e
        } catch (e: Exception) {
            close(); throw RemoteException(RemoteErrorKind.SHARE, e.message, e)
        }
    }

    private fun splitDomainUser(raw: String): Pair<String?, String> {
        val idx = raw.indexOf('\\')
        return if (idx > 0) raw.substring(0, idx) to raw.substring(idx + 1) else null to raw
    }

    private fun smbPath(path: String): String = RemotePaths.normalize(path).trimStart('/').replace('/', '\\')

    override val isConnected: Boolean get() = runCatching { share.isConnected && smbConnection.isConnected }.getOrDefault(false)

    override fun initialPath(): String = "/"

    override fun list(path: String): List<RemoteEntry> = wrap {
        share.list(smbPath(path)).filter { it.fileName != "." && it.fileName != ".." }.map { info ->
            val isDir = (info.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value) != 0L
            RemoteEntry(
                name = info.fileName,
                path = RemotePaths.child(path, info.fileName),
                isDirectory = isDir,
                size = if (isDir) 0L else info.endOfFile,
                modified = runCatching { info.lastWriteTime.toEpochMillis() }.getOrDefault(0L),
            )
        }
    }

    override fun download(path: String, output: OutputStream, onBytes: (Int) -> Unit) = wrap {
        share.openFile(
            smbPath(path), EnumSet.of(AccessMask.GENERIC_READ), null, SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_OPEN, null,
        ).use { file -> file.inputStream.use { copyStream(it, output, onBytes) } }
    }

    override fun upload(input: InputStream, path: String, onBytes: (Int) -> Unit) = wrap {
        share.openFile(
            smbPath(path), EnumSet.of(AccessMask.GENERIC_WRITE), EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
            SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OVERWRITE_IF, EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE),
        ).use { file -> file.outputStream.use { copyStream(input, it, onBytes) } }
    }

    override fun mkdir(path: String) = wrap { share.mkdir(smbPath(path)) }

    override fun rename(from: String, to: String) = wrap {
        share.open(
            smbPath(from), EnumSet.of(AccessMask.DELETE, AccessMask.GENERIC_READ), null, SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_OPEN, null,
        ).use { entry -> entry.rename(smbPath(to), false) }
    }

    override fun delete(entry: RemoteEntry) = wrap {
        if (entry.isDirectory) share.rmdir(smbPath(entry.path), true) else share.rm(smbPath(entry.path))
    }

    private inline fun <T> wrap(block: () -> T): T = try {
        block()
    } catch (e: RemoteException) {
        throw e
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: com.hierynomus.mssmb2.SMBApiException) {
        val kind = when (e.status) {
            com.hierynomus.mserref.NtStatus.STATUS_ACCESS_DENIED -> RemoteErrorKind.PERMISSION
            com.hierynomus.mserref.NtStatus.STATUS_OBJECT_NAME_NOT_FOUND,
            com.hierynomus.mserref.NtStatus.STATUS_OBJECT_PATH_NOT_FOUND -> RemoteErrorKind.NOT_FOUND
            else -> RemoteErrorKind.IO
        }
        throw RemoteException(kind, e.status?.name ?: e.message, e)
    } catch (e: Exception) {
        throw RemoteException(RemoteErrorKind.IO, e.message, e)
    }

    override fun close() {
        runCatching { share.close() }
        runCatching { session.close() }
        runCatching { smbConnection.close() }
        runCatching { client.close() }
    }
}

class FtpRemoteClient(private val connection: NetworkConnection) : RemoteFileClient {
    private val ftp: FTPClient = if (connection.protocol == NetworkProtocol.FTPS) FTPSClient("TLS", false) else FTPClient()
    private val startPath: String

    init {
        ftp.controlEncoding = "UTF-8"
        ftp.connectTimeout = 20_000
        ftp.setDefaultTimeout(30_000)
        try {
            ftp.connect(connection.host, connection.port)
            if (!FTPReply.isPositiveCompletion(ftp.replyCode)) throw IOException(ftp.replyString?.trim())
            ftp.soTimeout = 60_000
        } catch (e: Exception) {
            runCatching { ftp.disconnect() }
            throw RemoteException(RemoteErrorKind.CONNECT, e.message, e)
        }
        val user = if (connection.anonymous || connection.username.isBlank()) "anonymous" else connection.username
        val pass = if (connection.anonymous || connection.username.isBlank()) "anonymous@" else connection.password
        val loggedIn = runCatching { ftp.login(user, pass) }.getOrDefault(false)
        if (!loggedIn) {
            val reply = ftp.replyString?.trim()
            runCatching { ftp.disconnect() }
            throw RemoteException(RemoteErrorKind.AUTH, reply)
        }
        try {
            if (ftp is FTPSClient) {
                ftp.execPBSZ(0)
                ftp.execPROT("P")
            }
            runCatching { ftp.sendCommand("OPTS UTF8 ON") }
            ftp.enterLocalPassiveMode()
            ftp.setFileType(FTP.BINARY_FILE_TYPE)
            ftp.setDataTimeout(Duration.ofSeconds(60))
            ftp.setControlKeepAliveTimeout(Duration.ofSeconds(20))
            startPath = RemotePaths.normalize(ftp.printWorkingDirectory() ?: "/")
        } catch (e: Exception) {
            runCatching { ftp.disconnect() }
            throw RemoteException(RemoteErrorKind.CONNECT, e.message, e)
        }
    }

    override val isConnected: Boolean get() = ftp.isConnected && runCatching { ftp.sendNoOp() }.getOrDefault(false)

    override fun initialPath(): String = startPath

    private fun fail(kind: RemoteErrorKind = RemoteErrorKind.IO): Nothing {
        val k = when (ftp.replyCode) {
            530, 532 -> RemoteErrorKind.AUTH
            550 -> if (kind == RemoteErrorKind.IO) RemoteErrorKind.NOT_FOUND else kind
            553 -> RemoteErrorKind.PERMISSION
            else -> kind
        }
        throw RemoteException(k, ftp.replyString?.trim())
    }

    private fun check(ok: Boolean, kind: RemoteErrorKind = RemoteErrorKind.IO) {
        if (!ok) fail(kind)
    }

    override fun list(path: String): List<RemoteEntry> = wrap {
        val files = ftp.listFiles(RemotePaths.normalize(path)) ?: fail()
        if (files.isEmpty() && FTPReply.isNegativePermanent(ftp.replyCode)) fail()
        files.filterNotNull().filter { it.name != "." && it.name != ".." }.map { f ->
            val name = f.name.substringAfterLast('/')
            RemoteEntry(
                name = name,
                path = RemotePaths.child(path, name),
                isDirectory = f.isDirectory,
                size = if (f.isDirectory) 0L else f.size.coerceAtLeast(0L),
                modified = f.timestamp?.timeInMillis ?: 0L,
            )
        }
    }

    override fun download(path: String, output: OutputStream, onBytes: (Int) -> Unit) = wrap {
        val stream = ftp.retrieveFileStream(RemotePaths.normalize(path)) ?: fail()
        try {
            stream.use { copyStream(it, output, onBytes) }
        } catch (e: Throwable) {
            runCatching { ftp.completePendingCommand() }
            throw e
        }
        check(ftp.completePendingCommand())
    }

    override fun upload(input: InputStream, path: String, onBytes: (Int) -> Unit) = wrap {
        val stream = ftp.storeFileStream(RemotePaths.normalize(path)) ?: fail(RemoteErrorKind.PERMISSION)
        try {
            stream.use { copyStream(input, it, onBytes) }
        } catch (e: Throwable) {
            runCatching { ftp.completePendingCommand() }
            throw e
        }
        check(ftp.completePendingCommand())
    }

    override fun mkdir(path: String) = wrap { check(ftp.makeDirectory(RemotePaths.normalize(path)), RemoteErrorKind.PERMISSION) }

    override fun rename(from: String, to: String) = wrap {
        check(ftp.rename(RemotePaths.normalize(from), RemotePaths.normalize(to)), RemoteErrorKind.PERMISSION)
    }

    override fun delete(entry: RemoteEntry) = wrap { deleteRecursive(entry) }

    private fun deleteRecursive(entry: RemoteEntry) {
        if (entry.isDirectory) {
            list(entry.path).forEach { deleteRecursive(it) }
            check(ftp.removeDirectory(entry.path), RemoteErrorKind.PERMISSION)
        } else {
            check(ftp.deleteFile(entry.path), RemoteErrorKind.PERMISSION)
        }
    }

    private inline fun <T> wrap(block: () -> T): T = try {
        block()
    } catch (e: RemoteException) {
        throw e
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: org.apache.commons.net.ftp.FTPConnectionClosedException) {
        throw RemoteException(RemoteErrorKind.CONNECT, e.message, e)
    } catch (e: Exception) {
        throw RemoteException(RemoteErrorKind.IO, e.message, e)
    }

    override fun close() {
        runCatching { if (ftp.isConnected) ftp.logout() }
        runCatching { ftp.disconnect() }
    }
}
