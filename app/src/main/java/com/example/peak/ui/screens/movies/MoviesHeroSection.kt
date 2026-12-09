package com.example.peak.ui.screens.movies

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.*
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.peak.domain.model.Movie
import com.example.peak.ui.image.AutoTrimTransparentBordersTransformation
import com.example.peak.ui.image.PeakImageLoader
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.seconds

private val HERO_CARD_HEIGHT = 270.dp
private val HERO_CARD_SHAPE = RoundedCornerShape(16.dp)
private val HERO_CARD_BG = Color(0xFF040B16)
private val HERO_CARD_BORDER_COLOR = Color.White.copy(alpha = 0.10f)
private val HERO_ACCENT_COLOR = Color(0xFF00D2FF)
private val HERO_BUTTON_SHAPE = RoundedCornerShape(20.dp)
private val HERO_CONTENT_MAX_WIDTH = 520.dp
private val HERO_LOGO_TRANSFORMATION = AutoTrimTransparentBordersTransformation()
private val SELECT_KEY_CODES = intArrayOf(
    AndroidKeyEvent.KEYCODE_DPAD_CENTER,
    AndroidKeyEvent.KEYCODE_ENTER,
    AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
)

/**
 * Scrollable Rotating Movies Hero Spotlight Card (Item 0 of LazyColumn).
 * Supports 8s auto-rotation (reset on manual changes), manual cycling via D-pad Right
 * on + Watchlist and < / > chevron buttons, #00D2FF cyan focus rings, and non-tearing
 * AnimatedContent scoped solely to backdrop/metadata.
 */
@Composable
fun MoviesHeroSection(
    heroState: HeroSectionState,
    onPlayClick: (Movie?) -> Unit,
    onWatchlistClick: (Movie?) -> Unit,
    onSelectHeroIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
    isInWatchlist: Boolean = false,
    isBillboardVisible: Boolean = true,
    playButtonFocusRequester: FocusRequester = remember { FocusRequester() },
    watchlistFocusRequester: FocusRequester = remember { FocusRequester() },
    navFocusRequester: FocusRequester? = null,
    onHeroFocused: (() -> Unit)? = null,
    technicalFlags: TechnicalQualityFlags = TechnicalQualityFlags()
) {
    val currentMovie = heroState.currentMovie
    val currentMovieState by rememberUpdatedState(currentMovie)
    val currentOnPlayClick by rememberUpdatedState(onPlayClick)
    val currentOnWatchlistClick by rememberUpdatedState(onWatchlistClick)
    val currentOnSelectHeroIndex by rememberUpdatedState(onSelectHeroIndex)
    val currentSelectedIndex by rememberUpdatedState(heroState.selectedIndex)

    val prevChevronFocusRequester = remember { FocusRequester() }
    val nextChevronFocusRequester = remember { FocusRequester() }

    var isHeroFocused by remember { mutableStateOf(false) }
    var manualCycleTrigger by remember { mutableIntStateOf(0) }

    // Auto-advance carousel every 8s when unfocused and Item 0 is visible; reset timer on manual cycle.
    val featuredCount = heroState.featuredMovies.size
    LaunchedEffect(isHeroFocused, isBillboardVisible, featuredCount, manualCycleTrigger) {
        if (featuredCount <= 1 || isHeroFocused || !isBillboardVisible) return@LaunchedEffect
        while (true) {
            delay(8.seconds)
            val nextIndex = (currentSelectedIndex + 1) % featuredCount
            currentOnSelectHeroIndex(nextIndex)
        }
    }

    val context = LocalContext.current
    val imageLoader = remember { PeakImageLoader.getInstance(context) }
    val density = LocalDensity.current
    val backdropWidthPx = remember(density) { with(density) { 780.dp.roundToPx() }.coerceAtLeast(1) }
    val backdropHeightPx = remember(density) { with(density) { HERO_CARD_HEIGHT.roundToPx() }.coerceAtLeast(1) }
    val logoWidthPx = remember(density) { with(density) { 360.dp.roundToPx() }.coerceAtLeast(1) }
    val logoHeightPx = remember(density) { with(density) { 58.dp.roundToPx() }.coerceAtLeast(1) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(HERO_CARD_HEIGHT)
            .onFocusChanged { state ->
                isHeroFocused = state.hasFocus
                if (state.hasFocus) {
                    onHeroFocused?.invoke()
                }
            }
            .clip(HERO_CARD_SHAPE)
            .background(HERO_CARD_BG)
            .border(1.dp, HERO_CARD_BORDER_COLOR, HERO_CARD_SHAPE)
    ) {
        // Crossfading visual layer (backdrop + logo + metadata) without tearing down action buttons
        AnimatedContent(
            targetState = currentMovie,
            transitionSpec = {
                fadeIn(animationSpec = tween(400)) togetherWith fadeOut(animationSpec = tween(250))
            },
            contentKey = { it?.movieId },
            label = "MoviesHeroSpotlightTransition",
            modifier = Modifier.fillMaxSize()
        ) { movie ->
            if (movie != null) {
                HeroSpotlightSlide(
                    movie = movie,
                    imageLoader = imageLoader,
                    backdropWidthPx = backdropWidthPx,
                    backdropHeightPx = backdropHeightPx,
                    logoWidthPx = logoWidthPx,
                    logoHeightPx = logoHeightPx,
                    technicalFlags = technicalFlags
                )
            } else if (heroState.isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 28.dp, vertical = 22.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = "Loading Featured Movies...",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White.copy(alpha = 0.5f)
                    )
                }
            }
        }

        // Stable bottom action bar (Play + Watchlist + < Dots >)
        if (currentMovie != null) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp, vertical = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MoviesHeroButton(
                        text = "Play",
                        icon = Icons.Default.PlayArrow,
                        isPrimary = true,
                        onClick = { currentOnPlayClick(currentMovieState) },
                        focusRequester = playButtonFocusRequester,
                        modifier = Modifier.focusProperties {
                            if (navFocusRequester != null) {
                                left = navFocusRequester
                            }
                            right = watchlistFocusRequester
                        }
                    )

                    MoviesHeroButton(
                        text = if (isInWatchlist) "In Watchlist" else "Watchlist",
                        icon = if (isInWatchlist) Icons.Default.Check else Icons.Default.Add,
                        isPrimary = false,
                        onClick = { currentOnWatchlistClick(currentMovieState) },
                        focusRequester = watchlistFocusRequester,
                        modifier = Modifier
                            .focusProperties {
                                left = playButtonFocusRequester
                            }
                            .onPreviewKeyEvent { keyEvent ->
                                if (keyEvent.type == KeyEventType.KeyDown &&
                                    keyEvent.key == Key.DirectionRight &&
                                    featuredCount > 1
                                ) {
                                    manualCycleTrigger++
                                    val nextIndex = (currentSelectedIndex + 1) % featuredCount
                                    currentOnSelectHeroIndex(nextIndex)
                                    true
                                } else {
                                    false
                                }
                            }
                    )
                }

                if (featuredCount > 1) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        HeroCycleChevronButton(
                            icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDescription = "Previous featured movie",
                            focusRequester = prevChevronFocusRequester,
                            onClick = {
                                manualCycleTrigger++
                                val prevIndex = (currentSelectedIndex - 1 + featuredCount) % featuredCount
                                currentOnSelectHeroIndex(prevIndex)
                            },
                            modifier = Modifier.focusProperties {
                                left = watchlistFocusRequester
                                right = nextChevronFocusRequester
                            }
                        )

                        HeroPaginationDots(
                            count = featuredCount,
                            selectedIndex = heroState.selectedIndex,
                            onSelectIndex = { idx ->
                                manualCycleTrigger++
                                currentOnSelectHeroIndex(idx)
                            }
                        )

                        HeroCycleChevronButton(
                            icon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "Next featured movie",
                            focusRequester = nextChevronFocusRequester,
                            onClick = {
                                manualCycleTrigger++
                                val nextIndex = (currentSelectedIndex + 1) % featuredCount
                                currentOnSelectHeroIndex(nextIndex)
                            },
                            modifier = Modifier.focusProperties {
                                left = prevChevronFocusRequester
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroCycleChevronButton(
    icon: ImageVector,
    contentDescription: String,
    focusRequester: FocusRequester,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val currentOnClick by rememberUpdatedState(onClick)
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    Box(
        modifier = modifier
            .size(26.dp)
            .focusRequester(focusRequester)
            .graphicsLayer {
                val scale = if (isFocused) 1.1f else 1.0f
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(
                if (isFocused) Color(0xFF0B1C30) else Color.White.copy(alpha = 0.12f),
                CircleShape
            )
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = if (isFocused) HERO_ACCENT_COLOR else Color.White.copy(alpha = 0.20f),
                shape = CircleShape
            )
            .onKeyEvent { keyEvent ->
                val native = keyEvent.nativeKeyEvent
                if (native.keyCode !in SELECT_KEY_CODES) return@onKeyEvent false
                if (native.action == AndroidKeyEvent.ACTION_UP) {
                    currentOnClick()
                }
                true
            }
            .focusable(interactionSource = interactionSource)
            .semantics {
                onClick(label = contentDescription) {
                    currentOnClick()
                    true
                }
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null
            ) { currentOnClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (isFocused) HERO_ACCENT_COLOR else Color.White.copy(alpha = 0.85f),
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun HeroSpotlightSlide(
    movie: Movie,
    imageLoader: coil.ImageLoader,
    backdropWidthPx: Int,
    backdropHeightPx: Int,
    logoWidthPx: Int,
    logoHeightPx: Int,
    technicalFlags: TechnicalQualityFlags
) {
    val context = LocalContext.current
    val backdropUrl = movie.backdropUrl.ifBlank { movie.imageUrl }
    val backdropKey = remember(movie.movieId, movie.mediaType, backdropUrl, backdropWidthPx, backdropHeightPx) {
        "${movie.mediaType.name}_${movie.movieId}_hero_${backdropWidthPx}x${backdropHeightPx}"
    }
    val backdropRequest = remember(backdropUrl, backdropKey, backdropWidthPx, backdropHeightPx) {
        ImageRequest.Builder(context)
            .data(backdropUrl)
            .memoryCacheKey(backdropKey)
            .diskCacheKey("${movie.mediaType.name}_${movie.movieId}_backdrop")
            .size(backdropWidthPx, backdropHeightPx)
            .crossfade(false)
            .allowHardware(true)
            .build()
    }

    var isLogoError by remember(movie.titleLogoUrl, movie.movieId) { mutableStateOf(false) }
    val logoRequest = remember(movie.titleLogoUrl, movie.movieId, logoWidthPx, logoHeightPx) {
        val url = movie.titleLogoUrl
        if (url.isNullOrBlank()) {
            null
        } else {
            val memoryKey = PeakImageLoader.getLogoMemoryCacheKey(url, HERO_LOGO_TRANSFORMATION.cacheKey)
            ImageRequest.Builder(context)
                .data(url)
                .memoryCacheKey("${memoryKey}_${logoWidthPx}x${logoHeightPx}")
                .diskCacheKey(url)
                .size(logoWidthPx, logoHeightPx)
                .transformations(HERO_LOGO_TRANSFORMATION)
                .crossfade(false)
                .allowHardware(true)
                .build()
        }
    }

    val metadataLine = remember(movie.year, movie.duration, movie.genres) {
        val primaryGenres = movie.genres
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(2)
            .joinToString(", ")
        listOf(movie.year, movie.duration, primaryGenres)
            .filter { it.isNotBlank() }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Right-aligned widescreen backdrop
        if (backdropUrl.isNotBlank()) {
            AsyncImage(
                model = backdropRequest,
                imageLoader = imageLoader,
                contentDescription = movie.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxWidth(0.74f)
                    .fillMaxHeight()
            )
        }

        // Cached horizontal + subtle bottom vignette dissolving cleanly into #040B16 on the left
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val horizontalDissolve = Brush.horizontalGradient(
                        0.0f to HERO_CARD_BG,
                        0.36f to HERO_CARD_BG,
                        0.56f to HERO_CARD_BG.copy(alpha = 0.72f),
                        0.78f to HERO_CARD_BG.copy(alpha = 0.22f),
                        1.0f to Color.Transparent,
                        startX = 0f,
                        endX = size.width
                    )
                    val bottomVignette = Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.62f to Color.Transparent,
                        1.0f to HERO_CARD_BG.copy(alpha = 0.78f),
                        startY = 0f,
                        endY = size.height
                    )
                    onDrawBehind {
                        drawRect(brush = horizontalDissolve)
                        drawRect(brush = bottomVignette)
                    }
                }
        )

        // Left metadata stack
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .widthIn(max = HERO_CONTENT_MAX_WIDTH)
                .padding(start = 28.dp, top = 20.dp, end = 24.dp),
            verticalArrangement = Arrangement.Top,
            horizontalAlignment = Alignment.Start
        ) {
            Text(
                text = "FEATURED",
                color = HERO_ACCENT_COLOR,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.4.sp
            )

            Spacer(modifier = Modifier.height(8.dp))

            if (logoRequest != null && !isLogoError) {
                AsyncImage(
                    model = logoRequest,
                    imageLoader = imageLoader,
                    contentDescription = movie.name,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.CenterStart,
                    onError = { isLogoError = true },
                    modifier = Modifier
                        .heightIn(max = 58.dp)
                        .widthIn(max = 360.dp)
                )
            } else {
                Text(
                    text = movie.name,
                    color = Color.White,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Single-line metadata row (Year • Runtime • ★ Rating • Genre)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                var hasPreviousSegment = false

                if (movie.year.isNotBlank()) {
                    Text(
                        text = movie.year,
                        color = Color.White.copy(alpha = 0.88f),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                    hasPreviousSegment = true
                }

                if (movie.duration.isNotBlank()) {
                    if (hasPreviousSegment) {
                        Text(text = "•", color = Color.White.copy(alpha = 0.35f))
                    }
                    Text(
                        text = movie.duration,
                        color = Color.White.copy(alpha = 0.88f),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                    hasPreviousSegment = true
                }

                if (movie.rating.isNotBlank()) {
                    if (hasPreviousSegment) {
                        Text(text = "•", color = Color.White.copy(alpha = 0.35f))
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = null,
                            tint = Color(0xFFFFC107),
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = movie.rating,
                            color = Color.White.copy(alpha = 0.92f),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                    hasPreviousSegment = true
                }

                val genresLabel = metadataLine.lastOrNull()
                    ?.takeIf { it != movie.year && it != movie.duration }
                if (!genresLabel.isNullOrBlank()) {
                    if (hasPreviousSegment) {
                        Text(text = "•", color = Color.White.copy(alpha = 0.35f))
                    }
                    Text(
                        text = genresLabel,
                        color = Color.White.copy(alpha = 0.82f),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }

                if (technicalFlags.has4k) TechnicalBadge(text = "4K")
                if (technicalFlags.hasHdr) TechnicalBadge(text = "HDR")
                if (technicalFlags.hasDolbyVision) TechnicalBadge(text = "Dolby Vision")
                if (technicalFlags.hasDolbyAtmos) TechnicalBadge(text = "Dolby Atmos")
            }

            if (movie.description.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = movie.description,
                    color = Color.White.copy(alpha = 0.76f),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 20.sp
                )
            }
        }
    }
}

/**
 * TV Focusable Action Button for Hero Spotlight Card with #00D2FF cyan focus ring.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun MoviesHeroButton(
    text: String,
    icon: ImageVector,
    isPrimary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester = remember { FocusRequester() }
) {
    Button(
        onClick = onClick,
        modifier = modifier
            .height(40.dp)
            .focusRequester(focusRequester),
        colors = ButtonDefaults.colors(
            containerColor = if (isPrimary) Color(0xFFD6E8FF) else Color.White.copy(alpha = 0.14f),
            contentColor = if (isPrimary) Color(0xFF040B16) else Color.White,
            focusedContainerColor = if (isPrimary) Color.White else Color(0xFF0B1C30),
            focusedContentColor = if (isPrimary) Color(0xFF040B16) else Color.White
        ),
        border = ButtonDefaults.border(
            border = Border(
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isPrimary) Color.Transparent else Color.White.copy(alpha = 0.22f)
                ),
                shape = HERO_BUTTON_SHAPE
            ),
            focusedBorder = Border(
                border = BorderStroke(2.dp, HERO_ACCENT_COLOR),
                shape = HERO_BUTTON_SHAPE
            )
        ),
        scale = ButtonDefaults.scale(focusedScale = 1.05f),
        shape = ButtonDefaults.shape(HERO_BUTTON_SHAPE),
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = text,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

/**
 * Translucent Technical Quality Badge Pill.
 */
@Composable
private fun TechnicalBadge(text: String) {
    Box(
        modifier = Modifier
            .border(1.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(4.dp))
            .background(Color.White.copy(alpha = 0.15f), RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            color = Color.White.copy(alpha = 0.9f),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

/**
 * Lightweight Hero Carousel Pagination Indicators (zero per-dot animations).
 */
@Composable
private fun HeroPaginationDots(
    count: Int,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeColor = HERO_ACCENT_COLOR
    val inactiveColor = Color.White.copy(alpha = 0.32f)

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(count) { index ->
            val isSelected = index == selectedIndex
            Box(
                modifier = Modifier
                    .size(width = if (isSelected) 18.dp else 6.dp, height = 5.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) activeColor else inactiveColor)
                    .clickable(
                        interactionSource = null,
                        indication = null
                    ) { onSelectIndex(index) }
            )
        }
    }
}
