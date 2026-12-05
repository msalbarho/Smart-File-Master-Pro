package com.smartfilemaster.pro.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.network.NetworkConnection
import com.smartfilemaster.pro.network.NetworkProtocol
import com.smartfilemaster.pro.network.RemoteEntry
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import com.smartfilemaster.pro.util.FileFormatters
import com.smartfilemaster.pro.viewmodel.NetworkUiState
import com.smartfilemaster.pro.viewmodel.NetworkViewModel
import java.io.File

@Composable
fun NetworkScreen(
    viewModel: NetworkViewModel,
    initialLocalPath: String?,
    onLocalFolderChanged: (String) -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) { viewModel.messages.collect { onShowMessage(it) } }
    LaunchedEffect(initialLocalPath) {
        if (!initialLocalPath.isNullOrBlank() && File(initialLocalPath).isDirectory) viewModel.openLocal(initialLocalPath)
    }
    var editing by remember { mutableStateOf<NetworkConnection?>(null) }
    var creating by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<NetworkConnection?>(null) }

    Box(modifier = Modifier.fillMaxSize().testTag("network_screen")) {
        if (state.active == null) {
            ConnectionList(
                state = state,
                onAdd = { creating = true },
                onConnect = { viewModel.connect(it) },
                onEdit = { editing = it },
                onDelete = { pendingDelete = it },
            )
        } else {
            BrowserPanes(state, viewModel, onLocalFolderChanged)
        }
    }

    if (creating || editing != null) {
        ConnectionEditorDialog(
            initial = editing,
            onDismiss = { creating = false; editing = null },
            onSave = { viewModel.saveConnection(it); creating = false; editing = null },
        )
    }
    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.net_delete_connection_title)) },
            text = { Text(stringResource(R.string.net_delete_connection_message, target.displayName)) },
            confirmButton = {
                TextButton(onClick = { viewModel.deleteConnection(target); pendingDelete = null }) { Text(stringResource(R.string.net_delete)) }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text(stringResource(R.string.cancel_btn)) } },
        )
    }
}

@Composable
private fun ConnectionList(
    state: NetworkUiState,
    onAdd: () -> Unit,
    onConnect: (NetworkConnection) -> Unit,
    onEdit: (NetworkConnection) -> Unit,
    onDelete: (NetworkConnection) -> Unit,
) {
    val colors = LocalAppColors.current
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Lan, contentDescription = null, tint = colors.activeAccent)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.net_title), style = MaterialTheme.typography.titleLarge, color = colors.textPrimary, modifier = Modifier.weight(1f))
            Button(onClick = onAdd, modifier = Modifier.testTag("net_add_connection")) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.net_add_connection))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.net_intro), style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
        Spacer(Modifier.height(12.dp))
        if (state.connecting) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
        }
        state.error?.let { ErrorBanner(it) }
        if (state.connections.isEmpty()) {
            Text(stringResource(R.string.net_no_connections), color = colors.textSecondary, modifier = Modifier.padding(vertical = 24.dp))
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.connections, key = { it.id }) { c ->
                Card(
                    modifier = Modifier.fillMaxWidth().clickable(enabled = !state.connecting) { onConnect(c) },
                    colors = CardDefaults.cardColors(containerColor = colors.listSurface),
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Lan, contentDescription = null, tint = colors.activeAccent)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(c.displayName, fontWeight = FontWeight.SemiBold, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                c.summary,
                                style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
                                color = colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { onEdit(c) }) { Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.net_edit)) }
                        IconButton(onClick = { onDelete(c) }) { Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.net_delete)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ErrorBanner(text: String) {
    Text(
        text,
        color = MaterialTheme.colorScheme.onErrorContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(8.dp))
            .padding(10.dp)
            .testTag("net_error"),
    )
}

@Composable
private fun BrowserPanes(state: NetworkUiState, viewModel: NetworkViewModel, onLocalFolderChanged: (String) -> Unit) {
    val colors = LocalAppColors.current
    var newFolder by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<RemoteEntry?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val active = state.active ?: return

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Lan, contentDescription = null, tint = colors.activeAccent)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(active.displayName, fontWeight = FontWeight.SemiBold, color = colors.textPrimary, maxLines = 1)
                Text(active.summary, style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr), color = colors.textSecondary, maxLines = 1)
            }
            OutlinedButton(onClick = { viewModel.disconnect() }, modifier = Modifier.testTag("net_disconnect")) {
                Icon(Icons.Rounded.LinkOff, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.net_disconnect))
            }
        }
        if (state.connecting) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.error?.let { Box(Modifier.padding(horizontal = 12.dp)) { ErrorBanner(it) } }
        state.transfer?.let { t ->
            Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${t.label}: ${t.currentName}", modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { viewModel.cancelTransfer() }) { Text(stringResource(R.string.cancel_btn)) }
                    }
                    LinearProgressIndicator(progress = { t.fraction }, modifier = Modifier.fillMaxWidth())
                    Text(
                        "${FileFormatters.formatSize(t.bytesDone)} / ${FileFormatters.formatSize(t.totalBytes)}",
                        style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
                        color = colors.textSecondary,
                    )
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 600.dp
            val remotePane: @Composable (Modifier) -> Unit = { m ->
                PaneFrame(
                    modifier = m,
                    icon = Icons.Rounded.Lan,
                    title = stringResource(R.string.net_remote_pane),
                    path = state.remotePath,
                    loading = state.remoteLoading,
                    onUp = { viewModel.remoteUp() },
                    onRefresh = { viewModel.refreshRemote() },
                    extraActions = {
                        IconButton(onClick = { newFolder = true }) { Icon(Icons.Rounded.CreateNewFolder, contentDescription = stringResource(R.string.net_new_folder)) }
                    },
                    selectionBar = if (state.remoteSelection.isNotEmpty()) {
                        {
                            SelectionBar(count = state.remoteSelection.size, onClear = { viewModel.clearRemoteSelection() }) {
                                Button(
                                    onClick = { viewModel.downloadSelection(onLocalFolderChanged) },
                                    enabled = state.transfer == null,
                                    modifier = Modifier.testTag("net_download"),
                                ) {
                                    Icon(Icons.Rounded.Download, contentDescription = null)
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.net_download_to_local))
                                }
                                if (state.remoteSelection.size == 1) {
                                    IconButton(onClick = { renameTarget = state.remoteEntries.firstOrNull { it.path in state.remoteSelection } }) {
                                        Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.net_rename))
                                    }
                                }
                                IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.net_delete)) }
                            }
                        }
                    } else null,
                ) {
                    if (!state.remoteLoading && state.remoteEntries.isEmpty()) EmptyHint()
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(state.remoteEntries, key = { it.path }) { e ->
                            EntryRow(
                                name = e.name,
                                isDirectory = e.isDirectory,
                                detail = if (e.isDirectory) "" else FileFormatters.formatSize(e.size),
                                selected = e.path in state.remoteSelection,
                                onToggle = { viewModel.toggleRemoteSelection(e) },
                                onOpen = { if (e.isDirectory) viewModel.openRemote(e.path) else viewModel.toggleRemoteSelection(e) },
                            )
                        }
                    }
                }
            }
            val localPane: @Composable (Modifier) -> Unit = { m ->
                PaneFrame(
                    modifier = m,
                    icon = Icons.Rounded.PhoneAndroid,
                    title = stringResource(R.string.net_local_pane),
                    path = state.localPath,
                    loading = false,
                    onUp = { viewModel.localUp() },
                    onRefresh = { viewModel.refreshLocal() },
                    extraActions = {},
                    selectionBar = if (state.localSelection.isNotEmpty()) {
                        {
                            SelectionBar(count = state.localSelection.size, onClear = { viewModel.openLocal(state.localPath) }) {
                                Button(
                                    onClick = { viewModel.uploadSelection() },
                                    enabled = state.transfer == null,
                                    modifier = Modifier.testTag("net_upload"),
                                ) {
                                    Icon(Icons.Rounded.Upload, contentDescription = null)
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.net_upload_to_remote))
                                }
                            }
                        }
                    } else null,
                ) {
                    if (state.localEntries.isEmpty()) EmptyHint()
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(state.localEntries, key = { it.absolutePath }) { f ->
                            EntryRow(
                                name = f.name,
                                isDirectory = f.isDirectory,
                                detail = if (f.isDirectory) "" else FileFormatters.formatSize(f.length()),
                                selected = f.absolutePath in state.localSelection,
                                onToggle = { viewModel.toggleLocalSelection(f) },
                                onOpen = { if (f.isDirectory) viewModel.openLocal(f.absolutePath) else viewModel.toggleLocalSelection(f) },
                            )
                        }
                    }
                }
            }
            if (wide) {
                Row(Modifier.fillMaxSize().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    remotePane(Modifier.weight(1f).fillMaxSize())
                    localPane(Modifier.weight(1f).fillMaxSize())
                }
            } else {
                Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    remotePane(Modifier.weight(1f).fillMaxWidth())
                    localPane(Modifier.weight(1f).fillMaxWidth())
                }
            }
        }
    }

    if (newFolder) {
        NameDialog(
            title = stringResource(R.string.net_new_folder),
            initial = "",
            onDismiss = { newFolder = false },
            onConfirm = { viewModel.createRemoteFolder(it); newFolder = false },
        )
    }
    renameTarget?.let { target ->
        NameDialog(
            title = stringResource(R.string.net_rename),
            initial = target.name,
            onDismiss = { renameTarget = null },
            onConfirm = { viewModel.renameRemote(target, it); renameTarget = null },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.net_delete_remote_title)) },
            text = { Text(stringResource(R.string.net_delete_remote_message, state.remoteSelection.size)) },
            confirmButton = { TextButton(onClick = { viewModel.deleteRemoteSelection(); confirmDelete = false }) { Text(stringResource(R.string.net_delete)) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel_btn)) } },
        )
    }
}

@Composable
private fun EmptyHint() {
    Text(
        stringResource(R.string.net_empty_folder),
        color = LocalAppColors.current.textSecondary,
        modifier = Modifier.padding(16.dp),
    )
}

@Composable
private fun SelectionBar(count: Int, onClear: () -> Unit, content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(LocalAppColors.current.selectionBg).padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClear) { Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.cancel_btn)) }
        Text(stringResource(R.string.net_selected_count, count), modifier = Modifier.weight(1f))
        content()
    }
}

@Composable
private fun PaneFrame(
    modifier: Modifier,
    icon: ImageVector,
    title: String,
    path: String,
    loading: Boolean,
    onUp: () -> Unit,
    onRefresh: () -> Unit,
    extraActions: @Composable () -> Unit,
    selectionBar: (@Composable () -> Unit)?,
    content: @Composable () -> Unit,
) {
    val colors = LocalAppColors.current
    Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = colors.listSurface)) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = colors.activeAccent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, fontWeight = FontWeight.SemiBold, color = colors.textPrimary, maxLines = 1)
                    Text(
                        path,
                        style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onUp) { Icon(Icons.Rounded.ArrowUpward, contentDescription = stringResource(R.string.net_up)) }
                IconButton(onClick = onRefresh) { Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.net_refresh)) }
                extraActions()
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            selectionBar?.invoke()
            HorizontalDivider(color = colors.divider)
            Box(Modifier.weight(1f)) { content() }
        }
    }
}

@Composable
private fun EntryRow(
    name: String,
    isDirectory: Boolean,
    detail: String,
    selected: Boolean,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
) {
    val colors = LocalAppColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (selected) colors.selectionBg else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(onClick = onOpen)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = selected, onCheckedChange = { onToggle() })
        Icon(
            if (isDirectory) Icons.Rounded.Folder else Icons.AutoMirrored.Rounded.InsertDriveFile,
            contentDescription = null,
            tint = if (isDirectory) colors.folderGold else colors.textSecondary,
        )
        Spacer(Modifier.width(8.dp))
        Text(name, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (detail.isNotEmpty()) {
            Text(detail, style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr), color = colors.textSecondary)
        }
    }
}

@Composable
private fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = value, onValueChange = { value = it }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onConfirm(value.trim()) }, enabled = value.isNotBlank()) { Text(stringResource(R.string.net_ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel_btn)) } },
    )
}

@Composable
private fun ConnectionEditorDialog(
    initial: NetworkConnection?,
    onDismiss: () -> Unit,
    onSave: (NetworkConnection) -> Unit,
) {
    var protocol by remember { mutableStateOf(initial?.protocol ?: NetworkProtocol.SMB) }
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var host by remember { mutableStateOf(initial?.host ?: "") }
    var port by remember { mutableStateOf((initial?.port ?: NetworkProtocol.SMB.defaultPort).toString()) }
    var share by remember { mutableStateOf(initial?.share ?: "") }
    var username by remember { mutableStateOf(initial?.username ?: "") }
    var password by remember { mutableStateOf(initial?.password ?: "") }
    var anonymous by remember { mutableStateOf(initial?.anonymous ?: false) }
    val portValue = port.toIntOrNull()
    val valid = host.isNotBlank() && portValue != null && portValue in 1..65535 &&
        (protocol != NetworkProtocol.SMB || share.isNotBlank()) && (anonymous || username.isNotBlank())

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial == null) R.string.net_add_connection else R.string.net_edit_connection)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NetworkProtocol.entries.forEach { p ->
                        FilterChip(
                            selected = protocol == p,
                            onClick = {
                                if (port == protocol.defaultPort.toString()) port = p.defaultPort.toString()
                                protocol = p
                            },
                            label = { Text(p.name) },
                            modifier = Modifier.testTag("net_protocol_${p.name}"),
                        )
                    }
                }
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(stringResource(R.string.net_field_name)) }, singleLine = true, modifier = Modifier.testTag("net_field_name"))
                OutlinedTextField(
                    value = host, onValueChange = { host = it.trim() }, label = { Text(stringResource(R.string.net_field_host)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.testTag("net_field_host"),
                )
                OutlinedTextField(
                    value = port, onValueChange = { v -> port = v.filter { it.isDigit() }.take(5) }, label = { Text(stringResource(R.string.net_field_port)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.testTag("net_field_port"),
                )
                if (protocol == NetworkProtocol.SMB) {
                    OutlinedTextField(value = share, onValueChange = { share = it.trim() }, label = { Text(stringResource(R.string.net_field_share)) }, singleLine = true, modifier = Modifier.testTag("net_field_share"))
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { anonymous = !anonymous }) {
                    Checkbox(checked = anonymous, onCheckedChange = { anonymous = it }, modifier = Modifier.testTag("net_field_anonymous"))
                    Text(stringResource(R.string.net_field_anonymous))
                }
                if (!anonymous) {
                    OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text(stringResource(R.string.net_field_user)) }, singleLine = true, modifier = Modifier.testTag("net_field_user"))
                    OutlinedTextField(
                        value = password, onValueChange = { password = it }, label = { Text(stringResource(R.string.net_field_password)) }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.testTag("net_field_password"),
                    )
                }
                Text(stringResource(R.string.net_password_note), style = MaterialTheme.typography.bodySmall, color = LocalAppColors.current.textSecondary)
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    val base = initial ?: NetworkConnection(name = "", protocol = protocol, host = "")
                    onSave(
                        base.copy(
                            name = name.trim(),
                            protocol = protocol,
                            host = host.trim(),
                            port = portValue ?: protocol.defaultPort,
                            share = if (protocol == NetworkProtocol.SMB) share.trim('/', '\\', ' ') else "",
                            username = if (anonymous) "" else username.trim(),
                            password = if (anonymous) "" else password,
                            anonymous = anonymous,
                        )
                    )
                },
                modifier = Modifier.testTag("net_save_connection"),
            ) { Text(stringResource(R.string.net_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel_btn)) } },
    )
}
