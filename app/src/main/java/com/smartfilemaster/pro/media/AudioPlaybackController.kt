package com.smartfilemaster.pro.media

import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.util.AppLanguage
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.random.Random

enum class AudioRepeatMode {
    OFF,
    ALL,
    ONE,
}

data class AudioTrackMetadata(
    val path: String,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0L,
    val artwork: Bitmap? = null,
)

data class AudioPlaybackState(
    val playlist: List<String> = emptyList(),
    val currentIndex: Int = -1,
    val currentTrackPath: String? = null,
    val metadata: AudioTrackMetadata? = null,
    val isPlaying: Boolean = false,
    val isPrepared: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isShuffleEnabled: Boolean = false,
    val repeatMode: AudioRepeatMode = AudioRepeatMode.OFF,
    val errorMessage: String? = null,
)

interface AudioEngineAdapter {
    val isReleased: Boolean
    fun prepare(
        path: String,
        onPrepared: (durationMs: Int) -> Unit,
        onCompletion: () -> Unit,
        onError: (what: Int, extra: Int) -> Unit,
    )
    fun start()
    fun pause()
    fun stop()
    fun release()
    fun seekTo(positionMs: Int)
    fun setVolume(volume: Float)
    fun getCurrentPosition(): Int
    fun isPlayingNow(): Boolean
}

class AndroidMediaPlayerAdapter : AudioEngineAdapter {
    private var mediaPlayer: MediaPlayer? = null
    override var isReleased: Boolean = false
        private set

    override fun prepare(
        path: String,
        onPrepared: (durationMs: Int) -> Unit,
        onCompletion: () -> Unit,
        onError: (what: Int, extra: Int) -> Unit,
    ) {
        release()
        isReleased = false
        val mp = MediaPlayer()
        mediaPlayer = mp
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            mp.setDataSource(path)
            mp.setOnPreparedListener { player ->
                onPrepared(player.duration.coerceAtLeast(0))
            }
            mp.setOnCompletionListener {
                onCompletion()
            }
            mp.setOnErrorListener { _, what, extra ->
                onError(what, extra)
                true
            }
            mp.prepareAsync()
        } catch (_: Exception) {
            release()
            onError(-1, -1)
        }
    }

    override fun start() {
        runCatching { mediaPlayer?.start() }
    }

    override fun pause() {
        runCatching {
            val mp = mediaPlayer ?: return
            if (mp.isPlaying) mp.pause()
        }
    }

    override fun stop() {
        runCatching {
            val mp = mediaPlayer ?: return
            if (mp.isPlaying) mp.stop()
        }
    }

    override fun release() {
        mediaPlayer?.let { mp ->
            runCatching { mp.reset() }
            runCatching { mp.release() }
        }
        mediaPlayer = null
        isReleased = true
    }

    override fun seekTo(positionMs: Int) {
        runCatching { mediaPlayer?.seekTo(positionMs.coerceAtLeast(0)) }
    }

    override fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        runCatching { mediaPlayer?.setVolume(clamped, clamped) }
    }

    override fun getCurrentPosition(): Int {
        return runCatching { mediaPlayer?.currentPosition ?: 0 }.getOrDefault(0)
    }

    override fun isPlayingNow(): Boolean {
        return runCatching { mediaPlayer?.isPlaying == true }.getOrDefault(false)
    }
}

class AudioPlaybackController private constructor(
    private val appContext: Context,
    private val engineFactory: () -> AudioEngineAdapter = { AndroidMediaPlayerAdapter() },
    private val startForegroundServiceHook: ((Context, Intent) -> Unit)? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val _state = MutableStateFlow(AudioPlaybackState())
    val state: StateFlow<AudioPlaybackState> = _state.asStateFlow()

    private var engine: AudioEngineAdapter? = null
    private var mediaSession: MediaSession? = null
    private var tickerJob: Job? = null
    private var metadataJob: Job? = null
    private var resumeOnFocusGain = false
    private var hasAudioFocus = false
    private var noisyReceiverRegistered = false

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                pause()
            }
        }
    }

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        handleAudioFocusChange(focusChange)
    }

    private val focusRequest: AudioFocusRequest? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setOnAudioFocusChangeListener(focusChangeListener)
            .build()
    } else {
        null
    }

    fun playPlaylist(paths: List<String>, startPath: String) {
        val cleanPaths = paths.ifEmpty { listOf(startPath) }
        val idx = cleanPaths.indexOf(startPath).coerceAtLeast(0)
        _state.value = _state.value.copy(
            playlist = cleanPaths,
            currentIndex = idx,
            errorMessage = null,
        )
        loadAndPlayIndex(idx, autoStart = true)
    }

    fun togglePlayPause() {
        val current = _state.value
        if (current.currentTrackPath == null) return
        if (current.isPlaying) {
            pause()
        } else {
            resume()
        }
    }

    fun resume() {
        val current = _state.value
        val trackPath = current.currentTrackPath ?: return
        if (!current.isPrepared) {
            val idx = current.currentIndex.coerceAtLeast(0)
            loadAndPlayIndex(idx, autoStart = true)
            return
        }
        if (!requestAudioFocus()) return
        registerNoisyReceiver()
        engine?.setVolume(1.0f)
        engine?.start()
        _state.value = current.copy(isPlaying = true, errorMessage = null)
        ensureMediaSession()
        updateMediaSessionState()
        startTicker()
        syncServiceNotification(trackPath)
    }

    fun pause() {
        pauseInternal(clearResumeOnFocusGain = true)
    }

    private fun pauseInternal(clearResumeOnFocusGain: Boolean) {
        if (clearResumeOnFocusGain) {
            resumeOnFocusGain = false
        }
        engine?.pause()
        unregisterNoisyReceiver()
        tickerJob?.cancel()
        val pos = engine?.getCurrentPosition()?.toLong() ?: _state.value.positionMs
        _state.value = _state.value.copy(isPlaying = false, positionMs = pos)
        updateMediaSessionState()
        _state.value.currentTrackPath?.let { syncServiceNotification(it) }
    }

    fun seekTo(positionMs: Long) {
        val current = _state.value
        if (!current.isPrepared) return
        val clamped = positionMs.coerceIn(0L, current.durationMs.coerceAtLeast(0L))
        engine?.seekTo(clamped.toInt())
        _state.value = current.copy(positionMs = clamped)
        updateMediaSessionState()
    }

    fun skipToNext() {
        val current = _state.value
        if (current.playlist.isEmpty()) return
        val nextIdx = computeNextIndex(
            currentIndex = current.currentIndex,
            playlistSize = current.playlist.size,
            shuffle = current.isShuffleEnabled,
            repeatMode = if (current.repeatMode == AudioRepeatMode.ONE) AudioRepeatMode.ALL else current.repeatMode,
            fromCompletion = false,
        )
        if (nextIdx >= 0) {
            loadAndPlayIndex(nextIdx, autoStart = true)
        }
    }

    fun skipToPrevious() {
        val current = _state.value
        if (current.playlist.isEmpty()) return
        if (current.positionMs > 3_500L && current.isPrepared) {
            seekTo(0L)
            return
        }
        val prevIdx = computePreviousIndex(
            currentIndex = current.currentIndex,
            playlistSize = current.playlist.size,
            shuffle = current.isShuffleEnabled,
            repeatMode = current.repeatMode,
        )
        if (prevIdx >= 0) {
            loadAndPlayIndex(prevIdx, autoStart = true)
        }
    }

    fun selectTrackAt(index: Int) {
        val current = _state.value
        if (index !in current.playlist.indices) return
        loadAndPlayIndex(index, autoStart = true)
    }

    fun toggleShuffle() {
        val current = _state.value
        _state.value = current.copy(isShuffleEnabled = !current.isShuffleEnabled)
    }

    fun cycleRepeatMode() {
        val current = _state.value
        val next = when (current.repeatMode) {
            AudioRepeatMode.OFF -> AudioRepeatMode.ALL
            AudioRepeatMode.ALL -> AudioRepeatMode.ONE
            AudioRepeatMode.ONE -> AudioRepeatMode.OFF
        }
        _state.value = current.copy(repeatMode = next)
    }

    fun stopAndRelease() {
        resumeOnFocusGain = false
        tickerJob?.cancel()
        metadataJob?.cancel()
        unregisterNoisyReceiver()
        abandonAudioFocus()

        engine?.let {
            runCatching { it.stop() }
            runCatching { it.release() }
        }
        engine = null

        mediaSession?.let { session ->
            runCatching {
                session.isActive = false
                session.release()
            }
        }
        mediaSession = null

        _state.value = AudioPlaybackState(
            isShuffleEnabled = _state.value.isShuffleEnabled,
            repeatMode = _state.value.repeatMode,
        )

        val stopIntent = Intent(appContext, AudioPlaybackService::class.java).apply {
            action = AudioPlaybackService.ACTION_STOP
        }
        runCatching { appContext.stopService(stopIntent) }
    }

    fun getMediaSessionToken(): MediaSession.Token? = mediaSession?.sessionToken

    fun refreshLocalization() {
        val trackPath = _state.value.currentTrackPath ?: return
        updateMediaSessionMetadata()
        syncServiceNotification(trackPath)
    }

    @VisibleForTesting
    internal fun handleAudioFocusChange(focusChange: Int) {
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeOnFocusGain = false
                hasAudioFocus = false
                pauseInternal(clearResumeOnFocusGain = true)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                resumeOnFocusGain = _state.value.isPlaying
                pauseInternal(clearResumeOnFocusGain = false)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                engine?.setVolume(0.25f)
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasAudioFocus = true
                engine?.setVolume(1.0f)
                if (resumeOnFocusGain) {
                    resumeOnFocusGain = false
                    resume()
                }
            }
        }
    }

    @VisibleForTesting
    internal fun onBecomingNoisyForTest() {
        pause()
    }

    @VisibleForTesting
    internal fun isEngineReleasedForTest(): Boolean = engine?.isReleased ?: true

    private fun loadAndPlayIndex(index: Int, autoStart: Boolean) {
        val current = _state.value
        val path = current.playlist.getOrNull(index) ?: return
        val file = File(path)

        tickerJob?.cancel()
        metadataJob?.cancel()
        engine?.let {
            runCatching { it.stop() }
            runCatching { it.release() }
        }
        engine = null

        val fallbackTitle = file.nameWithoutExtension.ifBlank { file.name }
        _state.value = current.copy(
            currentIndex = index,
            currentTrackPath = path,
            metadata = AudioTrackMetadata(path = path, title = fallbackTitle),
            isPlaying = false,
            isPrepared = false,
            positionMs = 0L,
            durationMs = 0L,
            errorMessage = null,
        )

        if (!file.exists() || !file.isFile || file.length() <= 0L) {
            _state.value = _state.value.copy(
                errorMessage = AppLanguage.localizedContext(appContext).getString(R.string.ui_missing_audio),
            )
            return
        }

        metadataJob = scope.launch {
            val extracted = withContext(Dispatchers.IO) { readAudioMetadata(file) }
            if (_state.value.currentTrackPath == path) {
                val updatedDur = if (_state.value.durationMs > 0L) _state.value.durationMs else extracted.durationMs
                _state.value = _state.value.copy(
                    metadata = extracted.copy(durationMs = updatedDur),
                    durationMs = updatedDur,
                )
                updateMediaSessionMetadata()
                syncServiceNotification(path)
            }
        }

        val activeEngine = engineFactory()
        engine = activeEngine
        activeEngine.prepare(
            path = path,
            onPrepared = { durMs ->
                if (_state.value.currentTrackPath != path) return@prepare
                val safeDur = durMs.toLong().coerceAtLeast(_state.value.metadata?.durationMs ?: 0L)
                _state.value = _state.value.copy(
                    isPrepared = true,
                    durationMs = safeDur,
                    metadata = _state.value.metadata?.copy(durationMs = safeDur),
                    errorMessage = null,
                )
                ensureMediaSession()
                updateMediaSessionMetadata()
                if (autoStart && requestAudioFocus()) {
                    registerNoisyReceiver()
                    activeEngine.setVolume(1.0f)
                    activeEngine.start()
                    _state.value = _state.value.copy(isPlaying = true)
                    startTicker()
                    syncServiceNotification(path)
                }
                updateMediaSessionState()
            },
            onCompletion = {
                if (_state.value.currentTrackPath != path) return@prepare
                handleTrackCompletion()
            },
            onError = { what, extra ->
                if (_state.value.currentTrackPath != path) return@prepare
                unregisterNoisyReceiver()
                tickerJob?.cancel()
                _state.value = _state.value.copy(
                    isPlaying = false,
                    isPrepared = false,
                    errorMessage = AppLanguage.localizedContext(appContext).getString(R.string.ui_audio_codec_error, what, extra),
                )
                updateMediaSessionState()
            },
        )
    }

    private fun handleTrackCompletion() {
        val current = _state.value
        if (current.repeatMode == AudioRepeatMode.ONE) {
            seekTo(0L)
            resume()
            return
        }
        val nextIndex = computeNextIndex(
            currentIndex = current.currentIndex,
            playlistSize = current.playlist.size,
            shuffle = current.isShuffleEnabled,
            repeatMode = current.repeatMode,
            fromCompletion = true,
        )
        if (nextIndex >= 0) {
            loadAndPlayIndex(nextIndex, autoStart = true)
        } else {
            tickerJob?.cancel()
            unregisterNoisyReceiver()
            abandonAudioFocus()
            _state.value = current.copy(
                isPlaying = false,
                positionMs = current.durationMs,
            )
            updateMediaSessionState()
            current.currentTrackPath?.let { syncServiceNotification(it) }
        }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (_state.value.isPlaying && _state.value.isPrepared) {
                val pos = engine?.getCurrentPosition()?.toLong() ?: break
                _state.value = _state.value.copy(positionMs = pos.coerceAtLeast(0L))
                updateMediaSessionState()
                delay(400L)
            }
        }
    }

    private fun requestAudioFocus(): Boolean {
        if (hasAudioFocus) return true
        val am = audioManager ?: return true
        val req = focusRequest
        val granted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && req != null) {
            am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(
                focusChangeListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN,
            ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
        hasAudioFocus = granted
        return granted
    }

    private fun abandonAudioFocus() {
        if (!hasAudioFocus) return
        val am = audioManager ?: return
        val req = focusRequest
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && req != null) {
            runCatching { am.abandonAudioFocusRequest(req) }
        } else {
            @Suppress("DEPRECATION")
            runCatching { am.abandonAudioFocus(focusChangeListener) }
        }
        hasAudioFocus = false
    }

    private fun registerNoisyReceiver() {
        if (noisyReceiverRegistered) return
        runCatching {
            ContextCompat.registerReceiver(
                appContext,
                becomingNoisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            noisyReceiverRegistered = true
        }
    }

    private fun unregisterNoisyReceiver() {
        if (!noisyReceiverRegistered) return
        runCatching { appContext.unregisterReceiver(becomingNoisyReceiver) }
        noisyReceiverRegistered = false
    }

    private fun ensureMediaSession() {
        if (mediaSession != null) return
        runCatching {
            val session = MediaSession(appContext, "SmartFileMasterAudio")
            session.setCallback(object : MediaSession.Callback() {
                override fun onPlay() = resume()
                override fun onPause() = pause()
                override fun onSkipToNext() = skipToNext()
                override fun onSkipToPrevious() = skipToPrevious()
                override fun onSeekTo(pos: Long) = seekTo(pos)
                override fun onStop() = stopAndRelease()
            })
            session.isActive = true
            mediaSession = session
        }
    }

    private fun updateMediaSessionMetadata() {
        val session = mediaSession ?: return
        val meta = _state.value.metadata ?: return
        runCatching {
            val builder = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, meta.title)
                .putString(
                    MediaMetadata.METADATA_KEY_ARTIST,
                    meta.artist.ifBlank {
                        AppLanguage.localizedContext(appContext).getString(R.string.audio_unknown_artist)
                    },
                )
                .putString(MediaMetadata.METADATA_KEY_ALBUM, meta.album)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, meta.durationMs)
            meta.artwork?.let { bmp ->
                builder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, bmp)
            }
            session.setMetadata(builder.build())
        }
    }

    private fun updateMediaSessionState() {
        val session = mediaSession ?: return
        val cur = _state.value
        val stateCode = when {
            cur.isPlaying -> PlaybackState.STATE_PLAYING
            cur.isPrepared -> PlaybackState.STATE_PAUSED
            cur.errorMessage != null -> PlaybackState.STATE_ERROR
            else -> PlaybackState.STATE_STOPPED
        }
        val actions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_SEEK_TO or
            PlaybackState.ACTION_STOP

        runCatching {
            val pbState = PlaybackState.Builder()
                .setActions(actions)
                .setState(stateCode, cur.positionMs, if (cur.isPlaying) 1.0f else 0.0f)
                .build()
            session.setPlaybackState(pbState)
        }
    }

    private fun syncServiceNotification(trackPath: String) {
        if (trackPath.isBlank()) return
        val intent = Intent(appContext, AudioPlaybackService::class.java).apply {
            action = AudioPlaybackService.ACTION_SYNC_NOTIFICATION
        }
        val hook = startForegroundServiceHook
        if (hook != null) {
            hook(appContext, intent)
            return
        }
        runCatching {
            if (_state.value.isPlaying) {
                ContextCompat.startForegroundService(appContext, intent)
            } else {
                appContext.startService(intent)
            }
        }
    }

    private fun readAudioMetadata(file: File): AudioTrackMetadata {
        val fallbackTitle = file.nameWithoutExtension.ifBlank { file.name }
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() } ?: fallbackTitle
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty()
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty()
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val artBytes = runCatching { retriever.embeddedPicture }.getOrNull()
            val artBmp = artBytes?.let { decodeSampledArtwork(it, maxDim = 512) }
            AudioTrackMetadata(
                path = file.absolutePath,
                title = title,
                artist = artist,
                album = album,
                durationMs = durationMs,
                artwork = artBmp,
            )
        } catch (_: Exception) {
            AudioTrackMetadata(path = file.absolutePath, title = fallbackTitle)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun decodeSampledArtwork(bytes: ByteArray, maxDim: Int): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sampleSize = 1
            while ((bounds.outWidth / sampleSize) > maxDim || (bounds.outHeight / sampleSize) > maxDim) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        }.getOrNull()
    }

    companion object {
        @Volatile
        private var instance: AudioPlaybackController? = null

        fun getInstance(context: Context): AudioPlaybackController {
            return instance ?: synchronized(this) {
                instance ?: AudioPlaybackController(context.applicationContext).also { instance = it }
            }
        }

        @VisibleForTesting
        fun createForTest(
            context: Context,
            engineFactory: () -> AudioEngineAdapter,
            serviceHook: (Context, Intent) -> Unit = { _, _ -> },
        ): AudioPlaybackController {
            return AudioPlaybackController(context.applicationContext, engineFactory, serviceHook)
        }

        fun computeNextIndex(
            currentIndex: Int,
            playlistSize: Int,
            shuffle: Boolean,
            repeatMode: AudioRepeatMode,
            fromCompletion: Boolean,
            random: Random = Random.Default,
        ): Int {
            if (playlistSize <= 0) return -1
            if (playlistSize == 1) {
                return if (repeatMode == AudioRepeatMode.OFF && fromCompletion) -1 else 0
            }
            if (shuffle) {
                var candidate = random.nextInt(playlistSize)
                if (candidate == currentIndex) {
                    candidate = (candidate + 1) % playlistSize
                }
                return candidate
            }
            val next = currentIndex + 1
            return when {
                next < playlistSize -> next
                repeatMode == AudioRepeatMode.ALL -> 0
                !fromCompletion -> 0
                else -> -1
            }
        }

        fun computePreviousIndex(
            currentIndex: Int,
            playlistSize: Int,
            shuffle: Boolean,
            repeatMode: AudioRepeatMode,
            random: Random = Random.Default,
        ): Int {
            if (playlistSize <= 0) return -1
            if (playlistSize == 1) return 0
            if (shuffle) {
                var candidate = random.nextInt(playlistSize)
                if (candidate == currentIndex) {
                    candidate = (currentIndex - 1 + playlistSize) % playlistSize
                }
                return candidate
            }
            val prev = currentIndex - 1
            return when {
                prev >= 0 -> prev
                repeatMode == AudioRepeatMode.ALL -> playlistSize - 1
                else -> playlistSize - 1
            }
        }
    }
}
