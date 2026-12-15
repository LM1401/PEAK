package com.example.peak.trailer

import android.view.LayoutInflater
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.peak.PeakDependencyProvider
import com.example.peak.R
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@Composable
fun HomeHeroTrailerLayer(
    source: TrailerPlaybackSource?,
    shouldPlay: Boolean,
    modifier: Modifier = Modifier,
    framedTopRight: Boolean = false,
    onTrailerVisibleChanged: (Boolean) -> Unit = {},
    onTrailerEnded: () -> Unit = {},
    onTrailerError: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val trailerPlayerPool = remember(context) { PeakDependencyProvider.getTrailerPlayerPool(context) }

    val currentOnTrailerVisibleChanged by rememberUpdatedState(onTrailerVisibleChanged)
    val currentOnTrailerEnded by rememberUpdatedState(onTrailerEnded)
    val currentOnTrailerError by rememberUpdatedState(onTrailerError)

    var isResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    var firstFrameRendered by remember(source) { mutableStateOf(false) }
    var activePlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    val playerViewRef = remember { mutableStateOf<PlayerView?>(null) }

    val effectiveShouldPlay = shouldPlay && source != null && isResumed
    val currentEffectiveShouldPlay by rememberUpdatedState(effectiveShouldPlay)
    val isTrailerVisible = effectiveShouldPlay && firstFrameRendered

    LaunchedEffect(isTrailerVisible) {
        currentOnTrailerVisibleChanged(isTrailerVisible)
    }

    val trailerAlpha by animateFloatAsState(
        targetValue = if (isTrailerVisible) 1f else 0f,
        animationSpec = tween(durationMillis = 400),
        label = "heroTrailerAlpha"
    )

    DisposableEffect(lifecycleOwner, trailerPlayerPool) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isResumed = true
                }
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP -> {
                    isResumed = false
                    firstFrameRendered = false
                    trailerPlayerPool.stopAndClear()
                    activePlayer = null
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(activePlayer) {
        val player = activePlayer ?: return@DisposableEffect onDispose {}
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                firstFrameRendered = true
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && currentEffectiveShouldPlay) {
                    firstFrameRendered = false
                    currentOnTrailerEnded()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (currentEffectiveShouldPlay) {
                    firstFrameRendered = false
                    currentOnTrailerError()
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
        }
    }

    LaunchedEffect(effectiveShouldPlay, source) {
        if (effectiveShouldPlay && source != null) {
            firstFrameRendered = false
            val acquired = trailerPlayerPool.acquire()
            if (acquired != null) {
                playerViewRef.value?.let { view ->
                    if (view.player !== acquired) {
                        view.player = acquired
                    }
                }
                activePlayer = trailerPlayerPool.prepare(source, muted = false)
            }
        } else {
            firstFrameRendered = false
            val player = activePlayer
            if (player != null) {
                player.playWhenReady = false
                delay(150L)
                trailerPlayerPool.stopAndClear()
                activePlayer = null
            }
        }
    }

    DisposableEffect(trailerPlayerPool) {
        onDispose {
            firstFrameRendered = false
            currentOnTrailerVisibleChanged(false)
            playerViewRef.value?.player = null
            activePlayer = null
            trailerPlayerPool.stopAndClear()
        }
    }

    val frameModifier = if (framedTopRight) {
        val pipShape = RoundedCornerShape(14.dp)
        Modifier
            .padding(top = 16.dp, end = 36.dp)
            .size(width = 320.dp, height = 180.dp)
            .clip(pipShape)
            .border(1.dp, Color.White.copy(alpha = 0.16f), pipShape)
    } else {
        Modifier.fillMaxSize()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { alpha = trailerAlpha },
        contentAlignment = Alignment.TopEnd
    ) {
        Box(modifier = frameModifier) {
            AndroidView(
                factory = { ctx ->
                    (LayoutInflater.from(ctx).inflate(R.layout.trailer_player_view, null) as PlayerView).apply {
                        isFocusable = false
                        isFocusableInTouchMode = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        keepScreenOn = false
                        player = activePlayer
                        playerViewRef.value = this
                    }
                },
                update = { view ->
                    playerViewRef.value = view
                    if (view.player !== activePlayer) {
                        view.player = activePlayer
                    }
                    view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    view.keepScreenOn = effectiveShouldPlay
                },
                onRelease = { view ->
                    view.player = null
                    view.keepScreenOn = false
                    if (playerViewRef.value === view) {
                        playerViewRef.value = null
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
