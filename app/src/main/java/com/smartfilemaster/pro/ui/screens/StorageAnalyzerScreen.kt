package com.smartfilemaster.pro.ui.screens

import com.smartfilemaster.pro.ui.bilingualLabel

import androidx.compose.ui.res.pluralStringResource

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.model.CategoryBreakdownItem
import com.smartfilemaster.pro.model.FileItem
import com.smartfilemaster.pro.ui.components.FileTypeIcon
import com.smartfilemaster.pro.ui.components.GoldenFolderIcon
import com.smartfilemaster.pro.ui.components.SpecialSectionIcon
import com.smartfilemaster.pro.ui.components.SpecialSectionKind
import com.smartfilemaster.pro.model.StorageAnalysisResult
import com.smartfilemaster.pro.model.StorageBucket
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import com.smartfilemaster.pro.ui.theme.LocalSkySurfaceStyle
import com.smartfilemaster.pro.ui.theme.NotoSansArabicFontFamily
import com.smartfilemaster.pro.util.FileFormatters
import com.smartfilemaster.pro.viewmodel.AnalyzerSubScreen
import com.smartfilemaster.pro.viewmodel.StorageAnalyzerViewModel

@Composable
fun StorageAnalyzerScreen(
    viewModel: StorageAnalyzerViewModel,
    onNavigateToExplorerPath: (String) -> Unit,
    onOpenFilePreview: (FileItem) -> Unit,
    onSelectAlternativeRestoreDir: ((onDirPicked: (java.io.File) -> Unit) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val subScreen by viewModel.currentSubScreen.collectAsStateWithLifecycle()
    val pendingUnsupported by viewModel.pendingUnsupportedPermanentPaths.collectAsStateWithLifecycle()

    if (pendingUnsupported.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissPendingUnsupportedPermanent() },
            title = { Text(stringResource(R.string.trash_unsupported_title), fontFamily = NotoSansArabicFontFamily) },
            text = {
                Text(
                    stringResource(R.string.trash_unsupported_message, pendingUnsupported.size),
                    fontFamily = NotoSansArabicFontFamily,
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.confirmPermanentDeleteUnsupported() }) {
                    Text(stringResource(R.string.permanent_delete_confirm_btn), color = Color(0xFFD32F2F))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissPendingUnsupportedPermanent() }) {
                    Text(stringResource(R.string.cancel_btn))
                }
            },
        )
    }

    when (subScreen) {
        AnalyzerSubScreen.OVERVIEW -> StorageOverviewContent(
            viewModel = viewModel,
            onNavigateToExplorerPath = onNavigateToExplorerPath,
            onOpenFilePreview = onOpenFilePreview,
            modifier = modifier,
        )
        AnalyzerSubScreen.DUPLICATES -> DuplicateFinderScreen(
            viewModel = viewModel,
            onBack = { viewModel.navigateToSubScreen(AnalyzerSubScreen.OVERVIEW) },
            onNavigateToExplorerPath = onNavigateToExplorerPath,
            onOpenFilePreview = onOpenFilePreview,
            modifier = modifier,
        )
        AnalyzerSubScreen.LARGE_FILES -> LargeFilesScreen(
            viewModel = viewModel,
            onBack = { viewModel.navigateToSubScreen(AnalyzerSubScreen.OVERVIEW) },
            onNavigateToExplorerPath = onNavigateToExplorerPath,
            onOpenFilePreview = onOpenFilePreview,
            modifier = modifier,
        )
        AnalyzerSubScreen.RECYCLE_BIN -> RecycleBinScreen(
            viewModel = viewModel,
            onBack = { viewModel.navigateToSubScreen(AnalyzerSubScreen.OVERVIEW) },
            onSelectAlternativeRestoreDir = onSelectAlternativeRestoreDir,
            modifier = modifier,
        )
    }
}

@Composable
private fun StorageOverviewContent(
    viewModel: StorageAnalyzerViewModel,
    onNavigateToExplorerPath: (String) -> Unit,
    onOpenFilePreview: (FileItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAppColors.current
    val skyStyle = LocalSkySurfaceStyle.current
    val volumes by viewModel.volumes.collectAsStateWithLifecycle()
    val selectedVolume by viewModel.selectedVolume.collectAsStateWithLifecycle()
    val isAnalyzing by viewModel.isAnalyzing.collectAsStateWithLifecycle()
    val scanProgress by viewModel.scanProgress.collectAsStateWithLifecycle()
    val result by viewModel.analysisResult.collectAsStateWithLifecycle()
    val trashEntries by viewModel.trashEntries.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(skyStyle.screenBackdrop),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Volume selector chips
        if (volumes.size > 1) {
            item {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(volumes, key = { it.id }) { vol ->
                        FilterChip(
                            selected = selectedVolume?.path == vol.path,
                            onClick = { viewModel.selectVolume(vol) },
                            label = {
                                Text(
                                    vol.title,
                                    fontFamily = NotoSansArabicFontFamily,
                                    fontSize = 13.sp,
                                )
                            },
                            leadingIcon = {
                                Icon(Icons.Rounded.Storage, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                        )
                    }
                }
            }
        }

        // Progress card when scanning
        if (isAnalyzing) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = skyStyle.listSurface,
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.storage_scanning_title),
                                color = colors.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = NotoSansArabicFontFamily,
                            )
                            IconButton(
                                onClick = { viewModel.cancelStorageAnalysis() },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.cancel_btn))
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        scanProgress?.let { prog ->
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.ui_scanned_size, prog.scannedFiles, FileFormatters.formatSize(prog.scannedBytes)),
                                color = colors.textSecondary,
                                fontSize = 12.sp,
                                fontFamily = NotoSansArabicFontFamily,
                            )
                            Text(
                                text = prog.currentPath,
                                color = colors.textSecondary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        // Main Summary & Donut Chart Card
        result?.let { analysis ->
            item {
                StorageSummaryCard(
                    analysis = analysis,
                    onBucketClick = { bucket ->
                        viewModel.setLargeFilesBucketFilter(bucket)
                        viewModel.navigateToSubScreen(AnalyzerSubScreen.LARGE_FILES)
                    },
                )
            }

            // 4 Quick Action Buttons (Large Files, Duplicates, Re-analyze, Recycle Bin)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AnalyzerActionTile(
                            title = stringResource(R.string.large_files_title),
                            subtitle = pluralStringResource(R.plurals.ui_file_count, analysis.allLargeCandidates.size, analysis.allLargeCandidates.size),
                            icon = Icons.Rounded.FileOpen,
                            accentColor = colors.folderGold,
                            onClick = { viewModel.navigateToSubScreen(AnalyzerSubScreen.LARGE_FILES) },
                            modifier = Modifier.weight(1f),
                        )
                        AnalyzerActionTile(
                            title = stringResource(R.string.duplicate_files_title),
                            subtitle = stringResource(R.string.duplicate_scan_subtitle),
                            icon = Icons.Rounded.ContentCopy,
                            accentColor = colors.activeAccent,
                            onClick = { viewModel.navigateToSubScreen(AnalyzerSubScreen.DUPLICATES) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AnalyzerActionTile(
                            title = stringResource(R.string.reanalyze_btn),
                            subtitle = if (isAnalyzing) "..." else FileFormatters.formatSize(analysis.scannedFilesBytes),
                            icon = Icons.Rounded.Refresh,
                            accentColor = colors.folderGold,
                            onClick = { viewModel.startStorageAnalysis() },
                            modifier = Modifier.weight(1f),
                        )
                        AnalyzerActionTile(
                            title = stringResource(R.string.recycle_bin_title),
                            subtitle = "${trashEntries.size} • ${FileFormatters.formatSize(analysis.recycleBinBytes)}",
                            icon = Icons.Rounded.DeleteOutline,
                            accentColor = Color(0xFFEF5350),
                            onClick = { viewModel.navigateToSubScreen(AnalyzerSubScreen.RECYCLE_BIN) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Incomplete / Inaccessible warning
            if (analysis.isIncomplete || analysis.inaccessibleLocations.isNotEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFFFFF3E0).copy(alpha = if (colors.isDark) 0.16f else 0.95f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Rounded.Warning,
                                contentDescription = null,
                                tint = Color(0xFFF57C00),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (analysis.wasCancelled) {
                                        stringResource(R.string.scan_cancelled_incomplete)
                                    } else {
                                        stringResource(
                                            R.string.scan_inaccessible_warning,
                                            analysis.inaccessibleLocations.size,
                                        )
                                    },
                                    color = colors.textPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    fontFamily = NotoSansArabicFontFamily,
                                )
                            }
                        }
                    }
                }
            }

            // App storage summary (only when reliable or note)
            analysis.appStorageSummary?.let { appSummary ->
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = skyStyle.listSurface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                SpecialSectionIcon(SpecialSectionKind.INSTALLED_APPS, size = 28.dp)
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = stringResource(R.string.app_storage_label),
                                        color = colors.textPrimary,
                                        fontWeight = FontWeight.Medium,
                                        fontFamily = NotoSansArabicFontFamily,
                                        fontSize = 14.sp,
                                    )
                                    appSummary.note?.let {
                                        Text(
                                            text = it,
                                            color = colors.textSecondary,
                                            fontSize = 11.sp,
                                            fontFamily = NotoSansArabicFontFamily,
                                        )
                                    }
                                }
                            }
                            if (appSummary.isReliable) {
                                Text(
                                    text = FileFormatters.formatSize(appSummary.totalAppBytes),
                                    color = colors.textPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }

            // Largest Directories
            if (analysis.largestDirectories.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.largest_directories_title),
                        color = colors.textPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        fontFamily = NotoSansArabicFontFamily,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                items(analysis.largestDirectories.take(10), key = { it.path }) { dir ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = skyStyle.listSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onNavigateToExplorerPath(dir.path) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            GoldenFolderIcon(
                                folderName = dir.name,
                                goldColor = colors.folderGold,
                                goldDarkColor = colors.folderGoldDark,
                                modifier = Modifier.size(26.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = dir.name,
                                    color = colors.textPrimary,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = pluralStringResource(R.plurals.ui_file_count, dir.fileCount, dir.fileCount),
                                    color = colors.textSecondary,
                                    fontSize = 11.sp,
                                    fontFamily = NotoSansArabicFontFamily,
                                )
                            }
                            Text(
                                text = FileFormatters.formatSize(dir.totalBytes),
                                color = colors.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                            )
                        }
                    }
                }
            }

            // Largest Files
            if (analysis.largestFiles.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.largest_files_preview_title),
                        color = colors.textPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        fontFamily = NotoSansArabicFontFamily,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                items(analysis.largestFiles.take(10), key = { it.path }) { file ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = skyStyle.listSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onOpenFilePreview(
                                    FileItem(
                                        path = file.path,
                                        name = file.name,
                                        isDirectory = false,
                                        sizeBytes = file.sizeBytes,
                                        lastModifiedMillis = file.lastModifiedMillis,
                                        extension = file.extension,
                                        category = file.category,
                                    )
                                )
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FileTypeIcon(
                                item = FileItem(
                                    path = file.path,
                                    name = file.name,
                                    isDirectory = false,
                                    sizeBytes = file.sizeBytes,
                                    lastModifiedMillis = file.lastModifiedMillis,
                                    extension = file.extension,
                                    category = file.category,
                                ),
                                size = 28.dp,
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = file.name,
                                    color = colors.textPrimary,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = file.parentPath,
                                    color = colors.textSecondary,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = FileFormatters.formatSize(file.sizeBytes),
                                color = colors.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StorageSummaryCard(
    analysis: StorageAnalysisResult,
    onBucketClick: (StorageBucket) -> Unit,
) {
    val colors = LocalAppColors.current
    val skyStyle = LocalSkySurfaceStyle.current

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = skyStyle.listSurface,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = analysis.volume.title,
                        color = colors.textSecondary,
                        fontSize = 13.sp,
                        fontFamily = NotoSansArabicFontFamily,
                    )
                    Text(
                        text = FileFormatters.formatSize(analysis.usedVolumeBytes),
                        color = colors.textPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = stringResource(
                            R.string.storage_of_total_available,
                            FileFormatters.formatSize(analysis.totalVolumeBytes),
                            FileFormatters.formatSize(analysis.availableVolumeBytes),
                        ),
                        color = Color(0xFF26A69A),
                        fontSize = 12.sp,
                        fontFamily = NotoSansArabicFontFamily,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(
                            R.string.storage_scanned_files_note,
                            FileFormatters.formatSize(analysis.scannedFilesBytes),
                        ),
                        color = colors.textSecondary,
                        fontSize = 11.sp,
                        fontFamily = NotoSansArabicFontFamily,
                    )
                }

                // Donut Chart
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(110.dp),
                ) {
                    StorageDonutChart(
                        breakdowns = analysis.categoryBreakdowns,
                        totalBytes = analysis.totalVolumeBytes,
                        usedBytes = analysis.usedVolumeBytes,
                        trackColor = colors.divider,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "${analysis.usedPercentInt}%",
                            color = colors.textPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                        )
                        Text(
                            text = stringResource(R.string.storage_used_label),
                            color = colors.textSecondary,
                            fontSize = 10.sp,
                            fontFamily = NotoSansArabicFontFamily,
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = colors.divider)
            Spacer(Modifier.height(10.dp))

            analysis.categoryBreakdowns.forEach { item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onBucketClick(item.bucket) }
                        .padding(vertical = 6.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        bucketIcon(item.bucket),
                        contentDescription = null,
                        tint = bucketColor(item.bucket),
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = bilingualLabel(item.bucket.labelAr, item.bucket.labelEn),
                        color = colors.textPrimary,
                        fontSize = 14.sp,
                        fontFamily = NotoSansArabicFontFamily,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${String.format(java.util.Locale.US, "%.1f", item.percentageOfUsed)}%",
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(end = 10.dp),
                    )
                    Text(
                        text = FileFormatters.formatSize(item.totalBytes),
                        color = colors.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun StorageDonutChart(
    breakdowns: List<CategoryBreakdownItem>,
    totalBytes: Long,
    usedBytes: Long,
    trackColor: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.padding(6.dp)) {
        val strokeWidth = 14.dp.toPx()
        val diameter = size.minDimension - strokeWidth
        val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
        val arcSize = Size(diameter, diameter)

        drawArc(
            color = trackColor,
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt),
        )

        if (totalBytes <= 0L || usedBytes <= 0L) return@Canvas

        var startAngle = -90f
        val scannedSum = breakdowns.sumOf { it.totalBytes }.coerceAtLeast(1L)
        val totalUsedSweep = (usedBytes.toFloat() / totalBytes.toFloat() * 360f).coerceIn(0f, 360f)

        for (item in breakdowns) {
            if (item.totalBytes <= 0L) continue
            val sweep = (item.totalBytes.toFloat() / scannedSum.toFloat()) * totalUsedSweep
            if (sweep >= 1f) {
                drawArc(
                    color = bucketColor(item.bucket),
                    startAngle = startAngle,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Butt),
                )
                startAngle += sweep
            }
        }
    }
}

@Composable
private fun AnalyzerActionTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAppColors.current
    val skyStyle = LocalSkySurfaceStyle.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = skyStyle.listSurface,
        tonalElevation = 1.dp,
        modifier = modifier.clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(24.dp))
            Spacer(Modifier.height(6.dp))
            Text(
                text = title,
                color = colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                fontFamily = NotoSansArabicFontFamily,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = colors.textSecondary,
                fontSize = 11.sp,
                fontFamily = NotoSansArabicFontFamily,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

fun bucketColor(bucket: StorageBucket): Color {
    return when (bucket) {
        StorageBucket.VIDEOS -> Color(0xFF42A5F5)
        StorageBucket.IMAGES -> Color(0xFFFFCA28)
        StorageBucket.AUDIO -> Color(0xFF26A69A)
        StorageBucket.DOCUMENTS -> Color(0xFFAB47BC)
        StorageBucket.ARCHIVES -> Color(0xFFFF7043)
        StorageBucket.APK_APKS -> Color(0xFF66BB6A)
        StorageBucket.OTHER -> Color(0xFF8D6E63)
    }
}

fun bucketIcon(bucket: StorageBucket): ImageVector {
    return when (bucket) {
        StorageBucket.VIDEOS -> Icons.Rounded.VideoFile
        StorageBucket.IMAGES -> Icons.Rounded.Image
        StorageBucket.AUDIO -> Icons.Rounded.AudioFile
        StorageBucket.DOCUMENTS -> Icons.Rounded.Description
        StorageBucket.ARCHIVES -> Icons.Rounded.Archive
        StorageBucket.APK_APKS -> Icons.Rounded.Android
        StorageBucket.OTHER -> Icons.Rounded.InsertDriveFile
    }
}
