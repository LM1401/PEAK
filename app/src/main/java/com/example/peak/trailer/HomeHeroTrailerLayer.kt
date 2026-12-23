package com.example.peak.trailer

import android.view.LayoutInflater
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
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
import kotlinx.coroutines.flow.first

private val HeroCanvasColor = Color(0xFF040B16)

@OptIn(UnstableApi::class)
@Composable
fun HomeHeroTrailerLayer(
    source: TrailerPlaybackSource?,
    shouldPlay: Boolean,
    modifier: Modifier = Modifier,
    framedTopRight: Boolean = false,
    onTrailerVisibleChanged: (Boolean) -> Unit = {},
    onSurfaceMountedChanged: (Boolean) -> Unit = {},
    onTrailerEnded: () -> Unit = {},
    onTrailerError: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val trailerPlayerPool = remember(context) { PeakDependencyProvider.getTrailerPlayerPool(context) }

    val currentOnTrailerVisibleChanged by rememberUpdatedState(onTrailerVisibleChanged)
    val currentOnSurfaceMountedChanged by rememberUpdatedState(onSurfaceMountedChanged)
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

    val trailerAlphaState = animateFloatAsState(
        targetValue = if (isTrailerVisible) 1f else 0f,
        animationSpec = tween(durationMillis = if (isTrailerVisible) 400 else 180),
        label = "heroTrailerAlpha"
    )
    val isTrailerFadingOrVisible by remember(trailerAlphaState) {
        derivedStateOf { trailerAlphaState.value > 0.001f }
    }
    // Keep AndroidView mounted until teardown detaches TextureView and stops ExoPlayer cleanly
    val shouldMountPlayerSurface = effectiveShouldPlay || isTrailerFadingOrVisible || activePlayer != null

    LaunchedEffect(shouldMountPlayerSurface) {
        currentOnSurfaceMountedChanged(shouldMountPlayerSurface)
    }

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
                    playerViewRef.value?.player = null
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
                // Pause decoding immediately while fade-out finishes; never call MediaCodec.stop()
                // while TextureView is still attached and compositing.
                player.playWhenReady = false
                snapshotFlow { trailerAlphaState.value <= 0.001f }.first { it }
                playerViewRef.value?.player = null
                trailerPlayerPool.stopAndClear()
                activePlayer = null
            }
        }
    }

    DisposableEffect(trailerPlayerPool) {
        onDispose {
            firstFrameRendered = false
            currentOnTrailerVisibleChanged(false)
            currentOnSurfaceMountedChanged(false)
            playerViewRef.value?.player = null
            trailerPlayerPool.stopAndClear()
            activePlayer = null
        }
    }

    if (!shouldMountPlayerSurface) return

    val frameModifier = if (framedTopRight) {
        Modifier
            .fillMaxWidth(0.66f)
            .fillMaxHeight(0.50f)
            .clipToBounds()
    } else {
        Modifier.fillMaxSize()
    }

    val attachedPlayer = if (effectiveShouldPlay || isTrailerFadingOrVisible) activePlayer else null

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { alpha = trailerAlphaState.value },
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
                        player = attachedPlayer
                        playerViewRef.value = this
                    }
                },
                update = { view ->
                    playerViewRef.value = view
                    if (view.player !== attachedPlayer) {
                        view.player = attachedPlayer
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
            if (framedTopRight) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawWithCache {
                            val leftMelt = Brush.horizontalGradient(
                                0.0f to HeroCanvasColor,
                                0.12f to HeroCanvasColor,
                                0.38f to HeroCanvasColor.copy(alpha = 0.65f),
                                0.62f to Color.Transparent,
                                startX = 0f,
                                endX = size.width
                            )
                            val bottomMelt = Brush.verticalGradient(
                                0.0f to Color.Transparent,
                                0.38f to Color.Transparent,
                                0.72f to HeroCanvasColor.copy(alpha = 0.80f),
                                1.0f to HeroCanvasColor,
                                startY = 0f,
                                endY = size.height
                            )
                            onDrawBehind {
                                drawRect(brush = leftMelt)
                                drawRect(brush = bottomMelt)
                            }
                        }
                )
            }
        }
    }
}
