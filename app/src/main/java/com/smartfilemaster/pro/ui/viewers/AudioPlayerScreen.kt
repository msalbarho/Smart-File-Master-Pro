package com.smartfilemaster.pro.ui.viewers

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.media.AudioPlaybackState
import com.smartfilemaster.pro.media.AudioRepeatMode
import com.smartfilemaster.pro.ui.theme.BadgeAudioOrange
import com.smartfilemaster.pro.ui.theme.DangerRed
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import com.smartfilemaster.pro.ui.theme.NotoSansArabicFontFamily
import com.smartfilemaster.pro.ui.theme.RobotoFontFamily
import com.smartfilemaster.pro.util.FileFormatters
import java.io.File

@Composable
fun AudioPlayerScreen(
    state: AudioPlaybackState,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSelectTrack: (Int) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onStop: () -> Unit,
    onMinimize: () -> Unit,
) {
    BackHandler(onBack = onMinimize)
    val context = LocalContext.current
    val appColors = LocalAppColors.current

    var showMenu by remember { mutableStateOf(false) }
    var showPlaylist by remember { mutableStateOf(false) }
    var isSeeking by remember { mutableStateOf(false) }
    var seekSliderValue by remember { mutableFloatStateOf(0f) }

    val trackFile = remember(state.currentTrackPath) {
        state.currentTrackPath?.let { File(it) }
    }
    val meta = state.metadata
    val displayPos = if (isSeeking) seekSliderValue.toLong() else state.positionMs
    val maxDur = state.durationMs.coerceAtLeast(1L)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(appColors.background),
    ) {
        Surface(color = appColors.topBar, contentColor = appColors.onTopBar) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .height(56.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onMinimize, modifier = Modifier.testTag("audio_minimize_button")) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = stringResource(R.string.ui_minimize_audio))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = meta?.title ?: trackFile?.name ?: stringResource(R.string.ui_audio_player),
                        fontFamily = NotoSansArabicFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (state.playlist.isNotEmpty() && state.currentIndex >= 0) {
                        Text(
                            text = "${state.currentIndex + 1} / ${state.playlist.size}",
                            fontFamily = RobotoFontFamily,
                            fontSize = 11.5.sp,
                            color = Color.White.copy(alpha = 0.74f),
                        )
                    }
                }
                if (state.playlist.size > 1) {
                    IconButton(
                        onClick = { showPlaylist = !showPlaylist },
                        modifier = Modifier.testTag("audio_playlist_toggle"),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = stringResource(R.string.ui_audio_queue))
                    }
                }
                Box {
                    IconButton(onClick = { showMenu = true }) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.cd_more_options))
                    }
                    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                        if (trackFile != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_share), fontFamily = NotoSansArabicFontFamily) },
                                leadingIcon = { Icon(Icons.Rounded.Share, null) },
                                onClick = {
                                    showMenu = false
                                    FileFormatters.shareFiles(context, listOf(trackFile))
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_open_with), fontFamily = NotoSansArabicFontFamily) },
                                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) },
                                onClick = {
                                    showMenu = false
                                    if (!FileFormatters.openFileExternally(context, trackFile)) {
                                        Toast.makeText(context, context.getString(R.string.err_no_external_app), Toast.LENGTH_SHORT).show()
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }

        if (showPlaylist && state.playlist.size > 1) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(appColors.listSurface),
            ) {
                itemsIndexed(state.playlist) { idx, path ->
                    val itemFile = remember(path) { File(path) }
                    val isCurrent = idx == state.currentIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isCurrent) appColors.selectionBg else appColors.listSurface)
                            .clickable { onSelectTrack(idx) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (isCurrent && state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = if (isCurrent) appColors.activeAccent else appColors.textSecondary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = itemFile.nameWithoutExtension.ifBlank { itemFile.name },
                            fontFamily = NotoSansArabicFontFamily,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                            fontSize = 14.sp,
                            color = if (isCurrent) appColors.activeAccent else appColors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceEvenly,
            ) {
                // Artwork Box
                Box(
                    modifier = Modifier
                        .size(210.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(appColors.topBar, appColors.activeAccent),
                            )
                        )
                        .border(1.dp, appColors.divider, RoundedCornerShape(24.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (meta?.artwork != null) {
                        Image(
                            bitmap = meta.artwork.asImageBitmap(),
                            contentDescription = meta.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Album,
                            contentDescription = null,
                            tint = appColors.folderGold,
                            modifier = Modifier.size(92.dp),
                        )
                    }
                }

                // Metadata Info
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = meta?.title ?: trackFile?.nameWithoutExtension ?: "",
                        fontFamily = NotoSansArabicFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 19.sp,
                        color = appColors.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = meta?.artist?.ifBlank { stringResource(R.string.audio_unknown_artist) }
                            ?: stringResource(R.string.audio_unknown_artist),
                        fontFamily = NotoSansArabicFontFamily,
                        fontSize = 14.sp,
                        color = appColors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!meta?.album.isNullOrBlank()) {
                        Text(
                            text = meta!!.album,
                            fontFamily = NotoSansArabicFontFamily,
                            fontSize = 12.sp,
                            color = appColors.textSecondary.copy(alpha = 0.8f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (state.errorMessage != null && trackFile != null) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.testTag("audio_error_state"),
                    ) {
                        Text(
                            text = state.errorMessage,
                            fontFamily = NotoSansArabicFontFamily,
                            fontSize = 13.sp,
                            color = DangerRed,
                            textAlign = TextAlign.Center,
                        )
                        Button(
                            onClick = {
                                if (!FileFormatters.openFileExternally(context, trackFile)) {
                                    Toast.makeText(context, context.getString(R.string.err_no_external_app), Toast.LENGTH_SHORT).show()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = appColors.activeAccent),
                        ) {
                            Text(stringResource(R.string.action_open_with), fontFamily = NotoSansArabicFontFamily)
                        }
                    }
                }

                // Progress, Timestamps & Transport Controls always run left-to-right (media convention)
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Slider(
                            value = displayPos.toFloat().coerceIn(0f, maxDur.toFloat()),
                            onValueChange = {
                                isSeeking = true
                                seekSliderValue = it
                            },
                            onValueChangeFinished = {
                                isSeeking = false
                                onSeekTo(seekSliderValue.toLong())
                            },
                            valueRange = 0f..maxDur.toFloat(),
                            enabled = state.isPrepared,
                            colors = SliderDefaults.colors(
                                thumbColor = appColors.activeAccent,
                                activeTrackColor = appColors.activeAccent,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = FileFormatters.formatDuration(displayPos),
                                fontFamily = RobotoFontFamily,
                                fontSize = 12.sp,
                                color = appColors.textSecondary,
                            )
                            Text(
                                text = FileFormatters.formatDuration(state.durationMs),
                                fontFamily = RobotoFontFamily,
                                fontSize = 12.sp,
                                color = appColors.textSecondary,
                            )
                        }
                    }

                    // Transport Controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = onToggleShuffle,
                            modifier = Modifier.testTag("audio_shuffle_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shuffle,
                                contentDescription = stringResource(R.string.cd_shuffle),
                                tint = if (state.isShuffleEnabled) appColors.activeAccent else appColors.textSecondary,
                            )
                        }
                        IconButton(
                            onClick = onPrevious,
                            enabled = state.playlist.isNotEmpty(),
                            modifier = Modifier.testTag("audio_prev_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipPrevious,
                                contentDescription = stringResource(R.string.cd_previous_track),
                                tint = appColors.textPrimary,
                                modifier = Modifier.size(34.dp),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(appColors.activeAccent)
                                .clickable(onClick = onTogglePlayPause)
                                .testTag("audio_play_pause_button"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(R.string.cd_play_pause),
                                tint = Color.White,
                                modifier = Modifier.size(36.dp),
                            )
                        }
                        IconButton(
                            onClick = onNext,
                            enabled = state.playlist.isNotEmpty(),
                            modifier = Modifier.testTag("audio_next_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipNext,
                                contentDescription = stringResource(R.string.cd_next_track),
                                tint = appColors.textPrimary,
                                modifier = Modifier.size(34.dp),
                            )
                        }
                        IconButton(
                            onClick = onCycleRepeat,
                            modifier = Modifier.testTag("audio_repeat_button"),
                        ) {
                            val icon = if (state.repeatMode == AudioRepeatMode.ONE) {
                                Icons.Rounded.RepeatOne
                            } else {
                                Icons.Rounded.Repeat
                            }
                            val tint = if (state.repeatMode != AudioRepeatMode.OFF) {
                                appColors.activeAccent
                            } else {
                                appColors.textSecondary
                            }
                            Icon(icon, contentDescription = stringResource(R.string.cd_repeat), tint = tint)
                        }
                    }
                }

                // Clear Stop Action
                OutlinedButton(
                    onClick = onStop,
                    modifier = Modifier.testTag("audio_stop_button"),
                ) {
                    Icon(Icons.Rounded.Stop, contentDescription = null, tint = DangerRed, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.cd_stop_playback), fontFamily = NotoSansArabicFontFamily, color = DangerRed)
                }
            }
        }
    }
}

@Composable
fun MiniAudioPlayerBar(
    state: AudioPlaybackState,
    onOpenFullPlayer: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onStop: () -> Unit,
) {
    val trackPath = state.currentTrackPath ?: return
    val appColors = LocalAppColors.current
    val title = state.metadata?.title ?: File(trackPath).nameWithoutExtension

    Surface(
        color = appColors.topBar,
        contentColor = Color.White,
        shadowElevation = 6.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenFullPlayer)
            .testTag("mini_audio_player_bar"),
    ) {
        Column {
            val progress = if (state.durationMs > 0L) {
                (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp)
                        .background(Color.White.copy(alpha = 0.2f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .height(2.5.dp)
                            .background(appColors.folderGold),
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(BadgeAudioOrange),
                    contentAlignment = Alignment.Center,
                ) {
                    if (state.metadata?.artwork != null) {
                        Image(
                            bitmap = state.metadata.artwork.asImageBitmap(),
                            contentDescription = title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        fontFamily = NotoSansArabicFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(textDirection = TextDirection.Content),
                    )
                    Text(
                        text = "${FileFormatters.formatDuration(state.positionMs)} / ${FileFormatters.formatDuration(state.durationMs)}",
                        fontFamily = RobotoFontFamily,
                        fontSize = 11.sp,
                        color = Color.White.copy(alpha = 0.72f),
                        style = TextStyle(textDirection = TextDirection.Ltr),
                    )
                }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onTogglePlayPause, modifier = Modifier.testTag("mini_audio_play_pause")) {
                            Icon(
                                imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(R.string.cd_play_pause),
                                tint = Color.White,
                            )
                        }
                        if (state.playlist.size > 1) {
                            IconButton(onClick = onNext, modifier = Modifier.testTag("mini_audio_next")) {
                                Icon(Icons.Rounded.SkipNext, contentDescription = stringResource(R.string.cd_next_track), tint = Color.White)
                            }
                        }
                    }
                }
                IconButton(onClick = onStop, modifier = Modifier.testTag("mini_audio_stop")) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.cd_stop_playback), tint = Color.White)
                }
            }
        }
    }
}
