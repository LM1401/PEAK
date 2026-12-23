package com.example.peak.trailer

import android.app.ActivityManager
import android.content.Context
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Application-scoped singleton pool holding a single ExoPlayer instance dedicated to
 * trailer/preview playback. Keeps one instance alive across focus changes and yields
 * hardware video decoders when full-screen playback starts.
 */
@OptIn(UnstableApi::class)
class TrailerPlayerPool(context: Context) {

    companion object {
        private const val TAG = "TrailerPlayerPool"
        private const val LOW_RAM_TRAILER_BUFFER_MB = 12
        private const val TRAILER_BUFFER_MB = 24
        private const val UP_TO_2GB_THRESHOLD_BYTES = 2_355L * 1024L * 1024L
        private const val MAX_TRAILER_WIDTH = 1920
        private const val MAX_TRAILER_HEIGHT = 1080
        private const val TRAILER_INITIAL_BITRATE_ESTIMATE_BPS = 6_000_000L
    }

    private val appContext = context.applicationContext
    private var _player: ExoPlayer? = null
    private val yielded = AtomicBoolean(false)
    private val released = AtomicBoolean(false)

    private val _isTrailerPlaying = MutableStateFlow(false)
    val isTrailerPlaying: StateFlow<Boolean> = _isTrailerPlaying.asStateFlow()

    /**
     * Returns the shared trailer ExoPlayer, lazily creating it if needed.
     * Returns null only if [release] has been called.
     */
    @Synchronized
    fun acquire(): ExoPlayer? {
        if (released.get()) return null
        if (yielded.get()) {
            reclaim()
        }
        return _player ?: createPlayer().also { _player = it }
    }

    /**
     * Prepares and starts playback for [source] using [YoutubeChunkedDataSourceFactory].
     * Adaptive sources (video + audio) are combined via [MergingMediaSource].
     * Defaults to audio enabled ([muted] = false, volume = 1f).
     */
    @Synchronized
    fun prepare(source: TrailerPlaybackSource, muted: Boolean = false): ExoPlayer? {
        val player = acquire() ?: return null
        val mediaSourceFactory = DefaultMediaSourceFactory(YoutubeChunkedDataSourceFactory())
        val videoSource = mediaSourceFactory.createMediaSource(MediaItem.fromUri(source.videoUrl))

        if (!source.audioUrl.isNullOrBlank()) {
            val audioSource = mediaSourceFactory.createMediaSource(MediaItem.fromUri(source.audioUrl))
            player.setMediaSource(MergingMediaSource(videoSource, audioSource))
        } else {
            player.setMediaSource(videoSource)
        }

        player.volume = if (muted) 0f else 1f
        player.prepare()
        player.playWhenReady = true
        return player
    }

    /**
     * Stops playback and clears media items while keeping the ExoPlayer instance alive for reuse.
     */
    @Synchronized
    fun stopAndClear() {
        _player?.let { player ->
            runCatching {
                player.playWhenReady = false
                player.stop()
                player.clearMediaItems()
            }
        }
        _isTrailerPlaying.value = false
    }

    /**
     * Immediately stops, clears, and releases the ExoPlayer instance to free hardware decoders
     * before full-screen playback initializes.
     */
    @Synchronized
    fun yield() {
        if (yielded.compareAndSet(false, true)) {
            Log.d(TAG, "Yielding trailer player for full-screen playback")
            _isTrailerPlaying.value = false
            _player?.let { player ->
                runCatching { player.playWhenReady = false }
                runCatching { player.stop() }
                runCatching { player.clearMediaItems() }
                runCatching { player.release() }
            }
            _player = null
        }
    }

    /**
     * Resets the yielded state so the next [acquire] call lazily recreates the ExoPlayer.
     */
    fun reclaim() {
        if (released.get()) return
        if (yielded.compareAndSet(true, false)) {
            Log.d(TAG, "Reclaiming trailer player")
        }
    }

    /**
     * Permanently releases the pooled ExoPlayer.
     */
    @Synchronized
    fun release() {
        if (released.compareAndSet(false, true)) {
            _isTrailerPlaying.value = false
            _player?.let { player ->
                runCatching { player.stop() }
                runCatching { player.clearMediaItems() }
                runCatching { player.release() }
            }
            _player = null
        }
    }

    private fun createPlayer(): ExoPlayer {
        val targetBufferMb = trailerTargetBufferMb()
        Log.d(TAG, "Creating shared trailer ExoPlayer (targetBufferMb=$targetBufferMb)")

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 8_000,
                /* maxBufferMs = */ 20_000,
                /* bufferForPlaybackMs = */ 1_500,
                /* bufferForPlaybackAfterRebufferMs = */ 3_000
            )
            .setTargetBufferBytes(targetBufferMb * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()

        val trackSelector = DefaultTrackSelector(appContext).apply {
            setParameters(
                buildUponParameters()
                    .setMaxVideoSize(MAX_TRAILER_WIDTH, MAX_TRAILER_HEIGHT)
            )
        }

        val bandwidthMeter = DefaultBandwidthMeter.Builder(appContext)
            .setInitialBitrateEstimate(TRAILER_INITIAL_BITRATE_ESTIMATE_BPS)
            .build()

        return ExoPlayer.Builder(appContext)
            .setLoadControl(loadControl)
            .setTrackSelector(trackSelector)
            .setBandwidthMeter(bandwidthMeter)
            .setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF)
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_OFF
                addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        _isTrailerPlaying.value = isPlaying
                    }
                })
            }
    }

    private fun trailerTargetBufferMb(): Int {
        val totalRam = getDevicePhysicalRamBytes(appContext)
        return if (totalRam in 1 until UP_TO_2GB_THRESHOLD_BYTES) {
            LOW_RAM_TRAILER_BUFFER_MB
        } else {
            TRAILER_BUFFER_MB
        }
    }

    private fun getDevicePhysicalRamBytes(context: Context): Long {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        if (activityManager != null) {
            val memoryInfo = ActivityManager.MemoryInfo()
            activityManager.getMemoryInfo(memoryInfo)
            if (memoryInfo.totalMem > 0L) {
                return memoryInfo.totalMem
            }
        }
        return runCatching {
            val memTotalLine = File("/proc/meminfo").useLines { lines ->
                lines.firstOrNull { it.startsWith("MemTotal:") }
            }
            val kb = memTotalLine?.replace(Regex("[^0-9]"), "")?.toLongOrNull() ?: 0L
            kb * 1024L
        }.getOrDefault(0L)
    }
}
