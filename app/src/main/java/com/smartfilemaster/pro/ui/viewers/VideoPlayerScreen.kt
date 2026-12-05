package com.smartfilemaster.pro.ui.viewers

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.view.Surface
import android.view.TextureView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.viewinterop.AndroidView
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import com.smartfilemaster.pro.ui.theme.NotoSansArabicFontFamily
import com.smartfilemaster.pro.ui.theme.RobotoFontFamily
import com.smartfilemaster.pro.util.FileFormatters
import com.smartfilemaster.pro.util.PlaybackResumeStore
import kotlinx.coroutines.delay
import java.io.File

private val PLAYBACK_SPEEDS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

@Composable
fun VideoPlayerScreen(
    videoPaths: List<String>,
    initialPath: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val appColors = LocalAppColors.current
    val activity = context as? Activity
    val resumeStore = remember(context) { PlaybackResumeStore(context) }
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    val paths = remember(videoPaths, initialPath) {
        videoPaths.ifEmpty { listOf(initialPath) }
    }
    var currentIndex by remember(paths, initialPath) {
        mutableIntStateOf(paths.indexOf(initialPath).coerceAtLeast(0))
    }
    val currentPath = paths.getOrElse(currentIndex) { initialPath }
    val file = remember(currentPath) { File(currentPath) }

    val initialFileError = remember(currentPath) {
        if (!file.exists() || !file.isFile || file.length() <= 0L) {
            context.getString(R.string.ui_missing_video)
        } else {
            null
        }
    }

    var activeSurface by remember { mutableStateOf<Surface?>(null) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var isPrepared by remember(currentPath) { mutableStateOf(false) }
    var isBuffering by remember(currentPath) { mutableStateOf(initialFileError == null) }
    var isPlaying by remember(currentPath) { mutableStateOf(false) }
    var isMuted by remember { mutableStateOf(false) }
    var volumeLevel by remember { mutableFloatStateOf(1f) }
    var showVolumeSlider by remember { mutableStateOf(false) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var showSpeedMenu by remember { mutableStateOf(false) }
    var isFullscreen by remember { mutableStateOf(false) }
    var showControls by remember { mutableStateOf(true) }
    var showMenu by remember { mutableStateOf(false) }
    var errorMessage by remember(currentPath) { mutableStateOf(initialFileError) }

    var durationMs by remember { mutableIntStateOf(0) }
    var positionMs by remember { mutableIntStateOf(0) }
    var isUserSeeking by remember { mutableStateOf(false) }
    var videoAspectRatio by remember { mutableFloatStateOf(16f / 9f) }

    val focusChangeListener = remember {
        AudioManager.OnAudioFocusChangeListener { change ->
            val mp = mediaPlayer ?: return@OnAudioFocusChangeListener
            when (change) {
                AudioManager.AUDIOFOCUS_LOSS,
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                -> {
                    runCatching {
                        if (mp.isPlaying) mp.pause()
                    }
                    isPlaying = false
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                    val v = (if (isMuted) 0f else volumeLevel) * 0.25f
                    runCatching { mp.setVolume(v, v) }
                }
                AudioManager.AUDIOFOCUS_GAIN -> {
                    val v = if (isMuted) 0f else volumeLevel
                    runCatching { mp.setVolume(v, v) }
                }
            }
        }
    }

    val focusRequest = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build()
                )
                .setOnAudioFocusChangeListener(focusChangeListener)
                .build()
        } else {
            null
        }
    }

    fun requestVideoFocus(): Boolean {
        val am = audioManager ?: return true
        val res = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequest != null) {
            am.requestAudioFocus(focusRequest)
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(focusChangeListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
        return res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    fun abandonVideoFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequest != null) {
            runCatching { am.abandonAudioFocusRequest(focusRequest) }
        } else {
            @Suppress("DEPRECATION")
            runCatching { am.abandonAudioFocus(focusChangeListener) }
        }
    }

    fun releaseActivePlayer(savePosition: Boolean) {
        if (savePosition && isPrepared && durationMs > 0) {
            resumeStore.saveVideoPositionMs(file, positionMs, durationMs)
        }
        mediaPlayer?.let { mp ->
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.release() }
        }
        mediaPlayer = null
        isPrepared = false
        isPlaying = false
        abandonVideoFocus()
    }

    fun applySpeedSafely(mp: MediaPlayer, speed: Float, shouldStayPlaying: Boolean) {
        runCatching {
            val params = mp.playbackParams
            params.speed = speed
            mp.playbackParams = params
            if (!shouldStayPlaying && mp.isPlaying) {
                mp.pause()
            }
        }
    }

    fun preparePlayer(targetFile: File, surface: Surface) {
        releaseActivePlayer(savePosition = false)
        errorMessage = null
        durationMs = 0
        positionMs = 0
        isBuffering = true

        if (!targetFile.exists() || !targetFile.isFile || targetFile.length() <= 0L) {
            isBuffering = false
            errorMessage = context.getString(R.string.ui_missing_video)
            return
        }

        val mp = MediaPlayer()
        try {
            mp.setDataSource(targetFile.absolutePath)
            mp.setSurface(surface)
            val vol = if (isMuted) 0f else volumeLevel
            mp.setVolume(vol, vol)

            mp.setOnPreparedListener { player ->
                val totalDuration = player.duration.coerceAtLeast(1)
                durationMs = totalDuration
                val vw = player.videoWidth
                val vh = player.videoHeight
                if (vw > 0 && vh > 0) {
                    videoAspectRatio = vw.toFloat() / vh.toFloat()
                }
                val savedPos = resumeStore.getVideoPositionMs(targetFile)
                if (savedPos in 3_000 until (totalDuration - 4_000)) {
                    runCatching { player.seekTo(savedPos) }
                    positionMs = savedPos
                }
                isPrepared = true
                isBuffering = false
                requestVideoFocus()
                player.start()
                isPlaying = true
                if (playbackSpeed != 1.0f) {
                    applySpeedSafely(player, playbackSpeed, shouldStayPlaying = true)
                }
            }
            mp.setOnCompletionListener {
                isPlaying = false
                positionMs = durationMs
                resumeStore.saveVideoPositionMs(targetFile, durationMs, durationMs)
                showControls = true
            }
            mp.setOnErrorListener { _, what, extra ->
                isBuffering = false
                isPrepared = false
                isPlaying = false
                errorMessage = context.getString(R.string.ui_video_codec_error, what, extra)
                true
            }
            mp.prepareAsync()
            mediaPlayer = mp
        } catch (e: Exception) {
            isBuffering = false
            errorMessage = context.getString(R.string.ui_bad_video)
            runCatching { mp.release() }
        }
    }

    BackHandler {
        releaseActivePlayer(savePosition = true)
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        onBack()
    }

    DisposableEffect(Unit) {
        onDispose {
            releaseActivePlayer(savePosition = true)
            activeSurface?.let { runCatching { it.release() } }
            activeSurface = null
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    LaunchedEffect(currentPath, activeSurface) {
        if (!file.exists() || !file.isFile || file.length() <= 0L) {
            releaseActivePlayer(savePosition = false)
            isBuffering = false
            errorMessage = context.getString(R.string.ui_missing_video)
            return@LaunchedEffect
        }
        val surface = activeSurface ?: return@LaunchedEffect
        preparePlayer(file, surface)
    }

    LaunchedEffect(isPlaying, isPrepared, isUserSeeking) {
        while (isPlaying && isPrepared) {
            if (!isUserSeeking) {
                mediaPlayer?.let { mp ->
                    runCatching {
                        positionMs = mp.currentPosition
                        if (!mp.isPlaying) isPlaying = false
                    }
                }
            }
            delay(300L)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = {
                        showControls = !showControls
                        showVolumeSlider = false
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        if (errorMessage == null) {
            AndroidView(
                factory = { ctx ->
                    TextureView(ctx).apply {
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
                                activeSurface?.let { runCatching { it.release() } }
                                activeSurface = Surface(surfaceTexture)
                            }

                            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {}
                            override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                                releaseActivePlayer(savePosition = true)
                                activeSurface?.let { runCatching { it.release() } }
                                activeSurface = null
                                return true
                            }

                            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(videoAspectRatio.coerceIn(0.4f, 2.5f)),
            )
        }

        if (isBuffering && errorMessage == null) {
            CircularProgressIndicator(color = Color.White)
        }

        if (errorMessage != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
                    .testTag("video_error_state"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.BrokenImage,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.72f),
                    modifier = Modifier.size(56.dp),
                )
                Text(
                    text = errorMessage!!,
                    fontFamily = NotoSansArabicFontFamily,
                    color = Color.White,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                )
                Button(
                    onClick = {
                        if (!FileFormatters.openFileExternally(context, file)) {
                            Toast.makeText(context, context.getString(R.string.err_no_external_app), Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = appColors.activeAccent),
                    modifier = Modifier.testTag("video_open_with_fallback"),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.action_open_with), fontFamily = NotoSansArabicFontFamily)
                }
            }
        }

        AnimatedVisibility(
            visible = (!isPlaying || showControls) && errorMessage == null && !isBuffering,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Box(
                modifier = Modifier
                    .size(68.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.58f))
                    .clickable {
                        val mp = mediaPlayer ?: return@clickable
                        if (!isPrepared) return@clickable
                        if (mp.isPlaying) {
                            mp.pause()
                            isPlaying = false
                            resumeStore.saveVideoPositionMs(file, positionMs, durationMs)
                            abandonVideoFocus()
                        } else {
                            requestVideoFocus()
                            mp.start()
                            isPlaying = true
                        }
                    }
                    .testTag("video_play_pause_button"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(R.string.cd_play_pause),
                    tint = Color.White,
                    modifier = Modifier.size(38.dp),
                )
            }
        }

        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                contentColor = Color.White,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .height(58.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = {
                            releaseActivePlayer(savePosition = true)
                            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                            onBack()
                        },
                        modifier = Modifier.testTag("video_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = file.name,
                            fontFamily = RobotoFontFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(textDirection = TextDirection.Content),
                        )
                        if (paths.size > 1) {
                            Text(
                                text = "${currentIndex + 1} / ${paths.size}",
                                fontFamily = RobotoFontFamily,
                                fontSize = 11.5.sp,
                                color = Color.White.copy(alpha = 0.75f),
                                style = TextStyle(textDirection = TextDirection.Ltr),
                            )
                        }
                    }
                    Box {
                        IconButton(onClick = { showSpeedMenu = true }, modifier = Modifier.testTag("video_speed_button")) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Speed, contentDescription = stringResource(R.string.ui_playback_speed), modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(2.dp))
                                Text("${playbackSpeed}x", fontFamily = RobotoFontFamily, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        DropdownMenu(expanded = showSpeedMenu, onDismissRequest = { showSpeedMenu = false }) {
                            PLAYBACK_SPEEDS.forEach { spd ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = "${spd}x",
                                            fontFamily = RobotoFontFamily,
                                            fontWeight = if (spd == playbackSpeed) FontWeight.Bold else FontWeight.Normal,
                                        )
                                    },
                                    onClick = {
                                        showSpeedMenu = false
                                        playbackSpeed = spd
                                        mediaPlayer?.let { if (isPrepared) applySpeedSafely(it, spd, isPlaying) }
                                    },
                                )
                            }
                        }
                    }
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.cd_more_options))
                        }
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_share), fontFamily = NotoSansArabicFontFamily) },
                                leadingIcon = { Icon(Icons.Rounded.Share, null) },
                                onClick = {
                                    showMenu = false
                                    FileFormatters.shareFiles(context, listOf(file))
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_open_with), fontFamily = NotoSansArabicFontFamily) },
                                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) },
                                onClick = {
                                    showMenu = false
                                    if (!FileFormatters.openFileExternally(context, file)) {
                                        Toast.makeText(context, context.getString(R.string.err_no_external_app), Toast.LENGTH_SHORT).show()
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.78f),
                contentColor = Color.White,
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        if (showVolumeSlider) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.White.copy(alpha = 0.1f))
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Slider(
                                    value = if (isMuted) 0f else volumeLevel,
                                    onValueChange = { vol ->
                                        volumeLevel = vol
                                        isMuted = vol <= 0.01f
                                        mediaPlayer?.setVolume(vol, vol)
                                    },
                                    valueRange = 0f..1f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = appColors.activeAccent,
                                        activeTrackColor = appColors.activeAccent,
                                    ),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        Slider(
                            value = if (durationMs > 0) positionMs.toFloat().coerceIn(0f, durationMs.toFloat()) else 0f,
                            onValueChange = { newPos ->
                                isUserSeeking = true
                                positionMs = newPos.toInt()
                            },
                            onValueChangeFinished = {
                                mediaPlayer?.let { if (isPrepared) runCatching { it.seekTo(positionMs) } }
                                isUserSeeking = false
                            },
                            valueRange = 0f..durationMs.coerceAtLeast(1).toFloat(),
                            colors = SliderDefaults.colors(
                                thumbColor = appColors.activeAccent,
                                activeTrackColor = appColors.activeAccent,
                                inactiveTrackColor = Color.White.copy(alpha = 0.30f),
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = {
                                        val mp = mediaPlayer
                                        isMuted = !isMuted
                                        val vol = if (isMuted) 0f else volumeLevel
                                        mp?.setVolume(vol, vol)
                                        showVolumeSlider = !showVolumeSlider
                                    },
                                ) {
                                    Icon(
                                        imageVector = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                        contentDescription = stringResource(R.string.cd_mute),
                                    )
                                }
                                Text(
                                    text = "${FileFormatters.formatDuration(positionMs.toLong())} / ${FileFormatters.formatDuration(durationMs.toLong())}",
                                    fontFamily = RobotoFontFamily,
                                    fontSize = 12.5.sp,
                                    color = Color.White,
                                )
                            }
                            if (paths.size > 1) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = {
                                            if (currentIndex > 0) {
                                                releaseActivePlayer(savePosition = true)
                                                errorMessage = null
                                                currentIndex--
                                            }
                                        },
                                        enabled = currentIndex > 0,
                                        modifier = Modifier.testTag("video_prev_button"),
                                    ) {
                                        Icon(Icons.Rounded.SkipPrevious, contentDescription = stringResource(R.string.cd_previous_track))
                                    }
                                    IconButton(
                                        onClick = {
                                            if (currentIndex < paths.lastIndex) {
                                                releaseActivePlayer(savePosition = true)
                                                errorMessage = null
                                                currentIndex++
                                            }
                                        },
                                        enabled = currentIndex < paths.lastIndex,
                                        modifier = Modifier.testTag("video_next_button"),
                                    ) {
                                        Icon(Icons.Rounded.SkipNext, contentDescription = stringResource(R.string.cd_next_track))
                                    }
                                }
                            }
                            IconButton(onClick = {
                                isFullscreen = !isFullscreen
                                activity?.requestedOrientation = if (isFullscreen) {
                                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                } else {
                                    ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                                }
                            }) {
                                Icon(
                                    imageVector = if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                    contentDescription = stringResource(R.string.cd_fullscreen),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
