package com.smartfilemaster.pro.viewmodel

import android.app.Application
import android.os.Environment
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.network.NetworkConnection
import com.smartfilemaster.pro.network.NetworkConnectionStore
import com.smartfilemaster.pro.network.RemoteEntry
import com.smartfilemaster.pro.network.RemoteErrorKind
import com.smartfilemaster.pro.network.RemoteException
import com.smartfilemaster.pro.network.RemoteFileClient
import com.smartfilemaster.pro.network.RemotePaths
import com.smartfilemaster.pro.util.AppLanguage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

data class NetworkTransfer(
    val label: String,
    val currentName: String,
    val bytesDone: Long,
    val totalBytes: Long,
) {
    val fraction: Float get() = if (totalBytes > 0) (bytesDone.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
}

data class NetworkUiState(
    val connections: List<NetworkConnection> = emptyList(),
    val active: NetworkConnection? = null,
    val connecting: Boolean = false,
    val remotePath: String = "/",
    val remoteEntries: List<RemoteEntry> = emptyList(),
    val remoteLoading: Boolean = false,
    val remoteSelection: Set<String> = emptySet(),
    val localPath: String = "",
    val localEntries: List<File> = emptyList(),
    val localSelection: Set<String> = emptySet(),
    val transfer: NetworkTransfer? = null,
    val error: String? = null,
)

class NetworkViewModel(application: Application) : AndroidViewModel(application) {
    private val store = NetworkConnectionStore(application)
    private val _state = MutableStateFlow(NetworkUiState())
    val state: StateFlow<NetworkUiState> = _state.asStateFlow()
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val clientMutex = Mutex()
    private var client: RemoteFileClient? = null
    private var transferJob: Job? = null

    private fun str(@StringRes id: Int, vararg args: Any): String =
        AppLanguage.localizedContext(getApplication()).getString(id, *args)

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val saved = runCatching { store.load() }.getOrDefault(emptyList())
            _state.update { it.copy(connections = saved) }
        }
        openLocal(Environment.getExternalStorageDirectory().absolutePath)
    }

    fun errorText(e: Throwable): String {
        val kind = (e as? RemoteException)?.kind ?: RemoteErrorKind.IO
        val base = when (kind) {
            RemoteErrorKind.CONNECT -> str(R.string.net_err_connect)
            RemoteErrorKind.AUTH -> str(R.string.net_err_auth)
            RemoteErrorKind.SHARE -> str(R.string.net_err_share)
            RemoteErrorKind.NOT_FOUND -> str(R.string.net_err_not_found)
            RemoteErrorKind.PERMISSION -> str(R.string.net_err_permission)
            RemoteErrorKind.IO -> str(R.string.net_err_io)
        }
        val detail = e.message?.takeIf { it.isNotBlank() }?.take(160)
        return if (detail != null) "$base\n($detail)" else base
    }

    // ---- Saved connections -------------------------------------------------

    fun saveConnection(connection: NetworkConnection) {
        viewModelScope.launch(Dispatchers.IO) {
            val list = runCatching { store.upsert(connection) }.getOrElse {
                _messages.tryEmit(str(R.string.net_err_save)); return@launch
            }
            _state.update { it.copy(connections = list) }
        }
    }

    fun deleteConnection(connection: NetworkConnection) {
        viewModelScope.launch(Dispatchers.IO) {
            val list = store.delete(connection.id)
            _state.update { it.copy(connections = list) }
            if (_state.value.active?.id == connection.id) disconnect()
        }
    }

    // ---- Remote side -------------------------------------------------------

    fun connect(connection: NetworkConnection) {
        disconnect()
        _state.update { it.copy(active = connection, connecting = true, error = null, remoteEntries = emptyList(), remoteSelection = emptySet()) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val opened = clientMutex.withLock {
                    RemoteFileClient.open(connection).also { client = it }
                }
                val start = opened.initialPath()
                _state.update { it.copy(connecting = false, remotePath = start) }
                loadRemote(start)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(connecting = false, error = errorText(e)) }
            }
        }
    }

    fun disconnect() {
        transferJob?.cancel()
        val old = client
        client = null
        if (old != null) viewModelScope.launch(Dispatchers.IO) { runCatching { old.close() } }
        _state.update { it.copy(active = null, connecting = false, remoteEntries = emptyList(), remoteSelection = emptySet(), error = null, transfer = null) }
    }

    private suspend fun <T> withClient(block: (RemoteFileClient) -> T): T = clientMutex.withLock {
        val active = _state.value.active ?: throw RemoteException(RemoteErrorKind.CONNECT, null)
        var current = client
        if (current == null || !current.isConnected) {
            runCatching { current?.close() }
            current = RemoteFileClient.open(active)
            client = current
        }
        block(current)
    }

    fun openRemote(path: String) {
        viewModelScope.launch(Dispatchers.IO) { loadRemote(path) }
    }

    fun refreshRemote() = openRemote(_state.value.remotePath)

    fun remoteUp() {
        RemotePaths.parent(_state.value.remotePath)?.let { openRemote(it) }
    }

    private suspend fun loadRemote(path: String) {
        _state.update { it.copy(remoteLoading = true, error = null) }
        try {
            val entries = withClient { it.list(path) }
                .sortedWith(compareByDescending<RemoteEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
            _state.update { it.copy(remotePath = RemotePaths.normalize(path), remoteEntries = entries, remoteLoading = false, remoteSelection = emptySet()) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(remoteLoading = false, error = errorText(e)) }
        }
    }

    fun toggleRemoteSelection(entry: RemoteEntry) {
        _state.update { s ->
            s.copy(remoteSelection = if (entry.path in s.remoteSelection) s.remoteSelection - entry.path else s.remoteSelection + entry.path)
        }
    }

    fun clearRemoteSelection() = _state.update { it.copy(remoteSelection = emptySet()) }

    fun createRemoteFolder(name: String) {
        if (!RemotePaths.isValidName(name)) { _messages.tryEmit(str(R.string.net_err_invalid_name)); return }
        viewModelScope.launch(Dispatchers.IO) {
            runRemoteOp { it.mkdir(RemotePaths.child(_state.value.remotePath, name)) }
        }
    }

    fun renameRemote(entry: RemoteEntry, newName: String) {
        if (!RemotePaths.isValidName(newName)) { _messages.tryEmit(str(R.string.net_err_invalid_name)); return }
        viewModelScope.launch(Dispatchers.IO) {
            runRemoteOp { it.rename(entry.path, RemotePaths.child(RemotePaths.parent(entry.path) ?: "/", newName)) }
        }
    }

    fun deleteRemoteSelection() {
        val selected = _state.value.remoteEntries.filter { it.path in _state.value.remoteSelection }
        if (selected.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            runRemoteOp { client -> selected.forEach { client.delete(it) } }
            _messages.tryEmit(str(R.string.net_deleted_count, selected.size))
        }
    }

    private suspend fun runRemoteOp(op: (RemoteFileClient) -> Unit) {
        try {
            withClient(op)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _messages.tryEmit(errorText(e))
        }
        loadRemote(_state.value.remotePath)
    }

    // ---- Local side --------------------------------------------------------

    fun openLocal(path: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val dir = File(path)
            val children = dir.listFiles()?.toList().orEmpty()
                .filter { !it.name.startsWith(".") }
                .sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
            _state.update { it.copy(localPath = dir.absolutePath, localEntries = children, localSelection = emptySet()) }
        }
    }

    fun refreshLocal() = openLocal(_state.value.localPath)

    fun localUp() {
        val current = File(_state.value.localPath)
        val root = Environment.getExternalStorageDirectory()
        if (current.absolutePath == root.absolutePath) return
        current.parentFile?.let { openLocal(it.absolutePath) }
    }

    fun toggleLocalSelection(file: File) {
        _state.update { s ->
            s.copy(localSelection = if (file.absolutePath in s.localSelection) s.localSelection - file.absolutePath else s.localSelection + file.absolutePath)
        }
    }

    // ---- Transfers ---------------------------------------------------------

    fun cancelTransfer() {
        transferJob?.cancel()
    }

    /** Downloads the selected remote entries (recursively) into the current local folder. */
    fun downloadSelection(onLocalChanged: (String) -> Unit = {}) {
        val s = _state.value
        val selected = s.remoteEntries.filter { it.path in s.remoteSelection }
        if (selected.isEmpty() || transferJob?.isActive == true) return
        val targetDir = File(s.localPath)
        transferJob = viewModelScope.launch(Dispatchers.IO) {
            val myJob = coroutineContext[Job]!!
            val label = str(R.string.net_downloading)
            try {
                val plan = ArrayList<Pair<RemoteEntry, File>>()
                withClient { c -> selected.forEach { planDownload(c, it, targetDir, plan) } }
                val total = plan.sumOf { it.first.size }
                var done = 0L
                for ((entry, dest) in plan) {
                    coroutineContext.ensureActive()
                    if (entry.isDirectory) { dest.mkdirs(); continue }
                    dest.parentFile?.mkdirs()
                    val partial = File(dest.parentFile, dest.name + ".sfmpart")
                    try {
                        partial.outputStream().use { out ->
                            withClient { c ->
                                c.download(entry.path, out) { n ->
                                    if (!myJob.isActive) throw CancellationException()
                                    done += n
                                    _state.update { it.copy(transfer = NetworkTransfer(label, entry.name, done, total)) }
                                }
                            }
                        }
                        if (!partial.renameTo(dest)) throw RemoteException(RemoteErrorKind.IO, dest.name)
                    } finally {
                        if (partial.exists()) partial.delete()
                    }
                }
                _messages.tryEmit(str(R.string.net_download_done, plan.count { !it.first.isDirectory }))
            } catch (e: CancellationException) {
                _messages.tryEmit(str(R.string.net_transfer_cancelled))
            } catch (e: Exception) {
                _messages.tryEmit(errorText(e))
            } finally {
                _state.update { it.copy(transfer = null, remoteSelection = emptySet()) }
                openLocal(targetDir.absolutePath)
                withContext(NonCancellable + Dispatchers.Main) { onLocalChanged(targetDir.absolutePath) }
            }
        }
    }

    private fun planDownload(c: RemoteFileClient, entry: RemoteEntry, targetDir: File, plan: MutableList<Pair<RemoteEntry, File>>) {
        val dest = uniqueLocal(targetDir, entry.name, plan.map { it.second.absolutePath }.toSet())
        plan.add(entry to dest)
        if (entry.isDirectory) {
            c.list(entry.path).forEach { child -> planDownloadInto(c, child, dest, plan) }
        }
    }

    private fun planDownloadInto(c: RemoteFileClient, entry: RemoteEntry, dir: File, plan: MutableList<Pair<RemoteEntry, File>>) {
        val dest = File(dir, entry.name)
        plan.add(entry to dest)
        if (entry.isDirectory) c.list(entry.path).forEach { planDownloadInto(c, it, dest, plan) }
    }

    private fun uniqueLocal(dir: File, name: String, reserved: Set<String>): File {
        var candidate = File(dir, name)
        if (!candidate.exists() && candidate.absolutePath !in reserved) return candidate
        val base = name.substringBeforeLast('.', name)
        val ext = name.substringAfterLast('.', "").let { if (it.isNotEmpty() && it != name) ".$it" else "" }
        var i = 1
        while (candidate.exists() || candidate.absolutePath in reserved) {
            candidate = File(dir, "$base ($i)$ext"); i++
        }
        return candidate
    }

    /** Uploads the selected local files/folders (recursively) into the current remote folder. */
    fun uploadSelection() {
        val s = _state.value
        val selected = s.localEntries.filter { it.absolutePath in s.localSelection }
        if (selected.isEmpty() || s.active == null || transferJob?.isActive == true) return
        val remoteDir = s.remotePath
        transferJob = viewModelScope.launch(Dispatchers.IO) {
            val myJob = coroutineContext[Job]!!
            val label = str(R.string.net_uploading)
            try {
                val existing = withClient { c -> c.list(remoteDir).map { it.name }.toMutableSet() }
                val plan = ArrayList<Pair<File, String>>()
                selected.forEach { file ->
                    val name = uniqueRemote(file.name, existing).also { existing.add(it) }
                    planUpload(file, RemotePaths.child(remoteDir, name), plan)
                }
                val total = plan.sumOf { if (it.first.isFile) it.first.length() else 0L }
                var done = 0L
                for ((file, remote) in plan) {
                    coroutineContext.ensureActive()
                    if (file.isDirectory) { withClient { it.mkdir(remote) }; continue }
                    file.inputStream().use { input ->
                        withClient { c ->
                            c.upload(input, remote) { n ->
                                if (!myJob.isActive) throw CancellationException()
                                done += n
                                _state.update { it.copy(transfer = NetworkTransfer(label, file.name, done, total)) }
                            }
                        }
                    }
                }
                _messages.tryEmit(str(R.string.net_upload_done, plan.count { it.first.isFile }))
            } catch (e: CancellationException) {
                _messages.tryEmit(str(R.string.net_transfer_cancelled))
            } catch (e: Exception) {
                _messages.tryEmit(errorText(e))
            } finally {
                _state.update { it.copy(transfer = null, localSelection = emptySet()) }
                withContext(NonCancellable) { loadRemote(remoteDir) }
            }
        }
    }

    private fun planUpload(file: File, remote: String, plan: MutableList<Pair<File, String>>) {
        plan.add(file to remote)
        if (file.isDirectory) {
            file.listFiles()?.forEach { planUpload(it, RemotePaths.child(remote, it.name), plan) }
        }
    }

    private fun uniqueRemote(name: String, existing: Set<String>): String {
        if (name !in existing) return name
        val base = name.substringBeforeLast('.', name)
        val ext = name.substringAfterLast('.', "").let { if (it.isNotEmpty() && it != name) ".$it" else "" }
        var i = 1
        while ("$base ($i)$ext" in existing) i++
        return "$base ($i)$ext"
    }

    override fun onCleared() {
        val old = client
        client = null
        runCatching { old?.close() }
        super.onCleared()
    }
}
